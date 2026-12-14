package org.spotube.spotube.core.ui.component

import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import coil3.BitmapImage
import coil3.Image
import coil3.PlatformContext
import coil3.request.ImageRequest
import coil3.request.allowHardware

internal actual fun ImageRequest.Builder.readableArtwork(): ImageRequest.Builder = allowHardware(false)

internal actual fun Image.artworkPixels(): IntArray? {
    val bitmap = (this as? BitmapImage)?.bitmap ?: return null
    if (bitmap.isRecycled || bitmap.config == Bitmap.Config.HARDWARE) return null
    val grid = 24
    return try {
        IntArray(grid * grid) { i ->
            bitmap.getPixel((2 * (i % grid) + 1) * bitmap.width / (2 * grid),
                (2 * (i / grid) + 1) * bitmap.height / (2 * grid))
        }
    } catch (_: IllegalStateException) {
        null
    }
}

internal actual fun readPlayerCover(context: PlatformContext, location: String): ByteArray? {
    val uri = Uri.parse(location)
    if (uri.scheme != null && uri.scheme != "content" && uri.scheme != "file") return null
    return try {
        val metadata = MediaMetadataRetriever()
        try {
            if (uri.scheme == null) metadata.setDataSource(location)
            else metadata.setDataSource(context, uri)
            metadata.embeddedPicture?.takeIf { it.isNotEmpty() && it.size <= 8 * 1024 * 1024 }
        } finally {
            metadata.release()
        }
    } catch (_: Exception) {
        null
    }
}
