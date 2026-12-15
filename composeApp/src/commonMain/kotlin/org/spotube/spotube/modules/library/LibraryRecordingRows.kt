package org.spotube.spotube.modules.library

import kotlin.math.abs
import org.spotube.plugin_interfaces.plugin_apis.metadata.track.MetadataTrack
import org.spotube.spotube.core.audioplayer.QueueEntry
import org.spotube.spotube.core.audioplayer.isUsableArtistCredit

internal fun QueueEntry.libraryLinkKey(): String = when (this) {
    is QueueEntry.LocalTrack -> "local:$url"
    is QueueEntry.StreamingTrack -> "online:${track.id}"
}

internal data class LibraryRecordingRows(
    val entries: List<QueueEntry>,
    val catalogTracksByRow: Map<String, List<MetadataTrack>>,
)

private val separators = Regex("""[^\p{L}\p{N}]+""")
private val filterWords = Regex("""\s+""")
private fun normalized(value: String) = separators.replace(value.lowercase().replace('ё', 'е'), " ").trim()
private data class Credits(val title: String, val artists: List<String>)
private fun credits(title: String, artists: List<String>): Credits? {
    val name = normalized(title)
    val names = artists.filter(::isUsableArtistCredit).map(::normalized).filter(String::isNotBlank).distinct().sorted()
    return if (name.isBlank() || names.isEmpty()) null else Credits(name, names)
}
private val isrcFormat = Regex("[A-Z]{2}[A-Z0-9]{3}[0-9]{7}")
private fun cleanIsrc(value: String?): String? =
    value?.uppercase()?.filter(Char::isLetterOrDigit)?.takeIf(isrcFormat::matches)

private class RecordingGroup {
    val locals = mutableListOf<QueueEntry.LocalTrack>()
    val tracks = mutableListOf<MetadataTrack>()
    val isrc: String? get() = tracks.firstNotNullOfOrNull { cleanIsrc(it.isrcCode) }
    val durations: List<Long> get() = (locals.map { it.duration } + tracks.map { it.durationMs }).filter { it > 0 }
}

/**
 * Merge known file↔catalog IDs first. Otherwise require full credits and a close duration or an exact
 * ISRC. Keep qualifiers in titles, and never merge tracks with different known recording codes.
 */
internal fun projectLibraryTracks(
    offline: OfflineLibraryRows,
    favorites: List<MetadataTrack>,
    provider: List<MetadataTrack>,
    query: String,
    favoriteAddedAt: Map<String, Long> = emptyMap(),
): LibraryRecordingRows {
    val groups = mutableListOf<RecordingGroup>()
    val byCredits = mutableMapOf<Credits, MutableSet<RecordingGroup>>()
    val byId = mutableMapOf<String, RecordingGroup>()
    fun find(key: Credits?, duration: Long, isrc: String?): RecordingGroup? =
        byCredits[key].orEmpty().filter { group ->
            val known = group.isrc
            if (isrc != null && known != null) isrc == known
            else duration > 0 && group.durations.let { it.isNotEmpty() && it.all { candidate -> abs(candidate - duration) <= 1_500 } }
        }.singleOrNull()
    fun register(group: RecordingGroup, key: Credits?, id: String?) {
        if (key != null) byCredits.getOrPut(key) { linkedSetOf() }.add(group)
        if (!id.isNullOrBlank()) byId[id] = group
    }
    fun newGroup() = RecordingGroup().also(groups::add)

    // Index liked catalog metadata before grouping, so a known download never depends on tags.
    val catalog = (favorites.asReversed().asSequence() + provider.asSequence())
        .filter { it.id.isNotBlank() }.distinctBy { it.id }.toList()
    val catalogById = catalog.associateBy { it.id }
    offline.entries.forEach { local ->
        val id = offline.sourceIds[local.url]
        val known = catalogById[id]
        val key = known?.let { credits(it.title, it.artists.map { artist -> artist.name }) }
            ?: credits(local.name, local.artists)
        val isrc = cleanIsrc(known?.isrcCode)
        val group = byId[id] ?: find(key, local.duration, isrc) ?: newGroup()
        group.locals += local
        if (known != null && group.tracks.none { it.id == known.id }) group.tracks += known
        register(group, key, id)
    }
    catalog.forEach { track ->
        val key = credits(track.title, track.artists.map { it.name })
        val group = byId[track.id] ?: find(key, track.durationMs, cleanIsrc(track.isrcCode)) ?: newGroup()
        if (group.tracks.none { it.id == track.id }) group.tracks += track
        register(group, key, track.id)
    }

    val terms = query.trim().split(filterWords).filter(String::isNotEmpty)
    fun matches(text: String) = terms.all { text.contains(it, ignoreCase = true) }
    val links = mutableMapOf<String, List<MetadataTrack>>()
    val sorted = buildList {
        for (group in groups) {
            if (terms.isNotEmpty() &&
                group.locals.none { matches("${it.name} ${it.artists.joinToString()} ${it.album.orEmpty()}") } &&
                group.tracks.none { matches("${it.title} ${it.artists.joinToString { artist -> artist.name }} ${it.album?.title.orEmpty()}") }) {
                continue
            }
            val row: QueueEntry = group.locals.firstOrNull() ?: QueueEntry.StreamingTrack(group.tracks.first(), "")
            links[row.libraryLinkKey()] = group.tracks.toList()
            val timestamp = (group.tracks.mapNotNull { favoriteAddedAt[it.id] } +
                group.locals.mapNotNull { offline.addedAtByPath[it.url] }).maxOrNull() ?: 0L
            add(row to timestamp)
        }
    }.sortedByDescending { it.second }.map { it.first }
    return LibraryRecordingRows(sorted, links)
}
