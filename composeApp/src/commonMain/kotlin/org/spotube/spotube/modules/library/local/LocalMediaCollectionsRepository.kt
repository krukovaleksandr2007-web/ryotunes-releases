/*
 * Copyright (C) 2026 Kingkor Roy Tirtho and Spotube Contributors
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU Affero General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU Affero General Public License for more details.
 *
 * You should have received a copy of the GNU Affero General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */

package org.spotube.spotube.modules.library.local

import org.spotube.spotube.modules.library.local_tracks.media.LocalMediaLibraryCoordinator
import org.spotube.spotube.modules.library.local_tracks.media.LocalMediaTrack
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.transformLatest
import org.spotube.plugin_interfaces.plugin_apis.metadata.artist.MetadataArtist
import org.spotube.plugin_interfaces.plugin_apis.metadata.track.MetadataTrack
import org.spotube.spotube.PlatformType
import org.spotube.spotube.getPlatform
import org.spotube.spotube.core.audioplayer.asLocalArtistNames
import org.spotube.spotube.core.audioplayer.isUsableArtistCredit
import org.spotube.spotube.modules.plugin.PluginManager
import org.spotube.spotube.modules.search.TrackCatalog
import org.spotube.spotube.modules.search.searchOneCatalog
import kotlin.time.TimeSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.combine
import org.spotube.spotube.modules.artist.artistLibraryKey
import org.spotube.spotube.modules.saved_tracks.SavedTracksRepository
import kotlinx.coroutines.flow.stateIn
import okio.Path.Companion.toPath

internal fun distinctLocalFiles(tracks: List<LocalMediaTrack>): List<LocalMediaTrack> = tracks.groupBy { track ->
    val identity = track.browserPath ?: track.path
    if (identity.startsWith("content:")) identity else identity.toPath(normalize = true).toString()
}.values.map { group ->
    val preferred = group.first()
    preferred.copy(aliases = group.flatMapTo(linkedSetOf()) { it.referencePaths })
}

internal fun List<LocalMediaTrack>.indexByReferencePath(): Map<String, LocalMediaTrack> = buildMap {
    for (track in this@indexByReferencePath) {
        for (reference in track.referencePaths) put(reference, track)
    }
}

/**
 * Turns the raw local media index (folders of [LocalMediaTrack]s) into the derived collections
 * the library shows: a flat track list, synthetic albums and synthetic artists. The grouping is
 * redone off the main thread whenever the index changes and never during composition.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class LocalMediaCollectionsRepository(
    coordinator: LocalMediaLibraryCoordinator,
    private val plugins: PluginManager,
    private val favorites: SavedTracksRepository,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    /** Every physical track once; keep alternate URIs available for existing playlists. */
    val tracks: StateFlow<List<LocalMediaTrack>> = coordinator.cacheState
        .map { cache -> distinctLocalFiles(cache.folders.flatMap { it.tracks }) }
        .stateIn(scope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val albums: StateFlow<List<LocalMediaAlbum>> = tracks
        .map(::buildLocalAlbums)
        .stateIn(scope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private data class CreditKey(val title: String, val length: Long, val raw: List<String>)
    private data class CreditLookup(val names: List<String>, val checkedAt: TimeSource.Monotonic.ValueTimeMark)
    private val creditCache = linkedMapOf<CreditKey, CreditLookup>()

    val artists: StateFlow<List<LocalMediaArtist>> = tracks
        .transformLatest { local ->
            if (getPlatform().type != PlatformType.Android) {
                emit(buildLocalArtists(local))
                return@transformLatest
            }
            fun patched() = local.map { file ->
                val key = CreditKey(file.name, file.durationMs, file.artists)
                creditCache[key]?.names?.takeIf { it.isNotEmpty() }?.let { file.copy(artists = it) }
                    ?: file.copy(artists = file.artists.filter(::isUsableArtistCredit))
            }
            emit(buildLocalArtists(patched()))
            // Only check malformed duration credits, not the whole local library.
            val pending = local.asSequence().filter { file ->
                file.artists.isNotEmpty() && file.artists.all { !isUsableArtistCredit(it) }
            }.map { CreditKey(it.name, it.durationMs, it.artists) }.distinct().filter { key ->
                val cached = creditCache[key]
                cached == null || (cached.names.isEmpty() && cached.checkedAt.elapsedNow().inWholeMinutes >= 5)
            }.take(24).toList()

            coroutineScope {
                for (pair in pending.chunked(2)) {
                    val results = pair.map { key -> async {
                        val query = key.title.trim()
                        if (query.isBlank()) return@async key to emptyList<String>()
                        val track = MetadataTrack(id = "", title = query, durationMs = key.length,
                            trackNumber = null, discNumber = null,
                            artists = key.raw.map { MetadataArtist.Basic("", it, emptyList(), null) },
                            album = null, thumbnails = null, explicit = null, popularity = null,
                            isrcCode = null, externalUri = null)
                        val credits = plugins.searchOneCatalog(TrackCatalog.Spotify, query).orEmpty()
                        key to track.asLocalArtistNames(credits)
                    } }.awaitAll()
                    results.forEach { (key, names) ->
                        creditCache[key] = CreditLookup(names, TimeSource.Monotonic.markNow())
                    }
                }
            }
            if (pending.isNotEmpty()) emit(buildLocalArtists(patched()))
        }
        .stateIn(scope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val libraryArtists: StateFlow<List<LocalMediaArtist>> =
        combine(artists, favorites.knownFavoriteDetails) { local, online ->
            if (getPlatform().type == PlatformType.Android) mergeArtistLibraryTracks(local, online) else local
        }.stateIn(scope, SharingStarted.WhileSubscribed(5_000), emptyList())

    internal val artistFavoriteDates get() = favorites.localFavoriteAddedAt

    fun findAlbum(key: String): LocalMediaAlbum? =
        albums.value.firstOrNull { it.key == key.trim().lowercase() }

    fun findArtist(key: String): LocalMediaArtist? =
        libraryArtists.value.firstOrNull { it.key == artistLibraryKey(key) }

    /** Emits the album with [key] whenever the index changes; null while it's not indexed. */
    fun albumFlow(key: String) = albums.map { list ->
        list.firstOrNull { it.key == key.trim().lowercase() }
    }

    /** Emits the artist with [key] whenever the index changes; null while it's not indexed. */
    fun artistFlow(key: String) = libraryArtists.map { list ->
        list.firstOrNull { it.key == artistLibraryKey(key) }
    }
}
