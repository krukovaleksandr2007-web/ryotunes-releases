package org.spotube.spotube.modules.artist

import kotlinx.datetime.LocalDate
import org.spotube.plugin_interfaces.plugin_apis.metadata.artist.MetadataArtist
import org.spotube.plugin_interfaces.plugin_apis.metadata.track.MetadataTrack

private val artistWhitespace = Regex("""[\s\u00a0\u2007\u202f]+""")
private val invisibleArtistChars = Regex("""[\u200b\u200c\u200d\ufeff]""")
private val topicArtistSuffix = Regex("""\s+[-–—]\s+topic$""", RegexOption.IGNORE_CASE)

internal fun cleanArtistDisplayName(name: String): String =
    topicArtistSuffix.replace(artistWhitespace.replace(invisibleArtistChars.replace(name, ""), " ").trim(), "").trim()

/** Keep meaningful punctuation and avoid guessing aliases/transliterations. */
internal fun artistLibraryKey(name: String): String =
    cleanArtistDisplayName(name).lowercase().replace('ё', 'е')

internal fun distinctCatalogArtists(artists: List<MetadataArtist.Basic>): List<MetadataArtist.Basic> =
    artists.filter { it.id.isNotBlank() && artistLibraryKey(it.name).isNotBlank() }
        .distinctBy { artistLibraryKey(it.name) }
        .map { artist ->
            val displayName = cleanArtistDisplayName(artist.name)
            if (displayName == artist.name) artist else artist.copy(name = displayName)
        }

private val releaseDatePattern = Regex("""^(\d{4})(?:-(\d{2})(?:-(\d{2}))?)?(?:T.*)?$""")

internal fun artistReleaseEpochMillis(releaseDate: String?): Long? {
    val (y, m, d) = releaseDatePattern.matchEntire(releaseDate?.trim().orEmpty())?.destructured ?: return null
    if (y.toInt() !in 1850..2200) return null
    return runCatching { LocalDate(y.toInt(), m.toIntOrNull() ?: 1, d.toIntOrNull() ?: 1).toEpochDays() * 86_400_000L }
        .getOrNull()
}

internal fun newestArtistSongs(tracks: List<MetadataTrack>): List<MetadataTrack> {
    val dates = mutableMapOf<String?, Long>()
    return tracks.map { row ->
        val date = row.album?.releaseDate
        row to dates.getOrPut(date) { artistReleaseEpochMillis(date) ?: Long.MIN_VALUE }
    }.sortedByDescending { it.second }.map { it.first }
}
