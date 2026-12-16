package org.spotube.spotube.modules.home

import kotlinx.coroutines.Deferred
import kotlinx.coroutines.selects.select
import kotlinx.serialization.Serializable
import kotlinx.datetime.LocalDate
import kotlin.random.Random

@Serializable
internal data class WavePreferences(
    val mood: String = "",
    val genre: String = "",
    val activity: String = "",
    val language: String = "",
    val familiar: Int = 20,
    val starters: String = "",
    val onboarded: Boolean = false,
    val hiddenSongs: Set<String> = emptySet(),
    val hiddenArtists: Set<String> = emptySet(),
    val recentOnly: Boolean = false,
) {
    fun terms(): String = listOf(mood, genre, activity, language, if (recentOnly) "новые релизы" else "")
        .filter { it.isNotBlank() }.joinToString(" ")
    fun resetFilters() = copy(mood = "", genre = "", activity = "", language = "", familiar = 20, recentOnly = false)
    fun startersList(): List<String> = starters.split(',').map(String::trim).filter(String::isNotBlank).take(6)
    fun blocks(title: String, artists: List<String>): Boolean =
        songKey(title, artists) in hiddenSongs || waveDedupeKey(title, artists) in hiddenSongs ||
            artists.any { candidate ->
                val key = waveArtistKey(candidate)
                key.isNotEmpty() && hiddenArtists.any { waveArtistKey(it) == key }
            }
}

internal fun isRecentWaveRelease(date: String?, today: LocalDate): Boolean {
    val parsed = runCatching { LocalDate.parse(date.orEmpty()) }.getOrNull() ?: return false
    return (today.toEpochDays().toLong() - parsed.toEpochDays().toLong()) in 0L..90L
}

private val nonWords = Regex("[^\\p{L}\\p{N}]+")
internal fun waveKey(value: String) = value.lowercase().replace('ё', 'е').replace(nonWords, " ").trim()
private val videoExtras = Regex("""[\[(](?:official (?:music )?(?:video|audio)|lyrics?|премьера клипа|клип)[^\])]*[\])]""", RegexOption.IGNORE_CASE)
private val cover = Regex("""(?:\bcover\b|\btribute\b|(?:^|\W)кавер(?:$|\W))""", RegexOption.IGNORE_CASE)
private val versionRules = listOf(
    "Концертная версия" to Regex("""\blive\b|концерт|выступление""", RegexOption.IGNORE_CASE),
    "Ремикс" to Regex("""\bremix\b|ремикс|mashup""", RegexOption.IGNORE_CASE),
    "Акустика" to Regex("""acoustic|акустик""", RegexOption.IGNORE_CASE),
    "Ускоренная версия" to Regex("""sped.up|speed.up|nightcore|ускоренн""", RegexOption.IGNORE_CASE),
    "Замедленная версия" to Regex("""slowed|замедленн""", RegexOption.IGNORE_CASE),
    "Инструментал" to Regex("""instrumental|инструментал|караоке|karaoke""", RegexOption.IGNORE_CASE),
    "Другая запись" to Regex("""remaster|demo|ремастер|демо|alternate version""", RegexOption.IGNORE_CASE),
)
private fun titleKey(title: String) = waveKey(title.replace(videoExtras, ""))
internal fun waveArtistKey(name: String): String =
    waveKey(name).removeSuffix(" topic").removeSuffix(" official").removeSuffix(" vevo").trim()
internal fun songKey(title: String, artists: List<String>): String {
    val name = waveArtistKey(artists.firstOrNull().orEmpty())
    var song = titleKey(title)
    if (name.isNotEmpty()) song = song.removePrefix("$name ").removeSuffix(" $name").trim()
    return "$song|$name"
}
private fun includes(haystack: String, needle: String): Boolean =
    needle.isNotEmpty() && " $haystack ".contains(" $needle ")

@Serializable
internal data class WaveLabel(val session: String, val version: String? = null)
internal const val WAVE_MARKER = "ryotunes-wave:"
internal fun String.isWaveEntry() = startsWith(WAVE_MARKER)

internal data class WaveMatch(val score: Int, val version: String? = null)

internal fun matchWaveRecording(title: String, artists: List<String>, candidate: String, uploader: String?): WaveMatch? {
    val target = titleKey(title)
    val recording = titleKey(candidate)
    if (target.isBlank() || !includes(recording, target)) return null
    if (cover.containsMatchIn(candidate) && !cover.containsMatchIn(title)) return null
    val knownArtist = artists.map(::waveKey).filter { it.isNotBlank() }
    val channel = waveKey(uploader.orEmpty())
    if (knownArtist.isNotEmpty() && knownArtist.none { includes(recording, it) || includes(channel, it) }) return null
    // Alternate versions are allowed, but never silently override the requested recording.
    val extra = " " + recording.replaceFirst(target, "") + " "
    val alternate = versionRules.firstOrNull { (_, rule) -> rule.containsMatchIn(extra) }?.first
    return WaveMatch(if (alternate == null) 100 else 60, alternate)
}

private val versionWords = listOf(
    "live", "remix", "ремикс", "acoustic", "акустик", "sped up", "speed up", "slowed", "nightcore", "instrumental",
    "инструментал", "karaoke", "караоке", "remaster", "remastered", "ремастер", "demo", "демо", "version", "версия", "edit",
    "radio", "extended", "mashup", "feat", "ft", "prod", "official", "lyrics", "lyric", "клип", "audio", "video",
    "ost", "из фильма", "концерт", "выступление",
)
private val bracketGroup = Regex("""[\[(][^\])]*[\])]""")
private fun hasVersionWord(text: String): Boolean {
    val padded = " " + waveKey(text) + " "
    return versionWords.any { padded.contains(" $it ") }
}

/**
 * Identity of a song for removing duplicates: unlike [songKey] it also ignores live / remix / remaster /
 * acoustic / feat. tags in brackets and after a dash, so "Song", "Song (Live)" and "Song - Remastered 2011"
 * are one song. [songKey] stays as it was: hidden songs are stored with it.
 */
internal fun waveDedupeKey(title: String, artists: List<String>): String {
    var clean = title.replace(bracketGroup) { if (hasVersionWord(it.value)) "" else it.value }
    for (dash in listOf(" - ", " – ", " — ")) {
        val at = clean.lastIndexOf(dash)
        if (at <= 0 || !hasVersionWord(clean.substring(at + dash.length))) continue
        // "Artist - Live and Let Die": the part before the dash is the artist, not the song.
        if (waveKey(clean.substring(0, at)) == waveArtistKey(artists.firstOrNull().orEmpty())) continue
        clean = clean.substring(0, at)
    }
    return songKey(clean, artists)
}

/**
 * Order of candidates before picking. A mostly-new mix (low familiar share) puts artists the person has not
 * liked or played first; the other mixes keep favourite artists first.
 */
internal fun <T> orderWaveCandidates(items: List<T>, ratio: Int, affinity: (T) -> Double): List<T> =
    if (ratio <= 30) items.sortedBy(affinity) else items.sortedByDescending(affinity)

internal fun isWaveCover(title: String) = cover.containsMatchIn(title)

internal fun waveVersionFromTitle(title: String): String? =
    versionRules.firstOrNull { (_, rule) -> rule.containsMatchIn(title) }?.first

/** Equal influence per available channel, regardless of the number of plays in each channel. */
internal fun waveArtistAffinity(spotify: List<String>, local: List<String>): Map<String, Double> {
    val channels = listOf(spotify, local).map { entries -> entries.map(::waveArtistKey).filter(String::isNotBlank) }
        .filter { it.isNotEmpty() }
    val weights = mutableMapOf<String, Double>()
    channels.forEach { channel ->
        for (artist in channel) weights[artist] = (weights[artist] ?: 0.0) + 1.0 / (channels.size * channel.size)
    }
    return weights
}

/** Defer recently queued artists, and never autoplay the same known artist consecutively. */
internal fun <T> nextWaveCandidate(
    items: List<T>, familiar: (T) -> Boolean, ratio: Int, familiarPlayed: Int, total: Int,
    previousArtist: String?, artist: (T) -> String, random: Random = Random.Default,
    recentArtists: List<String> = emptyList(),
    allowDenseFallback: Boolean = true,
): T? {
    val share = ratio.coerceIn(0, 100)
    val canPlayFamiliar = share * (total + 1) >= (familiarPlayed + 1) * 100
    val known = if (canPlayFamiliar) items.filter(familiar) else emptyList()
    val discovery = if (share == 100) emptyList() else items.filterNot(familiar)
    val previous = waveArtistKey(previousArtist.orEmpty())
    val recent = recentArtists.takeLast(8).map(::waveArtistKey).filter(String::isNotBlank)
    fun key(item: T) = waveArtistKey(artist(item))
    fun separated(item: T): Boolean = key(item).let { it.isBlank() || it != previous }
    fun rested(item: T): Boolean = key(item).let { key ->
        key.isBlank() || (key !in recent.takeLast(3) && recent.count { it == key } < 2)
    }
    fun ranked(pool: List<T>, rest: Boolean): List<T> = pool.asSequence()
        .filter { separated(it) && (!rest || rested(it)) }
        .distinctBy { item -> key(item).takeIf(String::isNotBlank) ?: item }
        .take(3).toList()
    val eligible = ranked(known, true).ifEmpty { ranked(discovery, true) }.ifEmpty {
        if (allowDenseFallback) ranked(known, false).ifEmpty { ranked(discovery, false) } else emptyList()
    }
    return eligible.randomOrNull(random)
}


internal enum class WaveProvider { SPOTIFY, YOUTUBE }

private val spotifySeedId = Regex("[A-Za-z0-9]{22}")
private val youtubeSeedId = Regex("[A-Za-z0-9_-]{11}")

/** Never send a track identifier from one catalog to the other catalog's radio endpoint. */
internal fun waveProviderTrackId(source: WaveProvider, id: String): String? =
    id.takeIf { (if (source == WaveProvider.SPOTIFY) spotifySeedId else youtubeSeedId).matches(it) }

/** Alternate based on the track actually queued; if one catalog is empty, the other stays available. */
internal fun waveProviderOrder(last: WaveProvider?): List<WaveProvider> =
    if (last == WaveProvider.SPOTIFY) listOf(WaveProvider.YOUTUBE, WaveProvider.SPOTIFY)
    else listOf(WaveProvider.SPOTIFY, WaveProvider.YOUTUBE)


internal data class WaveRadioPage<T>(val tracks: List<T>, val remainingSeeds: List<String>)

/** Use whichever radio page becomes available first; the other request stays active. */
internal suspend fun <T> awaitWaveProvider(
    requests: Map<WaveProvider, Deferred<WaveRadioPage<T>>>,
): Pair<WaveProvider, WaveRadioPage<T>> {
    require(requests.isNotEmpty())
    return select {
        requests.forEach { (provider, result) ->
            result.onAwait { page -> provider to page }
        }
    }
}
