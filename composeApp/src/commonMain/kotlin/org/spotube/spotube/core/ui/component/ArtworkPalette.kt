package org.spotube.spotube.core.ui.component

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import org.spotube.spotube.core.ui.theming.AppTheme
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import coil3.Image
import coil3.compose.AsyncImage
import androidx.compose.runtime.setValue
import androidx.compose.ui.layout.ContentScale
import org.spotube.spotube.PlatformType
import org.spotube.spotube.getPlatform
import coil3.PlatformContext
import kotlinx.coroutines.IO
import coil3.compose.LocalPlatformContext
import coil3.request.ImageRequest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal expect fun ImageRequest.Builder.readableArtwork(): ImageRequest.Builder
internal expect fun Image.artworkPixels(): IntArray?
internal expect fun readPlayerCover(context: PlatformContext, location: String): ByteArray?

@Composable
internal fun expandedArtworkModel(localPath: String?, fallback: Any?): Any? {
    if (localPath.isNullOrBlank()) return fallback
    val context = LocalPlatformContext.current
    val original by key(localPath, context) {
        produceState<ByteArray?>(initialValue = null, localPath, context) {
            value = withContext(Dispatchers.IO) { readPlayerCover(context, localPath) }
        }
    }
    return original ?: fallback
}


internal data class ArtworkPalette(
    val top: Color,
    val middle: Color,
    val lyrics: Color,
)

@Composable
internal fun rememberArtworkPalette(
    model: Any?,
    fallback: Color,
    albumBase: Color? = null,
): Pair<ArtworkPalette, (Image) -> Unit> {
    val loadedImage = remember(model) { mutableStateOf<Image?>(null) }
    val image = loadedImage.value
    val sampled by key(image) {
        produceState<Int?>(initialValue = null, image) {
            value = withContext(Dispatchers.Default) { image?.artworkPixels()?.let(::representativeArtworkColor) }
        }
    }
    val seed = sampled?.let { Color(it) } ?: fallback
    val neutral = Color(0xFF17171A)
    // Keep the entire background dark enough for readable player labels, even on a white cover.
    // Album labels instead follow the app's own (light or dark) theme.
    val top by animateColorAsState(softArtworkTint(seed, albumBase ?: neutral,
        if (albumBase == null) .29f else .24f), tween(280), label = "artwork top")
    val middle by animateColorAsState(softArtworkTint(seed, albumBase ?: Color(0xFF101013),
        .12f), tween(280), label = "artwork middle")
    val lyrics by animateColorAsState(softArtworkTint(seed, Color(0xFF252529),
        .19f), tween(280), label = "lyrics tint")
    return ArtworkPalette(top, middle, lyrics) to remember(loadedImage) { { next -> loadedImage.value = next } }
}

@Composable
internal fun rememberPaletteArtworkRequest(model: Any?): ImageRequest {
    val context = LocalPlatformContext.current
    return remember(context, model) {
        ImageRequest.Builder(context).data(model).readableArtwork().build()
    }
}

/** Same light/dark-aware tint as the album screen, taken from the image already drawn. */
@Composable
internal fun rememberCollectionArtworkBackground(model: Any?): Pair<Modifier, (Image) -> Unit> {
    val surface = AppTheme.colors.background
    val (palette, receive) = rememberArtworkPalette(model, AppTheme.colors.primary, surface)
    return Modifier.background(Brush.verticalGradient(0f to palette.top, .38f to palette.middle, .66f to surface)) to receive
}

/** Larger encoded covers are fetched only on full-size Android surfaces; thumbnails stay small. */
@Composable
internal fun LargePaletteArtwork(
    model: Any?,
    description: String?,
    modifier: Modifier,
    targetPx: Int,
    onImage: (Image) -> Unit,
) {
    val larger = remember(model, targetPx) {
        if (model is String && getPlatform().type == PlatformType.Android) expandedArtworkUrl(model, targetPx)
        else model
    }
    var useOriginal by remember(model, targetPx) { mutableStateOf(false) }
    val request = rememberPaletteArtworkRequest(if (useOriginal) model else larger)
    AsyncImage(
        model = request,
        contentDescription = description,
        modifier = modifier,
        contentScale = ContentScale.Crop,
        onSuccess = { onImage(it.result.image) },
        onError = { if (larger != model) useOriginal = true },
    )
}
