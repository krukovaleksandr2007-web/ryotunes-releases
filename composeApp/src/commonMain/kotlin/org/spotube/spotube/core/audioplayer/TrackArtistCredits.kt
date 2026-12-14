package org.spotube.spotube.core.audioplayer

import org.spotube.plugin_interfaces.plugin_apis.metadata.track.MetadataTrack
import kotlin.math.abs

private val timeToken = Regex("""^(?:\d{1,2}:)?\d{1,3}:[0-5]\d$""")
private val timeWithUnits = Regex("""(?i)^\d+(?:[.,]\d+)?\s*(?:сек(?:\.|унд[аы]?)?|мин(?:\.|ут[аы]?)?|seconds?|minutes?|s|min)$""")
private val creditSeparators = Regex("""[^\p{L}\p{N}]+""")
private val titleParts = Regex("""\s+[-–—]\s+""")
private val topicSuffix = Regex("""\s*[-–—]\s*topic\s*$""", RegexOption.IGNORE_CASE)

internal fun isUsableArtistCredit(value: String): Boolean {
    val title = value.trim().replace('\uFF1A', ':')
    return title.isNotEmpty() && !timeToken.matches(title) && !timeWithUnits.matches(title)
}

private fun artistKey(s: String) = creditKey(topicSuffix.replace(s, ""))
private fun creditKey(s: String) = creditSeparators.replace(s.lowercase().replace('ё', 'е'), " ").trim()
private fun recordingCode(track: MetadataTrack) =
    track.isrcCode?.uppercase()?.filter(Char::isLetterOrDigit)?.takeIf { it.length == 12 }

internal fun MetadataTrack.needsArtistConfirmation(): Boolean =
    artists.isEmpty() || artists.any { !isUsableArtistCredit(it.name) }

internal fun MetadataTrack.withCleanArtistCredits(): MetadataTrack {
    val valid = artists.filter { isUsableArtistCredit(it.name) }
    return if (valid.size == artists.size) this else copy(artists = valid)
}

internal fun MetadataTrack.asLocalArtistNames(spotifyTracks: List<MetadataTrack>): List<String> =
    confirmYoutubeArtistCredits(this, spotifyTracks).artists.map { it.name }

private fun timeFromCredits(track: MetadataTrack): Long {
    if (track.durationMs > 0) return track.durationMs
    return track.artists.asSequence().map { it.name.trim().replace('\uFF1A', ':') }
        .filter(timeToken::matches).map { value ->
            value.split(':').fold(0L) { total, field -> total * 60L + field.toLong() } * 1000L
        }.firstOrNull() ?: 0L
}

/** Spotify confirms only credits; the YouTube id, title, URL and audio routing remain untouched. */
internal fun confirmYoutubeArtistCredits(youtube: MetadataTrack, spotifyTracks: List<MetadataTrack>): MetadataTrack {
    val cleaned = youtube.withCleanArtistCredits()
    val duration = timeFromCredits(youtube)
    val rawKey = creditKey(youtube.title)
    val split = titleParts.split(youtube.title.trim(), limit = 2)
    val expectedArtists = cleaned.artists.map { artistKey(it.name) }.filter { it.isNotBlank() }.toSet()
    val youtubeCode = recordingCode(youtube)

    val strong = mutableListOf<MetadataTrack>()
    val byTitleAndTime = mutableListOf<MetadataTrack>()
    for (candidate in spotifyTracks) {
        if (candidate.artists.isEmpty() || candidate.needsArtistConfirmation()) continue
        val spotifyArtists = candidate.artists.map { artistKey(it.name) }.filter { it.isNotBlank() }.toSet()
        if (spotifyArtists.isEmpty()) continue
        val spotifyCode = recordingCode(candidate)
        if (youtubeCode != null && spotifyCode != null) {
            if (youtubeCode == spotifyCode) strong += candidate
            continue
        }
        val catalogTitle = creditKey(candidate.title)
        if (catalogTitle.isBlank()) continue
        val creditedPrefixMatches = split.size == 2 &&
            artistKey(split[0]) in spotifyArtists && creditKey(split[1]) == catalogTitle
        if (rawKey != catalogTitle && !creditedPrefixMatches) continue
        val distance = if (duration > 0 && candidate.durationMs > 0) abs(duration - candidate.durationMs) else null
        if (distance != null && distance > 3_000) continue
        val knownArtistMatches = expectedArtists.any { it in spotifyArtists } || creditedPrefixMatches
        if (knownArtistMatches) {
            strong += candidate
        } else if (expectedArtists.isEmpty() && distance != null && distance <= 1_500 &&
            catalogTitle.count { it.isLetterOrDigit() } >= 7) {
            byTitleAndTime += candidate
        }
    }
    val matches = strong.ifEmpty { byTitleAndTime }
    val names = matches.groupBy { track -> track.artists.map { artistKey(it.name) }.sorted() }
    val confirmed = names.values.singleOrNull()?.firstOrNull() ?: return cleaned
    // Do not feed Spotify-only artist IDs into the YouTube catalog's artist navigation.
    val byName = cleaned.artists.associateBy { artistKey(it.name) }
    return cleaned.copy(artists = confirmed.artists.map { artist ->
        val original = byName[artistKey(artist.name)]
        original?.copy(name = artist.name) ?: artist.copy(id = "", externalUri = null)
    })
}
