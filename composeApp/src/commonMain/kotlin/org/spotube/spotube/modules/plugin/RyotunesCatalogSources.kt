package org.spotube.spotube.modules.plugin

import androidx.compose.runtime.Composable
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource
import spotube.composeapp.generated.resources.*

internal data class RyotunesCatalogSource(
    val label: String, val purpose: StringResource, val repo: GitHubRepo)

// Links only. Release selection and capability review stay in the standard installer.
internal val ryotunesCatalogSources = listOf(
    catalogSource("YouTube Music", Res.string.ryo_plugin_youtube_music_purpose, 1311058341L, "piper-plumber", "spotube-plugin-youtube-music", 308775074L),
    catalogSource("Spotify", Res.string.ryo_plugin_spotify_purpose, 1035804560L, "sonic-liberation", "spotube-plugin-spotify", 225730370L),
)

private fun catalogSource(label: String, purpose: StringResource, id: Long, owner: String, slug: String, avatar: Long): RyotunesCatalogSource {
    val fullName = "$owner/$slug"
    return RyotunesCatalogSource(label, purpose, GitHubRepo(
        id = id,
        fullName = fullName,
        htmlUrl = "https://github.com/$fullName",
        owner = GitHubOwner(owner, "https://avatars.githubusercontent.com/u/$avatar?v=4"),
    ))
}

@Composable
internal fun GitHubRepo.displayPurpose(): String? =
    ryotunesCatalogSources.firstOrNull { it.repo.fullName.equals(fullName, ignoreCase = true) }
        ?.let { stringResource(it.purpose) } ?: description

@Composable
internal fun PluginEntry.displayPurpose(): String = when {
    id == NEWPIPE_YOUTUBE_BUILT_IN_PLUGIN.id -> stringResource(Res.string.ryo_plugin_newpipe_purpose)
    id == LRCLIB_BUILT_IN_PLUGIN.id -> stringResource(Res.string.ryo_plugin_lrclib_purpose)
    name == "YouTube Music" && author == "Piper Plumber" -> stringResource(Res.string.ryo_plugin_youtube_music_purpose)
    name == "Spotify" && author == "Sonic Liberation" -> stringResource(Res.string.ryo_plugin_spotify_purpose)
    else -> description
}
