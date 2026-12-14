package org.spotube.spotube.modules.home

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.withFrameNanos
import androidx.compose.runtime.snapshotFlow
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.drawscope.Stroke
import coil3.SingletonImageLoader
import coil3.compose.LocalPlatformContext
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.koin.compose.koinInject
import org.spotube.spotube.core.audioplayer.AudioPlayerInterface
import org.spotube.spotube.core.audioplayer.PlayerState
import org.spotube.spotube.core.audioplayer.QueueEntry
import org.spotube.spotube.core.audioplayer.crossfade.NowPlayingDisplay
import org.spotube.spotube.core.jam.JamRoomService
import org.spotube.spotube.core.jam.JamRole
import org.spotube.spotube.core.ui.component.artworkPixels
import org.spotube.spotube.core.ui.component.expandedArtworkModel
import org.spotube.spotube.core.ui.component.readableArtwork
import org.spotube.spotube.core.ui.component.representativeArtworkColor
import org.spotube.spotube.core.ui.component.softArtworkTint
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.composeunstyled.Text
import kotlin.math.abs
import org.jetbrains.compose.resources.stringResource
import org.spotube.spotube.core.ui.theming.AppTheme
import spotube.composeapp.generated.resources.*

@Composable
internal fun WaveCard(
    status: HomeScreenViewModel.WaveStatus,
    palette: HomeWavePalette,
    onStart: () -> Unit,
    onSettings: () -> Unit,
    onOpenLibrary: () -> Unit,
) {
    val message = when (status) {
        HomeScreenViewModel.WaveStatus.READY -> Res.string.ryo_wave_intro
        HomeScreenViewModel.WaveStatus.SEARCHING -> Res.string.ryo_wave_loading
        HomeScreenViewModel.WaveStatus.NO_SOURCE -> Res.string.ryo_wave_no_source
        HomeScreenViewModel.WaveStatus.EMPTY -> Res.string.ryo_wave_empty
        HomeScreenViewModel.WaveStatus.FAILED -> Res.string.ryo_wave_error
    }
    val player = koinInject<AudioPlayerInterface>()
    val nowPlaying = koinInject<NowPlayingDisplay>()
    val entry by nowPlaying.entry.collectAsStateWithLifecycle()
    val state by player.playerStateFlow.collectAsStateWithLifecycle()
    val role by koinInject<JamRoomService>().role.collectAsStateWithLifecycle()
    val insideWave = remember(entry) { waveLabel(entry) != null }
    val wavePlaying = insideWave && state == PlayerState.PLAYING
    val wavePaused = insideWave && state in setOf(PlayerState.PAUSED, PlayerState.READY)
    val waveBuffering = insideWave && state == PlayerState.BUFFERING
    val searching = !wavePlaying && !wavePaused &&
        (waveBuffering || status == HomeScreenViewModel.WaveStatus.SEARCHING)
    val playLabel = stringResource(when {
        wavePlaying -> Res.string.player_pause_content_description
        wavePaused -> Res.string.player_play_content_description
        else -> Res.string.ryo_wave_start
    })
    val openLibrary = rememberUpdatedState(onOpenLibrary)
    val scope = rememberCoroutineScope()
    val phase = remember { mutableFloatStateOf(0f) }
    val envelope = remember { mutableFloatStateOf(0f) }
    val motion = remember { WaveMotion() }
    val playbackActive = rememberUpdatedState(wavePlaying)
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(lifecycle, player, motion) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            var meterEnabled = false
            try {
                while (true) {
                    snapshotFlow { playbackActive.value }.first { it }
                    var previous = 0L
                    do {
                        withFrameNanos { time ->
                            val active = playbackActive.value
                            if (meterEnabled != active) {
                                meterEnabled = active
                                player.setWaveMeterEnabled(active)
                            }
                            val millis = if (previous == 0L) 16f else (time - previous) / 1e6f
                            previous = time
                            motion.step(millis, active, if (active) player.waveBassLevel() else 0f)
                            phase.floatValue = motion.phase
                            envelope.floatValue = motion.energy
                        }
                    } while (playbackActive.value || !motion.settled)
                }
            } finally {
                player.setWaveMeterEnabled(false)
            }
        }
    }

    Column(
        Modifier.fillMaxWidth()
            .drawWithCache {
                val highlight = palette.line.value
                val shade = palette.mist.value
                val ribbon = Brush.radialGradient(
                    0f to highlight.copy(alpha = .38f), .55f to shade.copy(alpha = .29f),
                    1f to Color.Transparent, center = Offset(size.width * .5f, size.height * .39f),
                    radius = size.width * .56f,
                )
                val line = Brush.horizontalGradient(
                    0f to Color.Transparent, .17f to highlight, .81f to highlight, 1f to Color.Transparent,
                    endX = size.width,
                )
                val contour = Path()
                val band = Path()
                val dx = size.width / 60
                onDrawBehind {
                    val progress = phase.floatValue
                    val bass = envelope.floatValue
                    val height = size.height * (.067f + .108f * bass)
                    fun lineAt(t: Float) = size.height * .398f + height * waveShape(t, progress)
                    contour.reset()
                    band.reset()
                    contour.moveTo(0f, lineAt(0f))
                    band.moveTo(0f, lineAt(0f))
                    for (i in 1..60) {
                        val y = lineAt(i / 60f)
                        contour.lineTo(i * dx, y)
                        band.lineTo(i * dx, y)
                    }
                    for (i in 60 downTo 0) {
                        val t = i / 60f
                        band.lineTo(i * dx, lineAt(t) + size.height * waveRibbonThickness(t, progress))
                    }
                    band.close()
                    drawPath(band, ribbon)
                    drawPath(contour, line, alpha = .36f + .25f * bass,
                        style = Stroke(width = 1.15.dp.toPx(), cap = StrokeCap.Round))
                }
            }
            .heightIn(min = 345.dp).padding(start = 16.dp, end = 16.dp, top = 96.dp, bottom = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        val foreground = AppTheme.colors.onSurface
        Box(
            Modifier.size(66.dp).clip(CircleShape).background(Color.White.copy(alpha = if (searching) .78f else .96f))
                .clickable(enabled = !searching && role != JamRole.Guest, role = Role.Button, onClick = {
                    when {
                        wavePlaying -> scope.launch { player.pause() }
                        wavePaused -> scope.launch { player.play() }
                        else -> onStart()
                    }
                })
                .semantics { contentDescription = playLabel },
            contentAlignment = Alignment.Center,
        ) {
            Canvas(Modifier.size(25.dp)) {
                val ink = Color(0xFF18181A)
                if (searching) {
                    for (i in 1..3) drawCircle(ink.copy(alpha = .46f), radius = size.width * .075f,
                        center = Offset(size.width * i / 4f, size.height / 2f))
                } else if (wavePlaying) {
                    for (x in listOf(.34f, .66f)) drawLine(
                        ink, Offset(size.width * x, size.height * .23f),
                        Offset(size.width * x, size.height * .77f), strokeWidth = size.width * .16f,
                        cap = StrokeCap.Round,
                    )
                } else {
                    drawPath(Path().apply {
                        moveTo(size.width * .29f, size.height * .14f)
                        lineTo(size.width * .87f, size.height * .5f)
                        lineTo(size.width * .29f, size.height * .86f)
                        close()
                    }, ink)
                }
            }
        }
        Spacer(Modifier.height(12.dp))
        Text(stringResource(Res.string.ryo_wave_title), color = foreground,
            style = AppTheme.typography.headlineSmall.copy(textAlign = TextAlign.Center))
        // The buffering label must not resize the hero, or the wave moves vertically at each cut.
        Box(Modifier.heightIn(min = 20.dp), contentAlignment = Alignment.Center) {
            if (searching || (!insideWave && status != HomeScreenViewModel.WaveStatus.READY)) {
                Text(stringResource(if (searching) Res.string.ryo_wave_loading else message),
                    color = foreground.copy(alpha = .90f),
                    style = AppTheme.typography.bodyMedium.copy(textAlign = TextAlign.Center))
            }
        }
        Row(
            Modifier.heightIn(min = 44.dp).clip(RoundedCornerShape(11.dp))
                .clickable(role = Role.Button, onClick = onSettings).padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                Modifier.clip(RoundedCornerShape(9.dp)).background(foreground.copy(alpha = .14f))
                    .padding(horizontal = 12.dp, vertical = 7.dp),
                horizontalArrangement = Arrangement.spacedBy(7.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Canvas(Modifier.size(15.dp)) {
                    for (i in 0..1) {
                        val y = size.height * (.31f + i * .38f)
                        drawLine(foreground, Offset(size.width * .1f, y), Offset(size.width * .9f, y),
                            1.3.dp.toPx(), StrokeCap.Round)
                        val x = size.width * (if (i == 0) .39f else .64f)
                        drawLine(foreground, Offset(x, y - 2.dp.toPx()), Offset(x, y + 2.dp.toPx()),
                            1.6.dp.toPx(), StrokeCap.Round)
                    }
                }
                Text(stringResource(Res.string.ryo_wave_settings), color = foreground, style = AppTheme.typography.labelLarge)
            }
        }
        Spacer(Modifier.height(19.dp))
        Box(
            Modifier.fillMaxWidth().heightIn(min = 44.dp)
                .clip(RoundedCornerShape(8.dp))
                .pointerInput(Unit) {
                    var distance = 0f
                    detectHorizontalDragGestures(
                        onDragStart = { distance = 0f },
                        onDragEnd = { if (abs(distance) >= 55.dp.toPx()) openLibrary.value() },
                    ) { change, amount ->
                        change.consume()
                        distance += amount
                    }
                }
                .clickable(role = Role.Button, onClick = onOpenLibrary),
            contentAlignment = Alignment.Center
        ) {
            Text(stringResource(Res.string.ryo_wave_library), color = foreground.copy(alpha = .74f),
                style = AppTheme.typography.labelMedium.copy(textAlign = TextAlign.Center))
        }
    }
}

internal class HomeWavePalette(
    val glow: State<Color>,
    val mist: State<Color>,
    val line: State<Color>,
)

@Composable
internal fun rememberHomeWavePalette(): HomeWavePalette {
    val nowPlaying = koinInject<NowPlayingDisplay>()
    val entry by nowPlaying.entry.collectAsStateWithLifecycle()
    val cover = expandedArtworkModel((entry as? QueueEntry.LocalTrack)?.url, entry?.artworkModel)
    val seed = waveArtworkSeed(cover)
    val background = AppTheme.colors.background
    val isLight = background.luminance() > .36f
    fun tint(amount: Float, opacity: Float): Color =
        seed?.let { softArtworkTint(it, background, amount).copy(alpha = opacity) }
            ?: background.copy(alpha = 0f)
    val glow = animateColorAsState(tint(if (isLight) .36f else .62f, if (isLight) .54f else .83f),
        tween(670), label = "home-cover-light")
    val mist = animateColorAsState(tint(if (isLight) .23f else .42f, if (isLight) .35f else .63f),
        tween(670), label = "home-cover-mist")
    val line = animateColorAsState(seed?.let {
        softArtworkTint(it, lerp(AppTheme.colors.onSurface, background, .4f), .59f)
    } ?: lerp(AppTheme.colors.onSurface, background, .51f), tween(670), label = "wave-cover-line")
    return remember(glow, mist, line) { HomeWavePalette(glow, mist, line) }
}

/** One backdrop for the entire Home viewport, including the status bar and the album rows. */
internal fun Modifier.homeWaveBackdrop(palette: HomeWavePalette) = drawWithCache {
    val glow = palette.glow.value
    val haze = palette.mist.value
    val flat = glow.copy(alpha = 0f)
    val longFade = Brush.verticalGradient(
        0f to glow.copy(alpha = glow.alpha * .81f),
        .19f to glow,
        .40f to glow.copy(alpha = glow.alpha * .75f),
        .60f to haze.copy(alpha = haze.alpha * .57f),
        .77f to haze.copy(alpha = haze.alpha * .19f),
        .92f to flat,
        endY = size.height,
    )
    val atmosphere = Brush.radialGradient(
        0f to haze.copy(alpha = haze.alpha * .55f), .58f to haze.copy(alpha = haze.alpha * .16f),
        1f to haze.copy(alpha = 0f),
        center = Offset(size.width * .78f, size.height * .24f),
        radius = size.height * .63f,
    )
    onDrawBehind {
        if (glow.alpha > 0f || haze.alpha > 0f) {
            drawRect(longFade)
            drawRect(atmosphere)
        }
    }
}

/** Same sampler as the expanded player. Decode a small cover off the UI path, not a second full-size image. */
@Composable
private fun waveArtworkSeed(model: Any?): Color? {
    val context = LocalPlatformContext.current
    val selected by produceState<Color?>(null, model, context) {
        if (model == null) {
            delay(530) // Don't flash neutral if the queue briefly has no visible track between songs.
            value = null
            return@produceState
        }
        // Keep the preceding shade during a load; animate straight to the next cover.
        val request = ImageRequest.Builder(context).data(model).size(96).readableArtwork().build()
        val cover = SingletonImageLoader.get(context).execute(request) as? SuccessResult
        value = withContext(Dispatchers.Default) {
            cover?.image?.artworkPixels()?.let(::representativeArtworkColor)?.let { Color(it) }
        }
    }
    return selected
}
