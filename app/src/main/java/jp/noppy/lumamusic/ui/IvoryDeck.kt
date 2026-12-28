package jp.noppy.lumamusic.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.input.key.*
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.changedToUp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.lerp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import jp.noppy.lumamusic.R
import jp.noppy.lumamusic.playback.PlaybackUi
import kotlin.math.*

internal fun Modifier.ivoryRing() = drawBehind {
    val r = size.minDimension * .46f
    drawCircle(ivoryColors.onSurface, r, style = Stroke(1.dp.toPx()))
    drawArc(ivoryColors.onSurface.copy(.5f), 135f, 123f, false,
        center - Offset(r * 1.04f, r * .96f), Size(r * 2, r * 2), style = Stroke(.7.dp.toPx()))
}

internal fun Modifier.ivoryGrooves() = drawWithCache {
    val black = Color(0xFF151515)
    val shine = Color(0xFF494949)
    val vinyl = Brush.sweepGradient(listOf(black, shine, black, black, shine, black, black))
    val r = size.minDimension / 2
    val groove = Stroke((r * .0035f).coerceAtLeast(.6f))
    onDrawBehind {
        drawCircle(vinyl)
        repeat(17) { drawCircle(Color.Black.copy(.37f), r * (.99f - it * .011f), style = groove) }
    }
}

internal const val IvoryDiscRatio = .82f
internal const val IvoryMiniLabelRatio = .68f
internal const val IvoryFullLabelRatio = .85f
private val MiniRingGap = 3.dp

@Composable
internal fun IvoryMiniDisc(uri: String?, title: String, modifier: Modifier, progress: State<Float?>, cover: Painter?) {
    Box(modifier.drawBehind {
        progress.value?.let {
            val stroke = Stroke(1.5.dp.toPx(), cap = StrokeCap.Round)
            drawCircle(ivoryColors.outlineVariant, style = stroke)
            drawArc(ivoryColors.onSurface, -90f, it.coerceIn(0f, 1f) * 360, false, style = stroke)
        }
    }.padding(MiniRingGap).ivoryGrooves(), contentAlignment = Alignment.Center) {
        val label = Modifier.fillMaxSize(IvoryMiniLabelRatio).clip(CircleShape)
        if (cover != null) Image(cover, stringResource(R.string.track_artwork_description, title), label, contentScale = ContentScale.Crop)
        else Artwork(uri, title, label, 0)
    }
}

// The dock and the deck have different parents. Measure both before transforming the
// deck so a drag, including a reversal, always has one unambiguous position and scale.
@Composable
private fun Modifier.fromMiniDisc(sheet: PlayerSheetState?): Modifier {
    if (sheet == null) return this
    var destination by remember { mutableStateOf<Offset?>(null) }
    return onGloballyPositioned {
        destination = it.positionInRoot() + Offset(it.size.width / 2f, it.size.height / 2f)
    }.graphicsLayer {
        val mini = sheet.miniArtworkBounds ?: return@graphicsLayer
        val end = destination ?: return@graphicsLayer
        if (mini.isEmpty || size.minDimension <= 0f) return@graphicsLayer
        val start = (mini.minDimension - 2 * MiniRingGap.roundToPx()).coerceAtLeast(1f)
        val progress = sheet.progress
        val offset = (mini.center - end) * (1f - progress)
        translationX = offset.x
        translationY = offset.y
        scaleX = lerp(start / (size.minDimension * IvoryDiscRatio), 1f, progress)
        scaleY = scaleX
    }
}

internal fun Modifier.ivoryDeckDetails(sheet: PlayerSheetState?): Modifier =
    if (sheet == null) this else graphicsLayer { alpha = playerReveal(sheet.progress, .62f, .96f) }

private const val ArcStart = 172f
private const val ArcLength = 164f

// Coordinates relative to the record spindle, with Y increasing downwards.
internal fun ivorySeekFraction(x: Float, y: Float): Float =
    (.5f + Math.toDegrees(atan2(x, y).toDouble()).toFloat() / ArcLength).coerceIn(0f, 1f)

@Composable
internal fun IvoryDeck(
    vm: LumaViewModel, playback: PlaybackUi, scene: PlayerArtworkScene?,
    title: String, visible: Boolean, standby: Boolean,
    sheet: PlayerSheetState? = null,
) {
    var square by rememberSaveable { mutableStateOf(false) }
    val live by vm.playback.state.collectAsStateWithLifecycle()
    val duration = live.duration
    val enabled = visible && live.canSeek && duration > 0 && live.mediaId == playback.mediaId && live.index == playback.index
    var preview by remember(live.mediaId, live.index, live.mediaItemTransition) { mutableStateOf<Float?>(null) }
    val fraction = preview ?: if (duration > 0) (live.position.toFloat() / duration).coerceIn(0f, 1f) else 0f
    fun seek(value: Float) = enabled && vm.playback.seek(
        (value.coerceIn(0f, 1f).toDouble() * duration).roundToLong(), live.mediaId, live.index,
    )
    val label = stringResource(R.string.common_track_position)
    val current = if (duration > 0) timeText((duration * fraction).toLong()) else "—"
    val total = if (duration > 0) timeText(duration) else "—"
    BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        val side = minOf(maxWidth, maxHeight, 500.dp)
        val touch = Modifier.pointerInput(enabled, live.mediaId, live.index, live.mediaItemTransition, duration) {
            if (!enabled) return@pointerInput
            val center = Offset(size.width / 2f, size.height / 2f)
            val radius = size.width * .46f
            val hit = minOf(23.dp.toPx(), radius * .14f)
            awaitEachGesture {
                val down = awaitFirstDown(pass = PointerEventPass.Initial)
                val start = down.position - center
                if (start.y < 0 || abs(start.getDistance() - radius) > hit) return@awaitEachGesture
                down.consume()
                preview = ivorySeekFraction(start.x, start.y)
                try {
                    while (true) {
                        val event = awaitPointerEvent(PointerEventPass.Initial)
                        val change = event.changes.singleOrNull { it.id == down.id } ?: break
                        if (change.isConsumed || event.changes.size > 1) break
                        val delta = change.position - center
                        val end = change.changedToUp()
                        change.consume()
                        val value = ivorySeekFraction(delta.x, delta.y.coerceAtLeast(0f))
                        preview = value
                        if (end) { seek(value); break }
                        if (!change.pressed) break
                    }
                } finally { preview = null }
            }
        }
        Box(Modifier.size(side).fromMiniDisc(sheet).then(touch), contentAlignment = Alignment.Center) {
            if (square && !standby) {
                val cover = Modifier.fillMaxSize(.68f).clip(RoundedCornerShape(15))
                    .clickable(enabled = visible, onClickLabel = stringResource(R.string.ivory_disc)) { square = false }
                if (scene?.hero != null) Image(scene.hero, title, cover, contentScale = ContentScale.Crop)
                else Artwork(null, title, cover, 0)
            } else {
                VinylTurntable(
                    scene, title, playback, visible,
                    toggle = { if (standby) vm.playback.toggle() else square = true },
                    onSkip = { if (it) vm.playback.next(playback) else vm.playback.previousItem(playback) },
                    coverToggle = !standby,
                    sheet = sheet,
                )
            }
            val ink = MaterialTheme.colorScheme.onSurface
            Canvas(Modifier.matchParentSize().ivoryDeckDetails(sheet)) {
                val radius = size.width * .46f
                val origin = center - Offset(radius, radius)
                val bounds = Size(radius * 2, radius * 2)
                val stroke = Stroke(1.8.dp.toPx(), cap = StrokeCap.Round)
                drawArc(ink.copy(.18f), ArcStart, -ArcLength, false, origin, bounds, style = stroke)
                drawArc(ink, ArcStart, -ArcLength * fraction, false, origin, bounds, style = stroke)
                if (enabled) {
                    val a = Math.toRadians((ArcStart - ArcLength * fraction).toDouble())
                    val point = center + Offset(cos(a).toFloat(), sin(a).toFloat()) * radius
                    drawCircle(ivoryColors.background, 8.dp.toPx(), point)
                    drawCircle(ink, (if (preview == null) 5 else 7).dp.toPx(), point)
                }
            }
            Row(Modifier.align(Alignment.BottomCenter).ivoryDeckDetails(sheet).fillMaxWidth().padding(horizontal = 6.dp)
                .heightIn(min = 48.dp).clearAndSetSemantics {
                    contentDescription = label
                    val end = duration.toFloat().coerceAtLeast(1f)
                    progressBarRangeInfo = ProgressBarRangeInfo(fraction * end, 0f..end)
                    if (enabled) setProgress { seek(it / end) }
                }.onKeyEvent {
                    if (!enabled || it.type != KeyEventType.KeyDown) false
                    else when (it.key) {
                        Key.DirectionLeft, Key.DirectionDown -> seek(fraction - .05f)
                        Key.DirectionRight, Key.DirectionUp -> seek(fraction + .05f)
                        else -> false
                    }
                }.focusable(enabled),
                horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text(current, style = MaterialTheme.typography.labelSmall)
                Text(total, style = MaterialTheme.typography.labelSmall)
            }
        }
    }
}
