package jp.noppy.lumamusic.ui

import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import jp.noppy.lumamusic.R
import jp.noppy.lumamusic.data.MusicPlaylist
import jp.noppy.lumamusic.data.PlayHistory
import jp.noppy.lumamusic.data.Track
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

@Composable
internal fun IvoryHeader(records: () -> Unit, settings: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(start = 24.dp, end = 14.dp, top = 8.dp, bottom = 12.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Icon(painterResource(R.drawable.ivory_signature), "Raffison", Modifier.rotate(-5f).widthIn(max = 126.dp))
        Spacer(Modifier.weight(1f))
        IconButton(records) { Icon(Icons.Rounded.AccessTime, stringResource(R.string.common_listening_records)) }
        IconButton(settings) { Icon(Icons.Rounded.Settings, stringResource(R.string.settings_title)) }
    }
}

@Composable
internal fun IvoryPicks(
    tracks: List<Track>, vm: LumaViewModel, favorites: Set<String>,
    playlists: List<MusicPlaylist>, open: () -> Unit,
) {
    val date = rememberHistoryCalendar().today
    var chosen by rememberSaveable(date.toEpochDay()) { mutableStateOf<String?>(null) }
    val index = tracks.indexOfFirst { it.uri == chosen }.takeIf { it >= 0 }
        ?: Math.floorMod(date.toEpochDay(), tracks.size.toLong()).toInt()
    val track = tracks[index]
    val reduced = LocalReducedMotion.current
    val pick = stringResource(R.string.ivory_pick)
    val previous = stringResource(R.string.ivory_previous)
    val next = stringResource(R.string.ivory_more)
    val play = { vm.browseRecommendation(tracks, index, open) }
    var offset by remember(track.uri) { mutableFloatStateOf(0f) }
    var dragging by remember(track.uri) { mutableStateOf(false) }
    fun move(step: Int): Boolean {
        chosen = tracks[(index + step + tracks.size) % tracks.size].uri
        return true
    }
    LaunchedEffect(track.uri, dragging) {
        if (!dragging && offset != 0f) animate(offset, 0f, animationSpec = tween(180)) { x, _ -> offset = x }
    }
    val updatedMove by rememberUpdatedState<(Int) -> Boolean> { step -> move(step) }
    Column(Modifier.widthIn(max = 450.dp).fillMaxWidth().padding(horizontal = 24.dp, vertical = 8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.width(48.dp), horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Icon(Icons.Rounded.WbSunny, null, Modifier.size(21.dp))
                Text(if (LocalConfiguration.current.locales[0].language == "ja") pick.toList().joinToString("\n")
                     else pick.replace(' ', '\n'), style = MaterialTheme.typography.titleLarge.copy(fontSize = 19.sp))
                Text("${date.monthValue}/${date.dayOfMonth}", fontFamily = FontFamily.Serif, fontStyle = FontStyle.Italic, fontSize = 14.sp)
            }
            BoxWithConstraints(Modifier.weight(1f).aspectRatio(1.07f), contentAlignment = Alignment.Center) {
                val card = minOf(maxWidth * .82f, maxHeight * .88f)
                val shape = RoundedCornerShape(13)
                val swipe = if (tracks.size < 2) Modifier else Modifier
                    .semantics {
                        customActions = listOf(CustomAccessibilityAction(previous) { move(-1) },
                            CustomAccessibilityAction(next) { move(1) })
                    }
                    .pointerInput(track.uri, reduced) {
                        var distance = 0f
                        detectHorizontalDragGestures(
                            onDragStart = { dragging = true; distance = 0f },
                            onDragCancel = { dragging = false },
                            onDragEnd = {
                                dragging = false
                                if (kotlin.math.abs(distance) > size.width * .16f) updatedMove(if (distance < 0) 1 else -1)
                            },
                        ) { change, dx ->
                            change.consume()
                            distance += dx
                            if (!reduced) offset = distance.coerceIn(-size.width * .5f, size.width * .5f)
                        }
                    }
                for (layer in minOf(2, tracks.lastIndex) downTo 0) {
                    val item = tracks[(index + layer) % tracks.size]
                    LaunchedEffect(item.uri, item.detailState) { vm.ensureDetails(item.uri) }
                    val action = if (layer == 0) swipe.clip(shape).clickable(onClick = play) else Modifier
                    Artwork(item.artworkThumbnail ?: item.artwork, item.title,
                        Modifier.size(card).graphicsLayer {
                            rotationZ = when (layer) { 2 -> -10f; 1 -> 9f; else -> -1.8f + 13f * offset / size.width }
                            translationX = when (layer) { 2 -> -size.width * .075f; 1 -> size.width * .075f; else -> offset }
                            translationY = size.height * (if (layer == 0) .04f else -.03f)
                        }.shadow(4.dp, shape).then(action), 0)
                }
            }
        }
        Row(Modifier.padding(start = 58.dp, top = 6.dp, bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f).clickable(onClick = play)) {
                val latin = track.title.all { it.code < 256 }
                val style = if (latin) MaterialTheme.typography.headlineMedium.copy(
                    fontFamily = FontFamily.Serif, fontStyle = FontStyle.Italic) else MaterialTheme.typography.titleLarge
                DockMarqueeText(track.title, style, !reduced)
                TrackText(track.artist, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            key(track.uri) { TrackActions(track, track.uri in favorites, { vm.favorite(track.uri) }, vm, playlists) }
            IconButton(play, Modifier.size(48.dp).ivoryRing()) {
                Icon(Icons.Rounded.PlayArrow, stringResource(R.string.common_play))
            }
        }
    }
}

@Composable
internal fun IvoryRecent(
    tracks: List<Track>, vm: LumaViewModel, favorites: Set<String>, playlists: List<MusicPlaylist>,
    open: () -> Unit, history: () -> Unit,
) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 24.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(stringResource(R.string.home_recent), Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
        IconButton(history) { Icon(Icons.AutoMirrored.Rounded.ArrowForward, stringResource(R.string.common_view_all)) }
    }
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val card = ((maxWidth - 80.dp) / 3).coerceIn(92.dp, 142.dp)
        LazyRow(Modifier.nestedScroll(HomeShelfScrollBoundary), contentPadding = PaddingValues(horizontal = 24.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            items(tracks, key = { it.uri }) { track ->
                LaunchedEffect(track.uri, track.detailState) { vm.ensureDetails(track.uri) }
                Column(Modifier.width(card)) {
                    Artwork(track.artworkThumbnail ?: track.artwork, track.title,
                        Modifier.size(card).clip(RoundedCornerShape(18.dp)).clickable {
                            vm.browseTrack(listOf(track), 0, open)
                        }, 18)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        TrackText(track.title, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                        TrackActions(track, track.uri in favorites, { vm.favorite(track.uri) }, vm, playlists)
                    }
                }
            }
        }
    }
}

internal data class IvoryDay(val date: LocalDate, val count: Int, val top: Track?)

internal fun ivoryWeek(history: List<Pair<PlayHistory, Track>>, zone: ZoneId, today: LocalDate): List<IvoryDay> {
    val groups = groupHistoryByDay(history, zone).associateBy { it.date }
    return (6 downTo 0).map { ago ->
        val date = today.minusDays(ago.toLong())
        val entries = groups[date]?.entries.orEmpty()
        val top = entries.groupBy { it.second.uri }.values.maxByOrNull { it.size }?.first()?.second
        IvoryDay(date, entries.size, top)
    }
}

@Composable
internal fun IvoryWeek(history: List<Pair<PlayHistory, Track>>, zone: ZoneId, today: LocalDate, play: (Track) -> Unit) {
    val days = remember(history, zone, today) { ivoryWeek(history, zone, today) }
    val peak = days.maxOf { it.count }.coerceAtLeast(1)
    val weekday = DateTimeFormatter.ofPattern("EEEEE", LocalConfiguration.current.locales[0])
    val ink = MaterialTheme.colorScheme.onSurface
    Text(stringResource(R.string.ivory_week), Modifier.padding(top = 8.dp), style = MaterialTheme.typography.bodySmall)
    Box(Modifier.fillMaxWidth()) {
        Canvas(Modifier.fillMaxWidth().height(82.dp)) {
            val path = Path()
            var last = Offset.Zero
            days.forEachIndexed { i, day ->
                val x = (i + .5f) * size.width / 7
                val y = (66f - 50f * day.count / peak).dp.toPx()
                val mid = (x + last.x) / 2
                if (i == 0) path.moveTo(x, y) else path.cubicTo(mid, last.y, mid, y, x, y)
                last = Offset(x, y)
            }
            drawPath(path, ink, style = Stroke(1.dp.toPx()))
        }
        Row {
            days.forEach { day ->
                val action = day.top?.let { track -> Modifier.clickable { play(track) } } ?: Modifier
                Column(Modifier.weight(1f).then(action), horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(Modifier.height(82.dp)) {
                        val position = Modifier.offset(y = (50f - 50f * day.count / peak).dp)
                        day.top?.let { track ->
                            Artwork(track.artworkThumbnail ?: track.artwork, track.title, position.size(32.dp).clip(CircleShape), 0)
                        } ?: Canvas(position.size(32.dp)) { drawCircle(ink, 3.dp.toPx()) }
                    }
                    Text(weekday.format(day.date), style = MaterialTheme.typography.bodySmall)
                    Text(pluralStringResource(R.plurals.records_play_count, day.count, day.count.toLong()),
                        style = MaterialTheme.typography.labelSmall)
                }
            }
        }
    }
}
