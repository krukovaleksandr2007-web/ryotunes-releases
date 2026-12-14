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

package org.spotube.spotube.core.zipline.plugin_apis.lrclib

import io.ktor.client.call.body
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.plugins.defaultRequest
import io.ktor.client.request.get
import io.ktor.client.request.parameter
import io.ktor.http.HttpStatusCode
import io.ktor.http.isSuccess
import io.ktor.http.userAgent
import io.ktor.serialization.kotlinx.json.json
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import org.koin.core.component.KoinComponent
import org.koin.core.component.inject
import org.spotube.plugin_interfaces.plugin_apis.lyrics.LyricsAPI
import org.spotube.plugin_interfaces.plugin_apis.lyrics.LyricsLine
import org.spotube.plugin_interfaces.plugin_apis.lyrics.LyricsResponse
import org.spotube.plugin_interfaces.plugin_apis.metadata.track.MetadataTrack
import org.spotube.spotube.core.audioplayer.isUsableArtistCredit
import org.spotube.spotube.core.network.HttpClientFactory
import org.spotube.spotube.core.network.HttpJson
import kotlin.math.abs
import kotlin.math.roundToLong

@Serializable
internal data class LRCLibResponse(
    val trackName: String,
    val artistName: String,
    val albumName: String? = null,
    val duration: Double? = null,
    val instrumental: Boolean = false,
    val plainLyrics: String? = null,
    val syncedLyrics: String? = null,
)

private const val LRCLIB_API = "https://lrclib.net/api/"
private val officialVideoSuffix = Regex(
    """\s*[\[(](?:(?:official\s+)?(?:music\s+video|video|audio|lyric\s+video|lyrics|visualizer)|официальный\s+клип|клип)[\])]\s*$""",
    RegexOption.IGNORE_CASE,
)
private val topicSuffix = Regex("""\s+[-–—]\s+Topic\s*$""", RegexOption.IGNORE_CASE)
private val titleSeparator = Regex("""\s+[-–—]\s+""")
private val wordSeparator = Regex("""[^\p{L}\p{N}]+""")
private val lrcTimestamp = Regex("""\[(\d{1,3}):([0-5]\d)(?:[.:](\d{1,3}))?\]""")

internal data class LyricsQuery(val title: String, val artist: String)

internal fun lyricsQueries(title: String, artists: List<String>): List<LyricsQuery> {
    val cleanTitle = officialVideoSuffix.replace(title.trim(), "").trim()
    if (cleanTitle.isEmpty()) return emptyList()
    val artist = artists.asSequence().map { topicSuffix.replace(it.trim(), "").trim() }
        .firstOrNull { isUsableArtistCredit(it) && !it.equals("<unknown>", ignoreCase = true) }
    val parts = titleSeparator.split(cleanTitle, limit = 2)
    val split = if (parts.size == 2 && isUsableArtistCredit(parts[0]) && parts[1].isNotBlank()) {
        LyricsQuery(parts[1].trim(), parts[0].trim())
    } else null
    val known = artist?.let { LyricsQuery(cleanTitle, it) }
    // A structured "Artist - Song" title can supply credits missing from a video result.
    return (if (split != null && artist != null && identity(artist) == identity(split.artist)) {
        listOfNotNull(split, known)
    } else listOfNotNull(known, split)).distinct()
}

private fun identity(value: String) =
    wordSeparator.replace(value.lowercase().replace('ё', 'е'), " ").trim()

internal fun matchLyrics(
    candidates: List<LRCLibResponse>,
    query: LyricsQuery,
    durationMs: Long,
    album: String?,
): LRCLibResponse? {
    val title = identity(query.title)
    val artist = identity(query.artist)
    if (title.isEmpty() || artist.isEmpty()) return null
    val matches = candidates.filter {
        identity(it.trackName) == title && identity(it.artistName) == artist &&
            (durationMs <= 0 || it.duration?.let { seconds -> abs(seconds * 1000 - durationMs) <= 2_000 } == true)
    }
    val albumMatches = album?.takeIf { it.isNotBlank() }?.let { name ->
        matches.filter { identity(it.albumName.orEmpty()) == identity(name) }
    }.orEmpty()
    val variants = albumMatches.ifEmpty { matches }.distinctBy { Triple(it.instrumental, it.plainLyrics, it.syncedLyrics) }
    return variants.singleOrNull()
}

internal fun parseLyricsTimestamps(lrc: String): List<LyricsLine> =
    lrc.lineSequence().flatMap { line ->
        // Only consume tags at the start; bracketed text in the lyric itself is kept.
        val times = lrcTimestamp.findAll(line).takeWhileConsecutive()
        val end = times.lastOrNull()?.range?.last ?: return@flatMap emptySequence()
        val text = line.substring(end + 1).trim()
        times.asSequence().map { stamp ->
            val millis = stamp.groupValues[3].padEnd(3, '0').toLong()
            val time = stamp.groupValues[1].toLong() * 60_000L + stamp.groupValues[2].toLong() * 1_000L
            LyricsLine(time = time + millis, text = text)
        }
    }.sortedBy { it.time }.toList()

private fun Sequence<MatchResult>.takeWhileConsecutive(): List<MatchResult> {
    var next = 0
    return takeWhile {
        if (it.range.first != next) false else {
            next = it.range.last + 1
            true
        }
    }.toList()
}

class RealLRCLibLyricsAPI : LyricsAPI, KoinComponent {
    private val httpClientFactory: HttpClientFactory by inject()
    private val httpClient by lazy {
        httpClientFactory.create {
            install(HttpTimeout) { requestTimeoutMillis = 6_000 }
            install(ContentNegotiation) { json(HttpJson) }
            defaultRequest { userAgent("Ryotunes Android LRCLib lyrics") }
        }
    }

    private suspend inline fun <reified T> fetch(
        endpoint: String,
        query: LyricsQuery,
        album: String? = null,
        durationMs: Long = 0,
    ): T? {
        val response = httpClient.get(LRCLIB_API + endpoint) {
            parameter("track_name", query.title)
            parameter("artist_name", query.artist)
            album?.let { parameter("album_name", it) }
            if (durationMs > 0) parameter("duration", (durationMs / 1000.0).roundToLong())
        }
        if (response.status == HttpStatusCode.NotFound) return null
        check(response.status.isSuccess()) { "LRCLib HTTP ${response.status.value}" }
        return response.body()
    }

    override suspend fun getLyrics(track: MetadataTrack): LyricsResponse? = withContext(Dispatchers.IO) {
        val album = track.album?.title?.takeIf { it.isNotBlank() }
        val duration = track.durationMs
        for (query in lyricsQueries(track.title, track.artists.map { it.name })) {
            val result = if (album != null && duration > 0) {
                fetch<LRCLibResponse>("get-cached", query, album, duration)
            } else null
            val record = result ?: fetch<List<LRCLibResponse>>("search", query)
                ?.let { matchLyrics(it, query, duration, album) } ?: continue
            if (record.instrumental) return@withContext null
            val synced = record.syncedLyrics?.let(::parseLyricsTimestamps)
                ?.takeIf { lines -> lines.any { it.text.isNotBlank() } }
            val plain = record.plainLyrics?.takeIf { it.isNotBlank() }
            if (synced != null || plain != null) {
                return@withContext LyricsResponse(syncedLyrics = synced, plainLyrics = plain)
            }
        }
        null
    }
}
