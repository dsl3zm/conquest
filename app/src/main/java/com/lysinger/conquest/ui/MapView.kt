package com.lysinger.conquest.ui

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lysinger.conquest.game.Game
import com.lysinger.conquest.game.GameMap
import com.lysinger.conquest.game.Pt
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

data class MapHighlight(
    val selected: Int = -1,
    val target: Int = -1,
    val candidates: Set<Int> = emptySet(),
    val arrowColor: Color = Palette.AttackRed,
)

private fun Path.line(pts: List<Pt>) {
    moveTo(pts[0].x, pts[0].y)
    for (i in 1 until pts.size) lineTo(pts[i].x, pts[i].y)
}

/** Badge radius in dp: full size when there's room, smaller on crowded maps until you zoom in. */
private fun badgeDp(map: GameMap, dpPerUnit: Float) =
    ((map.crowding * dpPerUnit * 0.5f).coerceIn(7f, 11f) * 2).roundToInt() / 2f

private class Fit(val base: Float, val ox: Float, val oy: Float, val minX: Float, val minY: Float) {
    /** map units → fitted content pixels (before zoom/pan) */
    fun content(p: Pt) = Offset((p.x - minX) * base + ox, (p.y - minY) * base + oy)
    fun toMap(c: Offset) = Pt((c.x - ox) / base + minX, (c.y - oy) / base + minY)
}

private fun fit(map: GameMap, size: Size): Fit {
    val b = map.bounds
    val base = min(size.width / b.width, size.height / b.height)
    return Fit(base, (size.width - b.width * base) / 2, (size.height - b.height * base) / 2, b.minX, b.minY)
}

/**
 * The war map. With a [game] territories take their owner's colour and show army counts; without one
 * (menu previews) they're tinted by continent. Pinch to zoom, drag to pan, tap to pick a territory.
 */
@Composable
fun MapView(
    map: GameMap,
    game: Game?,
    modifier: Modifier = Modifier,
    highlight: MapHighlight = MapHighlight(),
    interactive: Boolean = true,
    showNames: Boolean = false,
    showLabels: Boolean = true,
    /** Shown as a ⟳ button when set. */
    onRotate: (() -> Unit)? = null,
    onTap: (Int) -> Unit = {},
) {
    val paths = remember(map) {
        map.territories.map { t ->
            Path().apply {
                fillType = PathFillType.EvenOdd
                t.rings.forEach { line(it); close() }
            }
        }
    }
    val coast = remember(map) { Path().apply { map.coast.forEach(::line) } }
    val inner = remember(map) { Path().apply { map.inner.forEach(::line) } }
    val sea = remember(map) {
        Path().apply {
            map.seaLinks.forEach { link ->
                val p = map.territories[link.a].center
                val q = map.territories[link.b].center
                if (link.wraps) {
                    val y = (p.y + q.y) / 2
                    line(listOf(p, Pt(map.bounds.minX, y)))
                    line(listOf(q, Pt(map.bounds.maxX, y)))
                } else line(listOf(p) + link.via + q)
            }
        }
    }

    var scale by remember(map) { mutableFloatStateOf(1f) }
    var pan by remember(map) { mutableStateOf(Offset.Zero) }
    val tapHandler by rememberUpdatedState(onTap)

    val measurer = rememberTextMeasurer(cacheSize = 64)
    val layouts = remember { HashMap<String, TextLayoutResult>() }
    fun layout(key: String, text: String, style: TextStyle): TextLayoutResult =
        layouts.getOrPut(key) { measurer.measure(text, style) }

    val pulse by rememberInfiniteTransition(label = "pulse").animateFloat(
        0.35f, 1f, infiniteRepeatable(tween(650), RepeatMode.Reverse), label = "pulse",
    )

    val nameStyle = TextStyle(
        color = Palette.Ivory, fontSize = 9.sp, fontWeight = FontWeight.Medium,
        shadow = Shadow(Color.Black, Offset(0f, 1f), 3f),
    )
    val contStyle = TextStyle(
        color = Palette.Gold.copy(alpha = 0.85f), fontSize = if (map.wide) 7.5.sp else 9.sp, fontWeight = FontWeight.Bold, letterSpacing = if (map.wide) 0.8.sp else 1.5.sp,
        shadow = Shadow(Color.Black, Offset(0f, 1f), 4f),
    )

    var view by remember { mutableStateOf(IntSize.Zero) }
    fun zoomAt(at: Offset, zoom: Float, panBy: Offset = Offset.Zero) {
        val w = view.width.toFloat()
        val h = view.height.toFloat()
        val newScale = (scale * zoom).coerceIn(1f, if (map.wide) 8f else 5f)
        val p = at - (at - pan) / scale * newScale + panBy
        scale = newScale
        pan = Offset(p.x.coerceIn(w - w * newScale, 0f), p.y.coerceIn(h - h * newScale, 0f))
    }
    fun zoomBy(zoom: Float) = zoomAt(Offset(view.width / 2f, view.height / 2f), zoom)

    var gestures = Modifier.clipToBounds().onSizeChanged {
        // Turning the phone changes the fit, so start again from the whole map.
        if (view != IntSize.Zero && (view.width > view.height) != (it.width > it.height)) { scale = 1f; pan = Offset.Zero }
        view = it
        zoomBy(1f)
    }
    if (interactive) {
        gestures = gestures
            .pointerInput(map) {
                detectTransformGestures { centroid, panBy, zoom, _ ->
                    zoomAt(centroid, zoom, panBy)
                }
            }
            .pointerInput(map) {
                detectTapGestures { pos ->
                    val f = fit(map, Size(size.width.toFloat(), size.height.toFloat()))
                    val mp = f.toMap((pos - pan) / scale)
                    map.hit(mp, slop = 36f / (f.base * scale), badge = badgeDp(map, f.base * scale / density) * density / (f.base * scale))?.let(tapHandler)
                }
            }
    }

    Box(modifier) {
        Canvas(Modifier.fillMaxSize().then(gestures)) {
            drawRect(Palette.oceanBrush)
            val f = fit(map, size)
            val k = f.base * scale
            fun screen(p: Pt) = f.content(p) * scale + pan

            withTransform({
                translate(pan.x, pan.y)
                scale(scale, scale, pivot = Offset.Zero)
                translate(f.ox, f.oy)
                scale(f.base, f.base, pivot = Offset.Zero)
                translate(-f.minX, -f.minY)
            }) {
                val px = 1f / k // one screen pixel in map units
                drawPath(coast, Palette.Shallows, style = Stroke((if (!interactive) 5 else if (map.wide) 9 else 16).dp.toPx() * px, cap = StrokeCap.Round, join = StrokeJoin.Round))
                drawPath(
                    sea, Color.White.copy(alpha = 0.45f),
                    style = Stroke(1.6.dp.toPx() * px, pathEffect = PathEffect.dashPathEffect(floatArrayOf(7.dp.toPx() * px, 5.dp.toPx() * px))),
                )
                map.territories.forEach { t ->
                    val color = when {
                        game == null -> Palette.continents[t.continent % Palette.continents.size]
                        game.owner[t.id] < 0 -> Palette.Parchment
                        else -> Palette.territoryFill(game.players[game.owner[t.id]].color)
                    }
                    drawPath(paths[t.id], color)
                }
                drawPath(inner, Palette.Ink.copy(alpha = 0.55f), style = Stroke((if (map.wide) 0.7 else 1.1).dp.toPx() * px))
                drawPath(coast, Palette.Ink, style = Stroke((if (map.wide) 1.4 else 2.2).dp.toPx() * px, cap = StrokeCap.Round, join = StrokeJoin.Round))

                highlight.candidates.forEach {
                    drawPath(paths[it], Palette.Gold.copy(alpha = 0.18f * pulse))
                    drawPath(paths[it], Palette.Gold.copy(alpha = pulse), style = Stroke(2.6.dp.toPx() * px, join = StrokeJoin.Round))
                }
                if (highlight.selected >= 0) {
                    drawPath(paths[highlight.selected], Color.White.copy(alpha = 0.22f))
                    drawPath(paths[highlight.selected], Color.White, style = Stroke(3.dp.toPx() * px, join = StrokeJoin.Round))
                }
                if (highlight.target >= 0) {
                    drawPath(paths[highlight.target], highlight.arrowColor, style = Stroke(3.dp.toPx() * px, join = StrokeJoin.Round))
                }
            }

            val badge = badgeDp(map, k / density)
            if (highlight.selected >= 0 && highlight.target >= 0) {
                val a = map.territories[highlight.selected].center
                val b = map.territories[highlight.target].center
                val link = map.wrapLink(highlight.selected, highlight.target)
                val inset = (badge + 3).dp.toPx()
                if (link == null) {
                    arrow(screen(a), screen(b), highlight.arrowColor, inset, inset)
                } else {
                    // Off one edge of the map and back in at the other.
                    val y = (a.y + b.y) / 2
                    val (out, back) = if (link.a == highlight.selected) map.bounds.minX to map.bounds.maxX else map.bounds.maxX to map.bounds.minX
                    arrow(screen(a), screen(Pt(out, y)), highlight.arrowColor, inset, 4.dp.toPx())
                    arrow(screen(Pt(back, y)), screen(b), highlight.arrowColor, 0f, inset)
                }
            }

            // continent names and bonuses
            if (showLabels) map.continents.forEach { c ->
                val label = layout("c${c.id}", "${c.name.uppercase()}  +${c.bonus}", contStyle)
                val at = screen(c.labelAt)
                drawText(label, topLeft = at - Offset(label.size.width / 2f, label.size.height / 2f))
            }

            // On crowded maps names wait until there's room for them.
            val roomy = map.crowding * k / density >= 32f
            val names = showNames || (scale >= 1.8f && (roomy || scale >= 3f))
            val badgeStyle = TextStyle(color = Color.White, fontSize = badge.sp, fontWeight = FontWeight.Bold)
            map.territories.forEach { t ->
                val at = screen(t.center)
                if (game != null && game.owner[t.id] >= 0) {
                    val owner = game.players[game.owner[t.id]]
                    val r = (if (game.armies[t.id] >= 100) badge + 2 else badge).dp.toPx()
                    drawCircle(Palette.Ink.copy(alpha = 0.5f), r + 1.5.dp.toPx(), at + Offset(0f, 1.dp.toPx()))
                    drawCircle(Palette.badge(owner.color), r, at)
                    drawCircle(Palette.Ivory.copy(alpha = 0.9f), r, at, style = Stroke(1.3.dp.toPx()))
                    val n = game.armies[t.id]
                    val txt = layout("a$badge/$n", if (n == 0) "+" else n.toString(), badgeStyle)
                    drawText(txt, topLeft = at - Offset(txt.size.width / 2f, txt.size.height / 2f))
                } else if (game != null) {
                    drawCircle(Palette.Ink.copy(alpha = 0.35f), (badge * 0.28f).dp.toPx(), at)
                }
                if (names || (roomy && game != null && game.owner[t.id] < 0)) {
                    val nm = layout("n${t.id}", t.name, nameStyle)
                    val dy = if (game != null && game.owner[t.id] >= 0) (badge + 2).dp.toPx() else 4.dp.toPx()
                    drawText(nm, topLeft = Offset(at.x - nm.size.width / 2f, at.y + dy))
                }
            }
        }

        if (interactive) {
            Column(Modifier.align(Alignment.TopEnd).padding(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                if (onRotate != null) ZoomButton("⟳", onRotate)
                ZoomButton("+") { zoomBy(1.6f) }
                if (scale > 1.01f) {
                    ZoomButton("−") { zoomBy(1 / 1.6f) }
                    ZoomButton("⤢") { scale = 1f; pan = Offset.Zero }
                }
            }
        }
    }
}

@Composable
private fun ZoomButton(glyph: String, onClick: () -> Unit) {
    Box(
        Modifier
            .size(34.dp)
            .clip(CircleShape)
            .background(Palette.Panel)
            .border(1.dp, Palette.PanelLine, CircleShape)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { Text(glyph, color = Palette.Gold, fontSize = 18.sp) }
}

private fun DrawScope.arrow(from: Offset, to: Offset, color: Color, startInset: Float, endInset: Float) {
    if ((to - from).getDistance() < startInset + endInset + 6.dp.toPx()) return // no room; the outlines say it
    val ang = atan2(to.y - from.y, to.x - from.x)
    val a = from + Offset(cos(ang), sin(ang)) * startInset
    val b = to - Offset(cos(ang), sin(ang)) * endInset
    val w = 3.5.dp.toPx()
    drawLine(Color.Black.copy(alpha = 0.5f), a, b, w + 2.dp.toPx(), StrokeCap.Round)
    drawLine(color, a, b, w, StrokeCap.Round)
    val head = 11.dp.toPx()
    val p = Path().apply {
        moveTo(b.x + cos(ang) * 4.dp.toPx(), b.y + sin(ang) * 4.dp.toPx())
        lineTo(b.x - cos(ang - 0.5f) * head, b.y - sin(ang - 0.5f) * head)
        lineTo(b.x - cos(ang + 0.5f) * head, b.y - sin(ang + 0.5f) * head)
        close()
    }
    drawPath(p, color)
}
