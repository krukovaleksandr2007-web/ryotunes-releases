package org.spotube.spotube.modules.saved_tracks

import okio.ByteString.Companion.encodeUtf8
import org.spotube.spotube.core.audioplayer.QueueEntry

internal const val LOCAL_FAVORITE_PREFIX = "device-file:"

internal fun QueueEntry.favoriteKey(): String? = when (this) {
    is QueueEntry.StreamingTrack -> track.id.takeIf(String::isNotBlank)
    is QueueEntry.LocalTrack -> url.takeIf(String::isNotBlank)?.let {
        LOCAL_FAVORITE_PREFIX + it.encodeUtf8().sha256().hex()
    }
}

/** User choices override the read-only catalogue; the hidden set keeps an unlike stable on reload. */
internal data class FavoriteOverrides(val liked: Set<String> = emptySet(), val hidden: Set<String> = emptySet()) {
    fun isFavorite(id: String, provider: Set<String>): Boolean =
        id !in hidden && (id in liked || id in provider)

    fun applyTo(provider: Set<String>): Set<String> = (provider + liked) - hidden

    // Downloading never reverses an explicit manual unlike.
    fun withDownloadedFavorite(id: String): FavoriteOverrides =
        if (id.isBlank() || id in hidden || id in liked) this else withFavorite(id, true)

    fun withFavorite(id: String, value: Boolean): FavoriteOverrides = when {
        value -> copy(liked = liked + id, hidden = hidden - id)
        id.startsWith("wave-") ->
            copy(liked = liked - id, hidden = hidden - id)
        else -> copy(liked = liked - id, hidden = hidden + id)
    }
}
