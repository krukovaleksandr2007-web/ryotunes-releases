package org.spotube.spotube.core.ui.component

import org.spotube.plugin_interfaces.plugin_apis.metadata.common.Thumbnail
import org.spotube.plugin_interfaces.plugin_apis.metadata.track.MetadataTrack

/** Measured short edge, since a wide thumbnail isn't necessarily sharper after square cropping. */
internal fun artworkUrl(candidates: List<Thumbnail>, targetPx: Int? = null): String? {
    val valid = candidates.filter { it.url.isNotBlank() }
    val known = valid.filter { it.width > 0 && it.height > 0 }
    fun Thumbnail.shortEdge() = minOf(width, height)
    val enough = targetPx?.let { size ->
        known.filter { it.shortEdge() >= size }.minByOrNull { it.shortEdge() }
    }
    return (enough ?: known.maxByOrNull { it.shortEdge() } ?: valid.firstOrNull())?.url
}

internal fun MetadataTrack.trackArtworkUrl(targetPx: Int? = null): String? =
    artworkUrl(thumbnails.orEmpty() + album?.thumbnails.orEmpty(), targetPx)

private val musicImageSize = Regex(
    """^(https://(?:lh[3-6]\.googleusercontent\.com|yt3\.googleusercontent\.com|yt3\.ggpht\.com)/[A-Za-z0-9_/-]+)=w(\d{1,4})-h(\d{1,4})(-[A-Za-z0-9-]+)?$""",
)
private val youtubeVideoThumbnail = Regex(
    """^(https://(?:i[1-4]?\.ytimg\.com|img\.youtube\.com)/vi(?:_webp)?/[A-Za-z0-9_-]{11}/)(?:default|mqdefault|hqdefault|sddefault)\.(jpg|webp)$""",
)

/** Request an alternate size from known artwork hosts; leave signed and unknown URLs alone. */
internal fun expandedArtworkUrl(url: String, targetPx: Int): String {
    val size = targetPx.coerceIn(480, 1024)
    musicImageSize.matchEntire(url)?.let { image ->
        val (base, width, height, flags) = image.destructured
        if (minOf(width.toInt(), height.toInt()) >= size) return url
        return base + "=w" + size + "-h" + size + flags
    }
    youtubeVideoThumbnail.matchEntire(url)?.let { image ->
        val (base, format) = image.destructured
        return base + "maxresdefault." + format
    }
    return url
}
