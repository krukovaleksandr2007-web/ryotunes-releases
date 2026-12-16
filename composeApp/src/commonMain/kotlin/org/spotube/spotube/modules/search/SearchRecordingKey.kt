package org.spotube.spotube.modules.search

private val isrcPattern = Regex("[A-Z]{2}[A-Z0-9]{3}[0-9]{7}")
private val whiteSpace = Regex("\\s+")
private val commonHyphens = Regex("[\\u2010\\u2011\\u2012\\u2013\\u2014\\u2212]")
private val timeOnly = Regex("""(?:\d{1,2}:)?\d{1,3}:[0-5]\d""")
private val timeWithUnits = Regex("""\d+(?:[.,]\d+)?\s*(?:сек(?:\.|унд[аы]?)?|мин(?:\.|ут[аы]?)?|seconds?|minutes?|s|min)""")
private val topicSuffix = Regex("""\s+-\s+topic$""")
private val versionQualifier = Regex(
    """(?:[(\[]|\s+-\s+)(?:\d{4}\s+)?(?:live|acoustic|karaoke|cover|remix|remaster(?:ed)?|radio edit|instrumental|sped up|slowed|demo|лайв|караоке|кавер|ремикс|ремастер|акустика|инструментал)(?=[\s)\]]|$)[^()\[\]]*"""
)

private fun identityText(value: String): String = whiteSpace.replace(
    commonHyphens.replace(value.lowercase().replace('’', '\'').replace('\uFF1A', ':'),
        "-").replace('ё', 'е'),
    " ",
).trim()

private fun canonicalIsrc(value: String?): String? =
    value?.uppercase()?.filterNot { it.isWhitespace() || it == '-' }?.takeIf(isrcPattern::matches)

internal class SearchRecordingKey(
    title: String,
    artistNames: List<String>,
    val durationMs: Long,
    val explicit: Boolean?,
    isrc: String?,
) {
    val title = identityText(title)
    val versionTags = versionQualifier.findAll(this.title).map {
        it.value.trim().trimStart('(', '[', '-', ' ').trim()
    }.toSet()
    val artists = artistNames.map { identityText(it).replace(topicSuffix, "").trim() }
        .takeIf { names ->
            names.isNotEmpty() && names.all { artist ->
                artist.any(Char::isLetter) && !timeOnly.matches(artist) && !timeWithUnits.matches(artist)
            }
        }?.toSet().orEmpty()
    val isrc = canonicalIsrc(isrc)
}

/**
 * Conservative cross-catalog identity, for hiding duplicate search cards only.
 * A display-only correction or an identical first artist is not evidence that two recordings
 * are interchangeable. An unlabelled candidate must never swallow a labelled live/remix/edit.
 */
internal fun sameRecordingInSearch(a: SearchRecordingKey, b: SearchRecordingKey): Boolean {
    if (a.explicit != null && b.explicit != null && a.explicit != b.explicit) return false
    if (a.versionTags != b.versionTags) return false
    val knownLengths = a.durationMs > 0 && b.durationMs > 0
    // Subtract smaller from larger (two positive values), avoiding abs overflow.
    val difference = if (knownLengths)
        maxOf(a.durationMs, b.durationMs) - minOf(a.durationMs, b.durationMs)
    else null
    if (a.isrc != null && b.isrc != null) {
        return a.isrc == b.isrc && (difference == null || difference <= 3_000L)
    }
    return a.title.any(Char::isLetterOrDigit) && a.title == b.title &&
        a.artists.isNotEmpty() && a.artists == b.artists &&
        difference != null && difference <= 1_500L
}
