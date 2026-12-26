package jp.noppy.lumamusic.ui

import android.os.Build
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.BlurredEdgeTreatment
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import jp.noppy.lumamusic.R
import jp.noppy.lumamusic.core.LyricLine
import jp.noppy.lumamusic.core.parseLrc
import jp.noppy.lumamusic.data.Track
import jp.noppy.lumamusic.data.stableTrackId
import jp.noppy.lumamusic.playback.PlaybackUi
import kotlinx.coroutines.delay
import kotlin.math.abs

internal data class TimedLyrics(
    val lines: List<LyricLine>,
    val offset: Int,
    val position: Long,
) {
    val synced get() = lines.firstOrNull()?.timeMs != null
}

// Keep negative times ordered. Only a seek back into the audio needs to clamp to zero.
internal fun shiftLyrics(lines: List<LyricLine>, milliseconds: Int): List<LyricLine> {
    if (milliseconds == 0) return lines
    return lines.map { line ->
        val time = line.timeMs ?: return@map line
        val adjusted = if (milliseconds > 0 && time > Long.MAX_VALUE - milliseconds) Long.MAX_VALUE
            else time + milliseconds
        line.copy(timeMs = adjusted)
    }
}

@Composable
internal fun rememberTimedLyrics(vm: LumaViewModel, track: Track?, text: String, playback: PlaybackUi): TimedLyrics {
    val source = remember(text) { parseLrc(text) }
    if (track == null || source.firstOrNull()?.timeMs == null) return TimedLyrics(source, 0, playback.position)
    val offset = key(track.uri) {
        remember(track.uri) { vm.settings.lyricsOffset(stableTrackId(track.uri)) }
            .collectAsStateWithLifecycle(initialValue = 0).value
    }
    val lines = remember(source, offset) { shiftLyrics(source, offset) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var position by remember(track.uri, playback.position, lines) { mutableLongStateOf(playback.position) }
    // A normal playback update arrives every 350 ms. Wake at intervening line boundaries
    // without increasing polling frequency for the rest of the application.
    LaunchedEffect(lifecycle, track.uri, lines, playback.playing, playback.position) {
        if (!playback.playing) return@LaunchedEffect
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                val now = vm.playback.editorPosition(track.uri, requirePlaying = true) ?: break
                position = now
                val next = lines.firstOrNull { (it.timeMs ?: -1L) > now }?.timeMs ?: break
                if (next - now > 450L) break
                delay((next - now).coerceAtLeast(8L))
            }
        }
    }
    return TimedLyrics(lines, offset, position)
}

@Composable
internal fun LyricsTimingControl(track: Track, saved: Int, save: (Int) -> Unit) {
    var editing by rememberSaveable(track.uri) { mutableStateOf(false) }
    TextButton({ editing = true }) {
        Icon(Icons.Rounded.Tune, stringResource(R.string.lyrics_timing_short))
        Spacer(Modifier.width(5.dp))
        Text(if (saved == 0) "0 ms" else (if (saved > 0) "+" else "") + "$saved ms")
    }
    if (!editing) return
    var earlier by rememberSaveable(track.uri) { mutableStateOf(saved < 0) }
    var amount by rememberSaveable(track.uri) { mutableStateOf(abs(saved.toLong()).toString()) }
    val value = amount.toIntOrNull()?.takeIf { it >= 0 }
    CraftedSheet(stringResource(R.string.lyrics_timing), { editing = false }) {
        TrackText(track.title, maxLines = 2)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            CraftedChoiceChip(stringResource(R.string.lyrics_timing_early), earlier) { earlier = true }
            CraftedChoiceChip(stringResource(R.string.lyrics_timing_late), !earlier) { earlier = false }
        }
        CraftedInput(
            amount, { amount = it }, stringResource(R.string.lyrics_timing_ms),
            error = value == null, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            supportingText = {
                Text(stringResource(if (value == null) R.string.lyrics_timing_invalid else R.string.lyrics_timing_help))
            },
        )
        FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            CraftedButton(stringResource(R.string.lyrics_timing_reset), { amount = "0" })
            CraftedButton(stringResource(R.string.lyrics_timing_save), {
                if (value != null) {
                    save(if (earlier) -value else value)
                    editing = false
                }
            }, primary = true, enabled = value != null)
        }
    }
}

@Composable
internal fun Modifier.lyricFocus(soften: Boolean, reducedMotion: Boolean): Modifier {
    val radius by animateFloatAsState(if (soften) 1.7f else 0f,
        if (reducedMotion) snap() else tween(180), label = "lyric focus")
    if (radius <= .01f) return this
    if (Build.VERSION.SDK_INT >= 31) return blur(radius.dp, edgeTreatment = BlurredEdgeTreatment.Unbounded)
    // Older Android versions lack RenderEffect. Blend a small 3x3 kernel of the glyphs.
    val step = with(LocalDensity.current) { radius.dp.toPx() * .85f }
    return graphicsLayer {
        alpha = .135f
        compositingStrategy = CompositingStrategy.ModulateAlpha
    }.drawWithContent {
        for (x in -1..1) for (y in -1..1) {
            translate(x * step, y * step) { this@drawWithContent.drawContent() }
        }
    }
}
