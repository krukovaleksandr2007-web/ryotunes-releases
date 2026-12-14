package org.spotube.spotube.modules.search

private val cyrillic = "абвгдеёжзийклмнопрстуфхцчшщъыьэюя"
private val latin = listOf("a","b","v","g","d","e","yo","zh","z","i","y","k","l","m","n","o","p","r","s","t","u","f","kh","ts","ch","sh","shch","","y","","e","yu","ya")

internal fun artistLatinQuery(query: String): String? {
    val lower = query.lowercase()
    if (lower.none { it in cyrillic }) return null
    return buildString {
        for (c in lower) {
            val position = cyrillic.indexOf(c)
            append(if (position >= 0) latin[position] else c.toString())
        }
    }.trim().takeIf { it.isNotEmpty() && it != lower.trim() }
}
