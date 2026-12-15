package org.spotube.spotube.modules.home

import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import kotlin.time.Clock
import org.spotube.plugin_interfaces.plugin_apis.audio.AudioSource
import org.spotube.plugin_interfaces.plugin_apis.metadata.common.PaginationStrategy
import org.spotube.plugin_interfaces.plugin_apis.metadata.track.MetadataTrack
import org.spotube.spotube.core.audioplayer.AudioPlayerInterface
import org.spotube.spotube.core.audioplayer.AudioPlayerQueue
import org.spotube.spotube.core.audioplayer.PlayerState
import org.spotube.spotube.core.audioplayer.QueueEntry
import org.spotube.spotube.core.db.Database
import org.spotube.spotube.core.server.TrackSourceRepository
import org.spotube.spotube.core.server.StreamingUrlRepository
import org.spotube.spotube.core.zipline.PluginService
import org.spotube.spotube.modules.plugin.NEWPIPE_YOUTUBE_BUILT_IN_PLUGIN
import org.spotube.spotube.modules.plugin.PluginManager
import org.spotube.spotube.modules.plugin.PluginManagerStates
import org.spotube.spotube.modules.plugin.isBrowseCatalog
import org.spotube.spotube.modules.profile.ListeningJournal
import org.spotube.spotube.modules.saved_tracks.SavedTracksRepository
import org.spotube.spotube.modules.search.TrackCatalog
import kotlin.random.Random

internal fun waveLabel(entry: QueueEntry?): WaveLabel? {
    val label = entry?.addedBy?.takeIf { it.isWaveEntry() } ?: return null
    return runCatching { Json.decodeFromString<WaveLabel>(label.removePrefix(WAVE_MARKER)) }.getOrNull()
}

internal class PersonalWave(
    database: Database,
    private val plugins: PluginManager,
    private val saved: SavedTracksRepository,
    private val journal: ListeningJournal,
    private val queue: AudioPlayerQueue,
    private val player: AudioPlayerInterface,
    private val sources: TrackSourceRepository,
    private val streams: StreamingUrlRepository,
) {
    private val supervisor = CoroutineScope(Dispatchers.Main + SupervisorJob())
    private val prefs = database.settingsDataStore
    private val key = stringPreferencesKey("ryotunes_personal_wave_v1")
    private val json = Json { ignoreUnknownKeys = true }
    private fun read(raw: String?) = raw?.let { runCatching { json.decodeFromString<WavePreferences>(it) }.getOrNull() }
        ?: WavePreferences()
    val settings = MutableStateFlow(WavePreferences())
    val status = MutableStateFlow(HomeScreenViewModel.WaveStatus.READY)
    val chooseTastes = MutableStateFlow(false)
    private var running: Job? = null

    init {
        supervisor.launch { prefs.data.collect { settings.value = read(it[key]) } }
    }

    private suspend fun update(change: (WavePreferences) -> WavePreferences) {
        prefs.edit { p -> p[key] = json.encodeToString(change(read(p[key]))) }
        settings.value = read(prefs.data.first()[key])
    }

    fun applyFilters(draft: WavePreferences) {
        supervisor.launch {
            update { it.copy(mood = draft.mood, genre = draft.genre, activity = draft.activity,
                language = draft.language, familiar = draft.familiar, starters = draft.starters, recentOnly = draft.recentOnly) }
            if (waveLabel(queue.currentQueueEntryFlow.value) != null) start()
        }
    }

    fun finishOnboarding(tastes: String) {
        chooseTastes.value = false
        supervisor.launch {
            update { it.copy(starters = tastes.take(180), onboarded = true) }
            start()
        }
    }

    fun hide(entry: QueueEntry.StreamingTrack, artist: Boolean) {
        val label = waveLabel(entry) ?: return
        supervisor.launch {
            val names = entry.track.artists.map { it.name }
            update {
                if (artist) it.copy(hiddenArtists = it.hiddenArtists + waveKey(names.firstOrNull().orEmpty()))
                else it.copy(hiddenSongs = it.hiddenSongs + songKey(entry.track.title, names))
            }
            val lineup = queue.queueFlow.value
            val hide = lineup.filterIsInstance<QueueEntry.StreamingTrack>().filter {
                waveLabel(it)?.session == label.session &&
                    settings.value.blocks(it.track.title, it.track.artists.map { credit -> credit.name })
            }
            // Remove upcoming hidden items before advancing so the next item cannot be another hidden song.
            hide.filter { it != entry }.forEach { queue.removeFromQueue(it) }
            if (queue.currentQueueEntryFlow.value == entry) player.skipToNext()
            if (queue.currentQueueEntryFlow.value != entry) queue.removeFromQueue(entry)
        }
    }

    private suspend fun <T> limited(ms: Long, work: suspend () -> T): T? = withTimeoutOrNull(ms) {
        try { work() } catch (e: CancellationException) { throw e } catch (_: Exception) { null }
    }

    private data class Profile(
        val spotify: List<MetadataTrack>,
        val local: List<MetadataTrack>,
        val reachedSpotify: Boolean,
        val recent: List<org.spotube.spotube.modules.profile.ListeningEntry>,
    ) {
        private val likedIds = (spotify + local).map { it.id }.toSet()
        private val knownSongs = (spotify + local).map { waveDedupeKey(it.title, it.artists.map { a -> a.name }) }.toSet() +
            recent.map { waveDedupeKey(it.title, listOf(it.artist.substringBefore(", "))) }
        fun known(track: MetadataTrack): Boolean = track.id in likedIds ||
            waveDedupeKey(track.title, track.artists.map { it.name }) in knownSongs
        val affinity = waveArtistAffinity(
            spotify.flatMap { it.artists }.map { it.name },
            local.flatMap { it.artists }.map { it.name } + recent.filter { it.ms >= 30_000 }
                .map { it.artist.substringBefore(", ") },
        )
        fun artistSeeds(): List<String> {
            val a = spotify.flatMap { it.artists }.map { it.name }.filter(String::isNotBlank).distinct()
            val b = (local.flatMap { it.artists }.map { it.name } + recent.sortedByDescending { it.ms }.map {
                it.artist.substringBefore(", ")
            }).filter(String::isNotBlank).distinct()
            return (0 until maxOf(a.size, b.size)).flatMap { listOfNotNull(a.getOrNull(it), b.getOrNull(it)) }
                .distinctBy(::waveArtistKey).take(16)
        }
    }

    private fun spotifyEntry() = (plugins.state.value as? PluginManagerStates.Data)?.plugins.orEmpty()
        .firstOrNull { it.isBrowseCatalog(TrackCatalog.Spotify) }

    private suspend fun profile(): Profile = coroutineScope {
        val local = async { saved.localFavoriteDetails.first().takeLast(150).asReversed() }
        val journalEntries = async { journal.snapshot().take(500) }
        val spotify = async {
            spotifyEntry()?.let { entry ->
                limited(2_500) {
                    plugins.withScope {
                        plugins.withPluginService(entry) {
                            val first = metadataTrackAPI.savedTracks(PaginationStrategy.Offset(0, 50))
                            val rest = first.nextPagination?.let { page ->
                                limited(900) { metadataTrackAPI.savedTracks(page).items }.orEmpty()
                            }.orEmpty()
                            (first.items + rest).distinctBy { it.id }
                        }
                    }
                }
            }
        }
        val remote = spotify.await()
        Profile(remote.orEmpty(), local.await(), remote != null, journalEntries.await())
    }

    fun start() {
        running?.cancel()
        status.value = HomeScreenViewModel.WaveStatus.SEARCHING
        running = supervisor.launch {
            try {
                val audio = limited(4_000) { plugins.selectedAudioPlugin.first { it != null } }
                if (audio == null || audio.pluginId != NEWPIPE_YOUTUBE_BUILT_IN_PLUGIN.id) {
                    status.value = HomeScreenViewModel.WaveStatus.NO_SOURCE
                    return@launch
                }
                val taste = profile()
                val filters = settings.value
                if (!filters.onboarded && taste.spotify.isEmpty() && taste.local.isEmpty() &&
                    taste.recent.isEmpty() && filters.starters.isBlank()) {
                    chooseTastes.value = true
                    status.value = HomeScreenViewModel.WaveStatus.READY
                    return@launch
                }
                val before = queue.currentQueueEntryFlow.value
                val session = Random.nextLong().toString()
                val used = hashSetOf<String>()
                val tried = hashSetOf<String>()
                val videos = hashSetOf<String>()
                val names = (filters.startersList() + taste.artistSeeds()).distinctBy(::waveKey)
                var total = 0
                var familiar = 0
                val recentArtists = ArrayDeque<String>()
                val priorArtist = (before as? QueueEntry.StreamingTrack)?.track?.artists?.firstOrNull()?.name
                if (waveLabel(before) != null && !priorArtist.isNullOrBlank()) recentArtists.addLast(priorArtist)
                var attempts = 0
                val candidates = mutableListOf<MetadataTrack>()
                val hints = mutableMapOf<String, Pair<AudioSource.Basic, String?>>()
                val preferences = filters.terms()
                val today = Clock.System.now().toLocalDateTime(TimeZone.currentSystemDefault()).date
                val fallbackQueries = when {
                    preferences.isNotBlank() -> listOf(preferences)
                    names.isEmpty() -> listOf("русские популярные песни", "популярные треки новые релизы")
                    else -> listOf("популярные треки новые релизы", "русские популярные песни")
                }
                // Rotate through the user's different seeds and mix in broader queries early.
                // "More new" (low familiar share): do not search for the liked artists themselves first.
                // Related artists and broad queries come first; known artists only when those run dry.
                val discoveryMode = filters.familiar <= 30
                val hasSpotify = taste.reachedSpotify && spotifyEntry() != null
                val seedQueries = names.take(12).map {
                    (if (discoveryMode && !hasSpotify) "похожие на $it $preferences" else "$it $preferences").trim()
                }
                val queries = ArrayDeque((if (discoveryMode) fallbackQueries + seedQueries
                    else seedQueries.take(2) + fallbackQueries + seedQueries.drop(2))
                    .map(String::trim).filter(String::isNotEmpty).distinct())
                val remoteIds = taste.spotify
                    .distinctBy { waveArtistKey(it.artists.firstOrNull()?.name.orEmpty()) }
                    .map { it.id }.take(5)
                val recentIds = taste.recent.take(10).map {
                    waveDedupeKey(it.title, listOf(it.artist.substringBefore(", ")))
                }.toSet()
                fun accepts(track: MetadataTrack) = !settings.value.blocks(track.title, track.artists.map { it.name }) &&
                    (!filters.recentOnly || isRecentWaveRelease(track.album?.releaseDate, today))
                fun addTracks(items: List<MetadataTrack>) {
                    val known = candidates.map { it.id }.toHashSet()
                    candidates += items.filter { it.id.isNotBlank() && it.title.isNotBlank() && accepts(it) &&
                        !isWaveCover(it.title) && it.id !in tried && known.add(it.id) }
                }
                val spotify = spotifyEntry()
                var spotifyAvailable = taste.reachedSpotify
                if (spotifyAvailable && spotify != null) {
                    val field = preferences.isNotBlank()
                    val firstQuery = (if (field) listOfNotNull(names.firstOrNull().takeUnless { discoveryMode }, preferences).joinToString(" ")
                        else names.firstOrNull()).orEmpty().ifBlank { "популярная музыка" }
                    val remote = limited(3_500) {
                        plugins.withScope {
                            plugins.withPluginService(spotify) {
                                if (field) metadataSearchAPI.searchTracks(firstQuery, PaginationStrategy.Offset(0, 25)).items.map { it.data }
                                else {
                                    val warm = if (remoteIds.isNotEmpty())
                                        limited(1_750) { metadataTrackAPI.recommendationsBasedOnTracks(remoteIds.take(5), 25) }.orEmpty()
                                    else emptyList()
                                    warm.ifEmpty { metadataSearchAPI.searchTracks(firstQuery, PaginationStrategy.Offset(0, 25)).items.map { it.data } }
                                }
                            }
                        }
                    }
                    if (remote == null) spotifyAvailable = false else addTracks(remote)
                }
                val neighborSeeds = taste.spotify.flatMap { it.artists }
                    .filter { it.id.isNotBlank() && waveKey(it.name) !in settings.value.hiddenArtists }
                    .distinctBy { waveArtistKey(it.name) }.take(3)
                var checkedNeighbors = 0
                val familiarReserve = (taste.spotify + taste.local).distinctBy { it.id }
                val searched = queries.toHashSet()
                fun searchRemaining() = queries.isNotEmpty() ||
                    (spotifyAvailable && spotify != null && checkedNeighbors < neighborSeeds.size)

                suspend fun replenishPool() {
                    if (spotifyAvailable && spotify != null && checkedNeighbors < neighborSeeds.size) {
                        val artist = neighborSeeds[checkedNeighbors++]
                        val related = limited(1_650) {
                            plugins.withScope { plugins.withPluginService(spotify) {
                                metadataArtistAPI.relatedArtists(artist.id, PaginationStrategy.Offset(0, 8)).items
                            } }
                        }.orEmpty()
                        related.map { it.name }.filter(String::isNotBlank).distinctBy(::waveArtistKey).take(2)
                            .forEach { name ->
                                val next = "$name $preferences".trim()
                                if (searched.add(next)) { if (discoveryMode) queries.addFirst(next) else queries.addLast(next) }
                            }
                    }
                    val query = queries.removeFirstOrNull() ?: return
                    if (spotifyAvailable && spotify != null) {
                        val more = limited(3_600) {
                            plugins.withScope { plugins.withPluginService(spotify) {
                                metadataSearchAPI.searchTracks(query, PaginationStrategy.Offset(0, 22)).items.map { it.data }
                            } }
                        }
                        if (!more.isNullOrEmpty()) { addTracks(more); return }
                        if (more == null) spotifyAvailable = false
                    }
                    val videosFound = youtube(audio, query)
                    val tracks = waveTracks(audio.pluginId, videosFound.filterNot { isWaveCover(it.title) }, null)
                    tracks.forEach { (track, hint) ->
                        hints[track.id] = hint to waveVersionFromTitle(hint.title)
                    }
                    addTracks(tracks.map { it.first })
                }

                suspend fun next(): QueueEntry.StreamingTrack? {
                    repeat(10) {
                        if (plugins.selectedAudioPlugin.value !== audio) return null
                        fun affinityOf(t: MetadataTrack) =
                            t.artists.maxOfOrNull { taste.affinity[waveArtistKey(it.name)] ?: 0.0 } ?: 0.0
                        fun pick(allowDenseFallback: Boolean): MetadataTrack? {
                            val ratio = settings.value.familiar
                            val familiarDue = ratio * (total + 1) >= (familiar + 1) * 100
                            val pool = if (familiarDue && preferences.isBlank())
                                (candidates + familiarReserve.filter { it.id !in tried }).distinctBy { it.id } else candidates
                            val rest = pool.filter { t ->
                                val key = waveDedupeKey(t.title, t.artists.map { it.name })
                                accepts(t) && key !in used && key !in recentIds
                            }
                            val ordered = orderWaveCandidates(rest, ratio, ::affinityOf)
                            fun choose(items: List<MetadataTrack>, dense: Boolean) = nextWaveCandidate(
                                items, taste::known, ratio, familiar, total,
                                recentArtists.lastOrNull(), { it.artists.firstOrNull()?.name.orEmpty() },
                                recentArtists = recentArtists.toList(), allowDenseFallback = dense)
                            // "More new": an artist the person has never liked or played comes first. A known
                            // artist's unheard song is taken only when no new artist fits, or in a familiar slot.
                            if (ratio <= 30 && !familiarDue)
                                choose(ordered.filter { affinityOf(it) == 0.0 }, false)?.let { return it }
                            return choose(ordered, allowDenseFallback)
                        }
                        // A pool full of one singer is not ready. Look elsewhere before repeating.
                        val track = pick(false) ?: run {
                            if (searchRemaining()) replenishPool()
                            pick(!searchRemaining())
                        }
                        if (track == null) { if (!searchRemaining()) return null; return@repeat }
                        candidates.remove(track)
                        tried.add(track.id)
                        val (hint, version) = hints.remove(track.id) ?: findRecording(audio, track) ?: return@repeat
                        if (!accepts(track) || !videos.add(hint.id)) return@repeat
                        val key = waveDedupeKey(track.title, track.artists.map { it.name })
                        if (!used.add(key)) return@repeat
                        // Prefer the actual catalogue ID for likes and playlist actions.
                        if (sources.getTrackSource(track, audio.pluginId)?.id != hint.id) {
                            sources.saveTrackSource(track, hint, audio.pluginId)
                            streams.invalidateCachedStreamUrl(track.id)
                        }
                        if (taste.known(track)) familiar++
                        total++
                        if (recentArtists.size == 8) recentArtists.removeFirst()
                        recentArtists.addLast(track.artists.firstOrNull()?.name.orEmpty())
                        return QueueEntry.StreamingTrack(track, "", addedBy = WAVE_MARKER + json.encodeToString(WaveLabel(session, version)))
                    }
                    return null
                }

                val first = withTimeoutOrNull(24_000) {
                    var found: QueueEntry.StreamingTrack? = null
                    for (attempt in 0 until 4) {
                        val candidate = next() ?: break
                        if (limited(4_000) { streams.preResolveStreamInfo(candidate.track) } != null) {
                            found = candidate
                            break
                        }
                    }
                    found
                }
                if (first == null || plugins.selectedAudioPlugin.value !== audio) {
                    status.value = HomeScreenViewModel.WaveStatus.EMPTY
                    return@launch
                }
                // Do not steal playback if another item started while the Wave was being prepared.
                if (queue.currentQueueEntryFlow.value != before) {
                    status.value = HomeScreenViewModel.WaveStatus.READY
                    return@launch
                }
                queue.load(listOf(first))
                status.value = HomeScreenViewModel.WaveStatus.READY
                val active = withTimeoutOrNull(5_000) {
                    queue.currentQueueEntryFlow.first { waveLabel(it)?.session == session }
                } ?: return@launch
                var last = active
                while (waveLabel(last)?.session == session) {
                    if (plugins.selectedAudioPlugin.value !== audio) return@launch
                    val current = queue.currentQueueEntryFlow.value ?: return@launch
                    if (waveLabel(current)?.session != session) return@launch
                    val lineup = queue.queueFlow.value
                    val index = lineup.indexOf(current)
                    val ahead = if (index >= 0) lineup.lastIndex - index else 0
                    if (ahead < 20) {
                        val entry = next()
                        val live = queue.currentQueueEntryFlow.value
                        if (waveLabel(live)?.session != session) return@launch
                        if (entry != null) {
                            val resume = player.playerStateFlow.value == PlayerState.COMPLETED
                            queue.addToQueue(entry)
                            if (resume) {
                                val position = queue.queueFlow.value.indexOf(entry)
                                if (position >= 0 && waveLabel(queue.currentQueueEntryFlow.value)?.session == session)
                                    queue.jumpTo(position)
                            }
                            attempts = 0
                        } else {
                            if (++attempts >= 3 && !searchRemaining()) return@launch
                            delay(1_800)
                        }
                    } else {
                        combine(queue.currentQueueEntryFlow, queue.queueFlow) { currentEntry, tracks ->
                            currentEntry to tracks
                        }.first { (entry, tracks) -> entry != current || tracks != lineup }
                    }
                    last = queue.currentQueueEntryFlow.value ?: return@launch
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                status.value = HomeScreenViewModel.WaveStatus.FAILED
            }
        }
    }

    private suspend fun youtube(audio: PluginService, query: String): List<AudioSource> =
        limited(4_000) { plugins.withScope { audio.use { audioAPI.search(query) } } }.orEmpty()

    private suspend fun findRecording(audio: PluginService, track: MetadataTrack): Pair<AudioSource.Basic, String?>? {
        val artists = track.artists.map { it.name }
        return youtube(audio, (artists.take(2) + track.title).joinToString(" "))
            .mapNotNull { audioSource ->
                val match = matchWaveRecording(track.title, artists, audioSource.title, audioSource.artist) ?: return@mapNotNull null
                Triple(audioSource, match.score, match.version)
            }.maxByOrNull { it.second }?.let { (best, _, version) ->
                (if (best is AudioSource.Streamed) best.toBasic() else best as AudioSource.Basic) to version
            }
    }
}
