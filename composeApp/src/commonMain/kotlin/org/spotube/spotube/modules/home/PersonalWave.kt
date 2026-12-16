package org.spotube.spotube.modules.home

import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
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
import org.spotube.spotube.modules.plugin.PluginEntry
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
                if (artist) it.copy(hiddenArtists = it.hiddenArtists + waveArtistKey(names.firstOrNull().orEmpty()))
                else it.copy(hiddenSongs = it.hiddenSongs + waveDedupeKey(entry.track.title, names))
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
        val youtube: List<MetadataTrack>,
        val local: List<MetadataTrack>,
        val recent: List<org.spotube.spotube.modules.profile.ListeningEntry>,
    ) {
        private val likedIds = (spotify + youtube + local).map { it.id }.toSet()
        private val knownSongs = (spotify + youtube + local).map {
            waveDedupeKey(it.title, it.artists.map { a -> a.name })
        }.toSet() + recent.map { waveDedupeKey(it.title, listOf(it.artist.substringBefore(", "))) }
        fun known(track: MetadataTrack): Boolean = track.id in likedIds ||
            waveDedupeKey(track.title, track.artists.map { it.name }) in knownSongs
        fun hasTaste() = spotify.isNotEmpty() || youtube.isNotEmpty() || local.isNotEmpty() || recent.isNotEmpty()
    }

    private fun catalogEntry(catalog: TrackCatalog) = (plugins.state.value as? PluginManagerStates.Data)
        ?.plugins.orEmpty().firstOrNull { it.isBrowseCatalog(catalog) }

    private suspend fun liked(entry: PluginEntry?): List<MetadataTrack> {
        entry ?: return emptyList()
        return limited(3_000) {
            plugins.withScope { plugins.withPluginService(entry) {
                metadataTrackAPI.savedTracks(PaginationStrategy.Offset(0, 50)).items
            } }
        }.orEmpty()
    }

    private suspend fun profile(spotify: PluginEntry?, youtube: PluginEntry?): Profile = coroutineScope {
        val local = async { saved.localFavoriteDetails.first().takeLast(100).asReversed() }
        val journalEntries = async { journal.snapshot().take(500) }
        val spotifyLikes = async { liked(spotify) }
        val youtubeLikes = async { liked(youtube) }
        Profile(spotifyLikes.await(), youtubeLikes.await(), local.await(), journalEntries.await())
    }

    private suspend fun catalogSearch(entry: PluginEntry, query: String, limit: Int): List<MetadataTrack> =
        limited(3_200) {
            plugins.withScope { plugins.withPluginService(entry) {
                metadataSearchAPI.searchTracks(query, PaginationStrategy.Offset(0, limit)).items.map { it.data }
            } }
        }.orEmpty()

    private suspend fun recommendationSeeds(
        entry: PluginEntry?, source: WaveProvider, taste: Profile, filters: WavePreferences,
        audio: PluginService,
    ): List<String> {
        entry ?: return emptyList()
        val nativeLikes = if (source == WaveProvider.SPOTIFY) taste.spotify else taste.youtube
        val context = filters.terms()
        // Typed/selected tastes can make a seed, but search results never enter the Wave itself.
        val requested = when {
            filters.genre.isNotBlank() -> context
            filters.startersList().isNotEmpty() && !taste.hasTaste() ->
                (filters.startersList().take(2) + context).filter(String::isNotBlank).joinToString(" ")
            else -> null
        }
        val filtered = requested?.let { catalogSearch(entry, it, 8) }.orEmpty()
        if (filters.genre.isNotBlank()) {
            // An explicit switch of genre must not silently revert to the old taste profile.
            return filtered.mapNotNull { waveProviderTrackId(source, it.id) }.distinct().take(4)
        }
        val localSeeds = taste.local.take(18)
        val native = (filtered + localSeeds + nativeLikes).filterNot {
            filters.blocks(it.title, it.artists.map { artist -> artist.name })
        }.distinctBy { waveArtistKey(it.artists.firstOrNull()?.name.orEmpty()).ifBlank { it.id } }
            .mapNotNull { waveProviderTrackId(source, it.id) }.distinct().take(6)
        if (native.size >= 3) return native

        // Transfer taste across catalogs using a verified match for a specific liked/listened song,
        // never a broad search for popular tracks or a match on the title alone.
        val examples = (localSeeds + taste.spotify + taste.youtube)
            .filterNot { filters.blocks(it.title, it.artists.map { a -> a.name }) }
            .map { it.title to it.artists.firstOrNull()?.name.orEmpty() } +
            taste.recent.filter { it.ms >= 30_000 }.sortedByDescending { it.ms }
                .map { it.title to it.artist.substringBefore(", ") }
        val seeds = native.toMutableList()
        for ((title, artist) in examples.filter { it.first.isNotBlank() && it.second.isNotBlank() }
            .distinctBy { waveArtistKey(it.second) }.take(3)) {
            if (filters.blocks(title, listOf(artist))) continue
            val key = waveDedupeKey(title, listOf(artist))
            val seed = if (source == WaveProvider.YOUTUBE) {
                youtube(audio, "$artist $title").firstOrNull {
                    matchWaveRecording(title, listOf(artist), it.title, it.artist)?.score == 100
                }?.id
            } else {
                catalogSearch(entry, "$artist $title", 6).firstOrNull {
                    waveDedupeKey(it.title, it.artists.map { credit -> credit.name }) == key
                }?.id
            }
            seed?.let { waveProviderTrackId(source, it) }?.let { if (it !in seeds) seeds += it }
            if (seeds.size >= 3) break
        }
        return seeds
    }

    private suspend fun recommendations(entry: PluginEntry?, ids: List<String>): List<MetadataTrack> {
        if (entry == null || ids.isEmpty()) return emptyList()
        return limited(4_000) {
            plugins.withScope { plugins.withPluginService(entry) {
                metadataTrackAPI.recommendationsBasedOnTracks(ids, 28)
            } }
        }.orEmpty()
    }

    private data class Suggested(val provider: WaveProvider, val track: MetadataTrack)

    private fun Suggested.youtubeRecording(): Pair<AudioSource.Basic, String?>? {
        if (provider != WaveProvider.YOUTUBE) return null
        val id = waveProviderTrackId(provider, track.id) ?: return null
        return AudioSource.Basic(
            id = id, title = track.title, artist = track.artists.joinToString(", ") { it.name },
            album = track.album?.title, thumbnails = track.thumbnails.orEmpty(),
            externalUri = track.externalUri, confidence = 1f,
        ) to waveVersionFromTitle(track.title)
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
                val spotify = catalogEntry(TrackCatalog.Spotify)
                val youtube = catalogEntry(TrackCatalog.YouTubeMusic)
                val taste = profile(spotify, youtube)
                val filters = settings.value
                if (!filters.onboarded && !taste.hasTaste() &&
                    filters.starters.isBlank() && filters.genre.isBlank()) {
                    chooseTastes.value = true
                    status.value = HomeScreenViewModel.WaveStatus.READY
                    return@launch
                }
                val before = queue.currentQueueEntryFlow.value
                val session = Random.nextLong().toString()
                val used = hashSetOf<String>()
                val tried = hashSetOf<Pair<WaveProvider, String>>()
                val usedIsrc = hashSetOf<String>()
                val videos = hashSetOf<String>()
                var total = 0
                var familiar = 0
                var lastProvider: WaveProvider? = null
                val recentArtists = ArrayDeque<String>()
                val priorArtist = (before as? QueueEntry.StreamingTrack)?.track?.artists?.firstOrNull()?.name
                if (waveLabel(before) != null && !priorArtist.isNullOrBlank()) recentArtists.addLast(priorArtist)
                var attempts = 0
                val candidates = mutableListOf<Suggested>()
                val today = Clock.System.now().toLocalDateTime(TimeZone.currentSystemDefault()).date
                val catalogs = mapOf(WaveProvider.SPOTIFY to spotify, WaveProvider.YOUTUBE to youtube)
                val pending = mutableMapOf<WaveProvider, Deferred<WaveRadioPage<MetadataTrack>>>()
                fun fetch(provider: WaveProvider, ids: List<String>? = null) {
                    val catalog = catalogs[provider] ?: return
                    pending[provider] = async {
                        val seeds = ids ?: limited(7_500) {
                            recommendationSeeds(catalog, provider, taste, filters, audio)
                        }.orEmpty().take(4)
                        // Native radio uses one seed per request for both providers.
                        val tracks = recommendations(catalog, seeds.take(1))
                        WaveRadioPage(tracks, seeds.drop(1))
                    }
                }
                catalogs.keys.forEach { fetch(it) }
                val recentIds = taste.recent.take(10).map {
                    waveDedupeKey(it.title, listOf(it.artist.substringBefore(", ")))
                }.toSet()

                fun accepts(track: MetadataTrack) = !settings.value.blocks(track.title, track.artists.map { it.name }) &&
                    track.artists.any { it.name.isNotBlank() } && !isWaveCover(track.title) &&
                    (!filters.recentOnly || isRecentWaveRelease(track.album?.releaseDate, today))

                fun addTracks(provider: WaveProvider, tracks: List<MetadataTrack>) {
                    val known = candidates.map { it.provider to it.track.id }.toHashSet()
                    candidates += tracks.mapNotNull { track ->
                        val key = provider to track.id
                        if (waveProviderTrackId(provider, track.id) != null &&
                            track.title.isNotBlank() && accepts(track) && key !in tried && known.add(key))
                            Suggested(provider, track)
                        else null
                    }
                }

                fun hasMore() = pending.isNotEmpty()

                suspend fun replenishPool(wait: Boolean) {
                    while (pending.isNotEmpty()) {
                        val ready = pending.filterValues { it.isCompleted }
                        if (ready.isEmpty() && !wait) return
                        val (provider, page) = awaitWaveProvider(ready.ifEmpty { pending })
                        pending.remove(provider)
                        addTracks(provider, page.tracks)
                        if (page.remainingSeeds.isNotEmpty()) fetch(provider, page.remainingSeeds)
                        // Don't wait for a slow or unavailable catalog while another has candidates.
                        if (ready.isEmpty()) return
                    }
                }

                fun pick(allowDenseFallback: Boolean): Suggested? {
                    val remaining = candidates.filter { (_, t) ->
                        val key = waveDedupeKey(t.title, t.artists.map { it.name })
                        accepts(t) && key !in used && key !in recentIds &&
                            t.isrcCode?.takeIf(String::isNotBlank)?.uppercase() !in usedIsrc
                    }
                    val ratio = settings.value.familiar
                    val order = waveProviderOrder(lastProvider)
                    return order.firstNotNullOfOrNull { provider ->
                        nextWaveCandidate(
                            remaining.filter { it.provider == provider }, { taste.known(it.track) },
                            ratio, familiar, total, recentArtists.lastOrNull(),
                            { it.track.artists.firstOrNull()?.name.orEmpty() },
                            recentArtists = recentArtists.toList(), allowDenseFallback = allowDenseFallback,
                        )
                    }
                }

                suspend fun next(): QueueEntry.StreamingTrack? {
                    repeat(12) {
                        if (plugins.selectedAudioPlugin.value !== audio) return null
                        // Use new pages as they arrive. A slow provider must not block a healthy one.
                        replenishPool(wait = false)
                        val choice = pick(false) ?: run {
                            val dense = pick(true)
                            if (hasMore()) {
                                if (dense == null) replenishPool(wait = true)
                                else withTimeoutOrNull(250) { replenishPool(wait = true) }
                            }
                            pick(false) ?: dense ?: pick(true)
                        }
                        if (choice == null) { if (!hasMore()) return null; return@repeat }
                        candidates.remove(choice)
                        val (provider, track) = choice
                        tried.add(provider to track.id)
                        val (hint, version) = choice.youtubeRecording() ?: findRecording(audio, track) ?: return@repeat
                        if (!accepts(track) || settings.value.blocks(hint.title, track.artists.map { it.name }) ||
                            !videos.add(hint.id)) return@repeat
                        val key = waveDedupeKey(track.title, track.artists.map { it.name })
                        if (!used.add(key)) return@repeat
                        track.isrcCode?.takeIf(String::isNotBlank)?.let { usedIsrc += it.uppercase() }
                        if (sources.getTrackSource(track, audio.pluginId)?.id != hint.id) {
                            sources.saveTrackSource(track, hint, audio.pluginId)
                            streams.invalidateCachedStreamUrl(track.id)
                        }
                        lastProvider = provider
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
                            if (++attempts >= 3 && !hasMore()) return@launch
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
