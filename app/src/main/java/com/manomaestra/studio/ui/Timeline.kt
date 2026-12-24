package com.manomaestra.studio.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.manomaestra.studio.data.Media
import com.manomaestra.studio.engine.Element
import com.manomaestra.studio.engine.label
import com.manomaestra.studio.engine.retimed
import com.manomaestra.studio.engine.tint
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.max

private const val ROWS = 3

/** Medidas de la línea de tiempo en píxeles. */
private class Metrics(val dp: Float, durationMs: Long) {
    val pxPerMs = (if (durationMs > 300_000L) 24f else 56f) * dp / 1000f
    val filmTop = 20f * dp
    val filmHeight = 40f * dp
    val laneHeight = 22f * dp
    val handle = 24f * dp

    fun x(t: Long, now: Long, width: Float): Float = width / 2f + (t - now) * pxPerMs
    fun laneTop(row: Int): Float = 64f * dp + row * 25f * dp
}

private fun rows(elements: List<Element>): Map<String, Int> {
    val ends = LongArray(ROWS)
    val out = HashMap<String, Int>()
    for (element in elements.sortedBy { it.startMs }) {
        var row = ends.indexOfFirst { it <= element.startMs }
        if (row < 0) row = ends.indices.minByOrNull { ends[it] } ?: 0
        ends[row] = element.endMs
        out[element.id] = row
    }
    return out
}

private fun chipAt(state: EditorState, m: Metrics, p: Offset, width: Float): Element? {
    val rows = rows(state.project.elements)
    val hits = state.project.elements.filter { element ->
        val top = m.laneTop(rows[element.id] ?: 0)
        p.y >= top - 1.5f * m.dp && p.y <= top + m.laneHeight + 1.5f * m.dp &&
            p.x >= m.x(element.startMs, state.time, width) &&
            p.x <= m.x(element.endMs, state.time, width) + 6f * m.dp
    }
    return hits.firstOrNull { it.id == state.selectedId } ?: hits.lastOrNull()
}

/**
 * Arrastrar mueve el tiempo; tocar una ficha la selecciona; mantenerla pulsada la desplaza
 * y su borde derecho cambia la duración.
 */
private suspend fun PointerInputScope.timelineGestures(state: EditorState, haptics: HapticFeedback) {
    awaitEachGesture {
        val down = awaitFirstDown()
        state.playing = false
        val duration = state.project.durationMs
        val m = Metrics(density, duration)
        val width = size.width.toFloat()
        val slop = viewConfiguration.touchSlop
        val originTime = state.time
        val chip = chipAt(state, m, down.position, width)

        if (chip != null && chip.id == state.selectedId &&
            down.position.x > m.x(chip.endMs, originTime, width) - m.handle
        ) {
            var edited = false
            while (true) {
                val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                if (!change.pressed) break
                val dx = change.position.x - down.position.x
                if (!edited && abs(dx) < slop) continue
                if (!edited) {
                    state.checkpoint()
                    edited = true
                }
                val length = (chip.durationMs + (dx / m.pxPerMs).toLong())
                    .coerceIn(400L, (duration - chip.startMs).coerceAtLeast(400L))
                state.preview(chip.retimed(chip.startMs, length))
                change.consume()
            }
            if (edited) state.persist()
            return@awaitEachGesture
        }

        var dragged = false
        if (chip != null) {
            var released = false
            withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) {
                while (!released && !dragged) {
                    val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id }
                    if (change == null || !change.pressed) released = true
                    else if (abs(change.position.x - down.position.x) > slop) dragged = true
                }
            }
            if (released) {
                state.selectedId = chip.id
                state.mode = Mode.Idle
                return@awaitEachGesture
            }
            if (!dragged) {
                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                state.selectedId = chip.id
                state.mode = Mode.Idle
                state.checkpoint()
                while (true) {
                    val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                    if (!change.pressed) break
                    val shift = ((change.position.x - down.position.x) / m.pxPerMs).toLong()
                    val start = (chip.startMs + shift)
                        .coerceIn(0L, (duration - chip.durationMs).coerceAtLeast(0L))
                    state.preview(chip.retimed(start, chip.durationMs))
                    change.consume()
                }
                state.persist()
                return@awaitEachGesture
            }
        }

        while (true) {
            val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
            val dx = change.position.x - down.position.x
            if (!dragged && abs(dx) > slop) dragged = true
            if (!change.pressed) break
            if (dragged) {
                state.time = (originTime - (dx / m.pxPerMs).toLong()).coerceIn(0L, duration)
                change.consume()
            }
        }
        if (!dragged) {
            val tapped = ((down.position.x - width / 2f) / m.pxPerMs).toLong()
            state.time = (originTime + tapped).coerceIn(0L, duration)
            if (state.mode == Mode.Idle) state.selectedId = null
        }
    }
}

@Composable
fun Timeline(state: EditorState, frames: List<ImageBitmap>, modifier: Modifier = Modifier) {
    val haptics = LocalHapticFeedback.current
    val ruler = remember { android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG) }
    val names = remember { android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG) }
    Canvas(modifier.pointerInput(state) { timelineGestures(state, haptics) }) {
        val duration = state.project.durationMs
        val now = state.time
        val m = Metrics(density, duration)
        val w = size.width
        val left = m.x(0L, now, w)
        val right = m.x(duration, now, w)

        // Regla de tiempo
        ruler.color = 0xFF9DA3BC.toInt()
        ruler.textSize = 9.sp.toPx()
        ruler.textAlign = android.graphics.Paint.Align.CENTER
        val step = if (m.pxPerMs * 1000f < 40f * m.dp) 5000L else 1000L
        var tick = ((now - (w / 2f / m.pxPerMs).toLong()) / step).coerceAtLeast(0L) * step
        while (tick <= duration && m.x(tick, now, w) <= w) {
            val at = m.x(tick, now, w)
            drawLine(Tone.Line, Offset(at, 13.dp.toPx()), Offset(at, 17.dp.toPx()), 1.dp.toPx())
            if (tick % (step * 2) == 0L) {
                val text = Media.clock(tick)
                drawIntoCanvas { it.nativeCanvas.drawText(text, at, 10.dp.toPx(), ruler) }
            }
            tick += step
        }

        // Tira de fotogramas
        if (frames.isEmpty()) {
            drawRect(Tone.PanelHi, Offset(left, m.filmTop), Size(right - left, m.filmHeight))
        } else {
            val slice = duration.toFloat() / frames.size
            frames.forEachIndexed { i, image ->
                val a = m.x((i * slice).toLong(), now, w)
                val b = m.x(((i + 1) * slice).toLong(), now, w)
                if (b >= 0f && a <= w) {
                    val tile = max(8f, m.filmHeight * image.width / image.height)
                    clipRect(a, m.filmTop, b, m.filmTop + m.filmHeight) {
                        var cursor = a
                        while (cursor < b) {
                            drawImage(
                                image,
                                dstOffset = IntOffset(cursor.toInt(), m.filmTop.toInt()),
                                dstSize = IntSize(ceil(tile).toInt(), m.filmHeight.toInt())
                            )
                            cursor += tile
                        }
                    }
                }
            }
        }

        // Recorte
        val inside = m.x(state.project.trimStartMs, now, w)
        val outside = m.x(state.project.trimEndMs, now, w)
        val shade = Color(0xCC0E0F19)
        drawRect(shade, Offset(left, m.filmTop), Size((inside - left).coerceAtLeast(0f), m.filmHeight))
        drawRect(shade, Offset(outside, m.filmTop), Size((right - outside).coerceAtLeast(0f), m.filmHeight))
        if (state.project.trimStartMs > 0L || state.project.trimEndMs < duration) {
            drawRect(Tone.Coral, Offset(inside, m.filmTop), Size(3.dp.toPx(), m.filmHeight))
            drawRect(Tone.Coral, Offset(outside - 3.dp.toPx(), m.filmTop), Size(3.dp.toPx(), m.filmHeight))
        }

        for (marker in state.project.markers) {
            val at = m.x(marker, now, w)
            drawCircle(Tone.Sun, 4.dp.toPx(), Offset(at, 15.dp.toPx()))
            drawRect(Tone.Sun, Offset(at - 0.5f * m.dp, 15.dp.toPx()), Size(m.dp, 7.dp.toPx()))
        }

        // Fichas de los elementos
        names.color = 0xFFFFFFFF.toInt()
        names.textSize = 10.sp.toPx()
        val rows = rows(state.project.elements)
        val selectedId = state.selectedId
        for (element in state.project.elements.sortedBy { if (it.id == selectedId) 1 else 0 }) {
            val a = m.x(element.startMs, now, w)
            val b = m.x(element.endMs, now, w)
            if (b < 0f || a > w) continue
            val top = m.laneTop(rows[element.id] ?: 0)
            val chosen = element.id == selectedId
            val box = Size((b - a - m.dp).coerceAtLeast(8.dp.toPx()), m.laneHeight)
            val round = CornerRadius(7.dp.toPx())
            drawRoundRect(Color(element.tint), Offset(a, top), box, round, alpha = if (chosen) 1f else 0.8f)
            val margin = if (chosen) 14.dp.toPx() else 4.dp.toPx()
            clipRect(a, top, max(a, a + box.width - margin), top + m.laneHeight) {
                drawIntoCanvas {
                    it.nativeCanvas.drawText(element.label, max(a, 0f) + 7.dp.toPx(), top + m.laneHeight * 0.68f, names)
                }
            }
            if (chosen) {
                drawRoundRect(Color.White, Offset(a, top), box, round, style = Stroke(2.dp.toPx()))
                drawRoundRect(
                    Color.White, Offset(a + box.width - 9.dp.toPx(), top + 5.dp.toPx()),
                    Size(4.dp.toPx(), m.laneHeight - 10.dp.toPx()), CornerRadius(2.dp.toPx())
                )
            }
        }

        // Cabezal
        drawRect(Color.White, Offset(w / 2f - m.dp, 5.dp.toPx()), Size(2f * m.dp, size.height - 5.dp.toPx()))
        drawCircle(Color.White, 5.dp.toPx(), Offset(w / 2f, 6.dp.toPx()))
    }
}
