package org.spotube.spotube.core.ui.component

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.isSpecified
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

private val Purple = Color(0xFFAA72FF)
private val ParticleColors = arrayOf(Purple, Color(0xFFD3B1FF), Color(0xFF8654ED))
private val Center = Offset(12f, 12f)
private val Outline = Stroke(1.7f, cap = StrokeCap.Round, join = StrokeJoin.Round)
private val Ring = Stroke(.65f)
private val SplitSides = floatArrayOf(-1f, 1f)

private val Heart = Path().apply {
    moveTo(12f, 6f)
    cubicTo(8.15f, 1.15f, 2.45f, 4.25f, 2.45f, 8.6f)
    cubicTo(2.45f, 13.95f, 8.35f, 17.65f, 12f, 21f)
    cubicTo(15.65f, 17.65f, 21.55f, 13.95f, 21.55f, 8.6f)
    cubicTo(21.55f, 4.25f, 15.85f, 1.15f, 12f, 6f)
    close()
}
private fun Path.crack() {
    lineTo(10.65f, 9.5f)
    lineTo(13.45f, 12.35f)
    lineTo(11.25f, 15.6f)
    lineTo(12.85f, 17.8f)
    lineTo(12f, 21f)
}
private val Crack = Path().apply { moveTo(12f, 6f); crack() }
private fun halfMask(left: Boolean) = Path().apply {
    val edge = if (left) -4f else 28f
    moveTo(edge, -4f)
    lineTo(12f, -4f)
    lineTo(12f, 6f)
    crack()
    lineTo(12f, 28f)
    lineTo(edge, 28f)
    close()
}
private val LeftMask = halfMask(true)
private val RightMask = halfMask(false)

private data class Spark(val start: Offset, val delta: Offset, val radius: Float, val delay: Float, val color: Color)

private fun sparks(count: Int, removal: Boolean) = Array(count) { i ->
    val angle = (i * 2.39996323 + if (removal) .3 else PI / 7).toFloat()
    val jitter = ((i * 19 + 7) % 31) / 30f
    val unit = Offset(cos(angle), sin(angle))
    val origin = if (removal) Center + Offset(unit.x * (2f + jitter * 4.5f), unit.y * (1f + jitter * 4f)) else Center
    Spark(
        origin,
        unit * (if (removal) (6f + jitter * 11f) else (14f + jitter * 10f)),
        if (removal) .29f + jitter * .48f else .49f + jitter * .62f,
        if (removal) (i % 9) * .023f else (i % 4) * .022f,
        ParticleColors[i % ParticleColors.size],
    )
}
private val AddSparks = sparks(12, false)
private val RemoveSparks = sparks(36, true)

private fun DrawScope.drawSparks(items: Array<Spark>, t: Float, removing: Boolean) {
    for (spark in items) {
        if (t <= spark.delay || t >= 1f) continue
        val p = heartSegment(t, spark.delay, 1f)
        val travel = easeOut(p)
        val alpha = smooth(heartSegment(p, 0f, .13f)) * (1f - p) * .93f
        val radius = spark.radius * (1f - .74f * p)
        val at = spark.start + spark.delta * travel - Offset(0f, if (removing) 4f * travel else 1.4f * travel)
        // Two small circles suggest glow without a blur, offscreen layer, or per-particle composables.
        drawCircle(spark.color, radius * 2.25f, at, alpha * .16f)
        drawCircle(spark.color, radius, at, alpha)
    }
}

private fun DrawScope.paintHeart(liked: Boolean) {
    if (liked) drawPath(Heart, Purple) else drawPath(Heart, Color.White, style = Outline)
}

private fun DrawScope.paintMotion(adding: Boolean, t: Float) {
    if (t >= 1f) return paintHeart(adding)
    if (adding) {
        val wave = heartSegment(t, .09f, .96f)
        val waveAlpha = smooth(heartSegment(wave, 0f, .13f)) * (1f - wave) * .53f
        if (waveAlpha > 0f) drawCircle(Purple, 7f + 15.2f * easeOut(wave), Center, waveAlpha, style = Ring)
        drawSparks(AddSparks, t, false)
        val fill = smooth(heartSegment(t, 0f, .38f))
        val zoom = favoriteAddScale(t)
        scale(zoom, zoom, Center) {
            if (fill < 1f) drawPath(Heart, Color.White, alpha = 1f - fill, style = Outline)
            drawPath(Heart, Purple, alpha = fill)
        }
    } else {
        val separation = favoriteSplit(t)
        val open = separation.coerceAtLeast(0f)
        val fill = favoriteFill(t)
        // Near reunion draw the whole outline again so the crack disappears, not a double seam.
        if (open < .016f) {
            drawPath(Heart, Color.White, alpha = 1f - fill, style = Outline)
            if (fill > 0f) drawPath(Heart, Purple, alpha = fill)
        } else {
            for (sign in SplitSides) {
                translate(sign * 5.5f * open, 0f) {
                    rotate(sign * 3f * open, pivot = Center) {
                        clipPath(if (sign < 0f) LeftMask else RightMask) {
                            if (fill > 0f) drawPath(Heart, Purple, alpha = fill)
                            drawPath(Heart, Color.White, alpha = 1f - fill, style = Outline)
                        }
                        drawPath(Crack, Color.White, alpha = (1f - fill) * (open * 4f).coerceAtMost(1f), style = Outline)
                    }
                }
            }
        }
        drawSparks(RemoveSparks, t, true)
    }
}

internal class FavoriteHeartAnchor {
    var coordinates: LayoutCoordinates? = null
}

private fun LayoutCoordinates.absoluteOrigin(): Offset {
    val screen = localToScreen(Offset.Zero)
    return if (screen.isSpecified) screen else positionInWindow()
}

internal class FavoriteHeartMotion(private val scope: CoroutineScope) {
    class Effect(val owner: FavoriteHeartAnchor, val center: Offset, val unit: Float, val adding: Boolean) {
        val progress = mutableFloatStateOf(0f)
    }
    val effect = mutableStateOf<Effect?>(null)
    private var running: Job? = null

    fun play(owner: FavoriteHeartAnchor, adding: Boolean) {
        running?.cancel()
        effect.value = null
        val coordinates = owner.coordinates?.takeIf { it.isAttached } ?: return
        val durationScale = scope.coroutineContext[MotionDurationScale]?.scaleFactor ?: 1f
        if (durationScale <= 0f) return
        val iconSize = coordinates.size
        val unit = min(iconSize.width, iconSize.height) / 24f
        if (unit <= 0f) return
        val moment = Effect(owner, coordinates.absoluteOrigin() +
            Offset(iconSize.width / 2f, iconSize.height / 2f), unit, adding)
        effect.value = moment
        running = scope.launch {
            try {
                val start = withFrameNanos { it }
                val durationNanos = FavoriteMotionMillis * 1_000_000.0 * durationScale
                while (moment.progress.floatValue < 1f) {
                    moment.progress.floatValue = withFrameNanos {
                        ((it - start) / durationNanos).toFloat().coerceIn(0f, 1f)
                    }
                }
            } finally {
                if (effect.value === moment) effect.value = null
            }
        }
    }
}

internal val LocalFavoriteHeartMotion = staticCompositionLocalOf<FavoriteHeartMotion?> { null }

@Composable
internal fun FavoriteHeartMotionHost(content: @Composable () -> Unit) {
    val scope = rememberCoroutineScope()
    val motion = remember(scope) { FavoriteHeartMotion(scope) }
    val root = remember { FavoriteHeartAnchor() }
    CompositionLocalProvider(LocalFavoriteHeartMotion provides motion) {
        Box(Modifier.fillMaxSize()) {
            content()
            Canvas(Modifier.matchParentSize().onGloballyPositioned { root.coordinates = it }) {
                val effect = motion.effect.value ?: return@Canvas
                val coordinates = root.coordinates?.takeIf { it.isAttached } ?: return@Canvas
                val center = effect.center - coordinates.absoluteOrigin()
                translate(center.x - 12f, center.y - 12f) {
                    scale(effect.unit, effect.unit, Center) {
                        paintMotion(effect.adding, effect.progress.floatValue)
                    }
                }
            }
        }
    }
}

/** Drawing only: neither observed favorite state nor newly composed rows start an animation. */
@Composable
internal fun FavoriteHeartIcon(
    liked: Boolean,
    modifier: Modifier = Modifier.size(24.dp),
    contentDescription: String? = null,
    anchor: FavoriteHeartAnchor? = null,
) {
    val motion = LocalFavoriteHeartMotion.current
    val semantics = if (contentDescription != null) Modifier.semantics {
        this.contentDescription = contentDescription
    } else Modifier
    Canvas(modifier.then(semantics).then(
        if (anchor == null) Modifier else Modifier.onGloballyPositioned { anchor.coordinates = it }
    )) {
        if (anchor != null && motion?.effect?.value?.owner === anchor) return@Canvas
        val unit = size.minDimension / 24f
        translate((size.width - 24f) / 2f, (size.height - 24f) / 2f) {
            scale(unit, unit, Center) { paintHeart(liked) }
        }
    }
}

/** Track menus still dismiss and commit the same action immediately. The effect survives their row. */
@Composable
internal fun favoriteTrackMenuItem(
    identity: String,
    liked: Boolean,
    label: String,
    iconSize: Dp = 22.dp,
    onClick: () -> Unit,
): AdaptiveMenuItem {
    val anchor = remember(identity) { FavoriteHeartAnchor() }
    val motion = LocalFavoriteHeartMotion.current
    return AdaptiveMenuItem(
        label = label,
        leadingContent = { FavoriteHeartIcon(liked, modifier = Modifier.size(iconSize), anchor = anchor) },
        onClick = {
            motion?.play(anchor, adding = !liked)
            onClick()
        },
    )
}
