package org.spotube.spotube.modules.profile

import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import org.spotube.spotube.core.audioplayer.AudioPlayerInterface
import org.spotube.spotube.core.audioplayer.AudioPlayerQueue
import org.spotube.spotube.core.audioplayer.PlayerState
import org.spotube.spotube.core.audioplayer.QueueEntry
import org.spotube.spotube.core.db.Database
import kotlin.time.Clock

@Serializable
internal data class ListeningEntry(val at: Long, val title: String, val artist: String, val ms: Long)

internal data class ListeningDashboard(
    val plays: Int = 0,
    val minutes: Long = 0,
    val artists: List<Pair<String, Int>> = emptyList(),
    val recent: List<ListeningEntry> = emptyList(),
    val dailyMinutes: List<Long> = List(7) { 0L },
)

/** Local statistics independent of Last.fm or any other connected service. */
internal class ListeningJournal(database: Database, player: AudioPlayerInterface, queue: AudioPlayerQueue) {
    private val store = database.settingsDataStore
    private val key = stringPreferencesKey("ryotunes_listening_journal_v1")
    private val json = Json { ignoreUnknownKeys = true }
    private fun read(raw: String?): List<ListeningEntry> =
        raw?.let { runCatching { json.decodeFromString<List<ListeningEntry>>(it) }.getOrNull() }.orEmpty()
    private val worker = CoroutineScope(Dispatchers.Default + SupervisorJob())
    val entries = store.data.map { it[key] }.distinctUntilChanged().map(::read)
        .flowOn(Dispatchers.Default).stateIn(worker, SharingStarted.WhileSubscribed(60_000), emptyList())

    suspend fun snapshot(): List<ListeningEntry> = read(store.data.first()[key])

    val dashboard = entries.map { all ->
        val now = Clock.System.now().toEpochMilliseconds()
        val week = all.filter { now - it.at in 0..604_800_000L }
        ListeningDashboard(
            week.size, week.sumOf { it.ms } / 60_000,
            week.filter { it.artist.isNotBlank() }.groupingBy { it.artist }
                .eachCount().entries.sortedByDescending { it.value }.take(5).map { it.key to it.value },
            all.take(25),
            (6 downTo 0).map { day ->
                week.filter { (now - it.at) / 86_400_000L == day.toLong() }.sumOf { it.ms } / 60_000
            },
        )
    }.flowOn(Dispatchers.Default)
        .stateIn(worker, SharingStarted.WhileSubscribed(60_000), ListeningDashboard())

    init {
        CoroutineScope(Dispatchers.IO + SupervisorJob()).launch {
            var active: QueueEntry? = null
            var start = 0L
            var previous = 0L
            var consumed = 0L
            var saved = 0L
            var wasPlaying = false
            suspend fun save() {
                val item = active ?: return
                if (consumed < 5_000 || saved == consumed) return
                val (title, artist) = when (item) {
                    is QueueEntry.StreamingTrack -> item.track.title to item.track.artists.joinToString(", ") { it.name }
                    is QueueEntry.LocalTrack -> item.name to item.artists.joinToString(", ")
                }
                try {
                    store.edit { p ->
                        val entry = ListeningEntry(start, title.take(200), artist.take(180), consumed)
                        p[key] = json.encodeToString((listOf(entry) + read(p[key]).filterNot { it.at == start }).take(900))
                    }
                    saved = consumed
                } catch (e: CancellationException) { throw e }
                catch (_: Exception) { /* statistics must not interrupt playback */ }
            }
            combine(queue.currentQueueEntryFlow, player.playerStateFlow, player.positionFlow) { e, s, p ->
                Triple(e, s == PlayerState.PLAYING, p.inWholeMilliseconds)
            }.collect { (entry, playing, pos) ->
                val restart = entry == active && playing && previous > 2_500 && pos < 1_000
                if (entry != active || restart) {
                    save()
                    active = entry
                    start = maxOf(Clock.System.now().toEpochMilliseconds(), start + 1)
                    previous = pos; consumed = 0; saved = 0; wasPlaying = playing
                } else {
                    val delta = pos - previous
                    if (entry != null && playing && wasPlaying && delta in 1..1_800) consumed += delta
                    previous = pos
                    if ((saved == 0L && consumed >= 5_000) || consumed - saved >= 10_000 || (wasPlaying && !playing)) save()
                    wasPlaying = playing
                }
            }
        }
    }
}
