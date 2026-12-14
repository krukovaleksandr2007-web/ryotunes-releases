package org.spotube.spotube.modules.plugin

/**
 * Authored releases, packaged verbatim and integrity-checked prior to the normal sandbox loader.
 * No accounts, sessions, API keys, or downloads from mirrors are bundled.
 */
internal data class BundledCatalog(
    val archive: String, val name: String, val author: String, val version: String,
    val sha256: String, val cookieDomains: Set<String>,
)

internal val bundledRyotunesCatalogs = listOf(
    BundledCatalog(
        "youtube-music", "YouTube Music", "Piper Plumber", "0.2.1",
        "8f13d727a048be4fafb350026414a889e70cc7325ff5618fd8a5dbd25296faf3",
        setOf("music.youtube.com", "accounts.google.com"),
    ),
    BundledCatalog(
        "spotify", "Spotify", "Sonic Liberation", "1.1.0",
        "5d83f273d425b18288c9d0bad37f1c4b357182a8f8625a71f161942cb211082e",
        setOf("spotify.com"),
    ),
)

internal fun withDefaultCatalog(
    current: Map<PluginAbility, PluginEntry>, imported: List<PluginEntry>,
): Map<PluginAbility, PluginEntry> {
    if (PluginAbility.METADATA in current) return current
    val preferred = imported.firstOrNull {
        it.name == bundledRyotunesCatalogs.first().name &&
            it.author == bundledRyotunesCatalogs.first().author && PluginAbility.METADATA in it.abilities
    } ?: return current
    return current + (PluginAbility.METADATA to preferred)
}

/** The catalog and playback provider occupy different slots, never replacing one another. */
internal fun spotifyYoutubeSelection(
    current: Map<PluginAbility, PluginEntry>,
    installed: List<PluginEntry>,
): Map<PluginAbility, PluginEntry>? {
    val catalog = bundledRyotunesCatalogs.first { it.archive == "spotify" }
    val spotify = installed.firstOrNull {
        it.name == catalog.name && it.author == catalog.author && PluginAbility.METADATA in it.abilities
    } ?: return null
    return current + mapOf(
        PluginAbility.METADATA to spotify,
        PluginAbility.AUDIO to NEWPIPE_YOUTUBE_BUILT_IN_PLUGIN,
    )
}
