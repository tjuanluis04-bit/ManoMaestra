package com.manomaestra.studio.ui

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.view.TextureView
import android.view.View
import android.view.ViewOutlineProvider
import android.widget.FrameLayout
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.exoplayer.ExoPlayer
import com.manomaestra.studio.engine.ArrowElement
import com.manomaestra.studio.engine.BadgeElement
import com.manomaestra.studio.engine.EffectElement
import com.manomaestra.studio.engine.Element
import com.manomaestra.studio.engine.HandElement
import com.manomaestra.studio.engine.Pt
import com.manomaestra.studio.engine.SceneRenderer
import com.manomaestra.studio.engine.ShapeElement
import com.manomaestra.studio.engine.StepKind
import com.manomaestra.studio.engine.StrokeElement
import com.manomaestra.studio.engine.TextElement
import com.manomaestra.studio.engine.TextKind
import com.manomaestra.studio.engine.Zoom
import com.manomaestra.studio.engine.ZoomElement
import com.manomaestra.studio.engine.ZoomState
import kotlin.math.min

/** Dibuja los elementos sobre el video, más las guías de edición. */
@SuppressLint("ViewConstructor")
private class OverlayView(context: Context) : View(context) {
    private val renderer = SceneRenderer()
    private val line = Paint(Paint.ANTI_ALIAS_FLAG)
    private val path = Path()
    private val dp = resources.displayMetrics.density
    private var elements: List<Element> = emptyList()
    private var time = 0L
    private var selection: Element? = null
    private var draft: Element? = null

    fun show(elements: List<Element>, time: Long, selection: Element?, draft: Element?) {
        this.elements = elements
        this.time = time
        this.selection = selection
        this.draft = draft
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        val chosen = selection
        if (chosen is HandElement) guides(canvas, chosen)
        renderer.draw(canvas, width, height, time, elements)
        draft?.let { renderer.draw(canvas, width, height, time, listOf(it)) }
        if (chosen != null && chosen !is HandElement) outline(canvas, chosen)
    }

    private fun bounds(element: Element): RectF? {
        val w = width.toFloat()
        val h = height.toFloat()
        val unit = min(w, h)
        fun around(p: Pt, rx: Float, ry: Float) = RectF(p.x * w - rx, p.y * h - ry, p.x * w + rx, p.y * h + ry)
        fun span(points: List<Pt>) = RectF(
            points.minOf { it.x } * w, points.minOf { it.y } * h,
            points.maxOf { it.x } * w, points.maxOf { it.y } * h
        )
        return when (element) {
            is StrokeElement -> if (element.points.isEmpty()) null else span(element.points)
            is ArrowElement -> span(listOf(element.a, element.b))
            is ShapeElement -> span(listOf(element.a, element.b))
            is TextElement -> {
                val box = around(element.pos, unit * 0.2f * element.size, unit * 0.07f * element.size)
                if (element.kind == TextKind.BUBBLE) box.offset(0f, -unit * 0.08f * element.size)
                box
            }
            is BadgeElement -> around(element.pos, unit * 0.055f * element.size, unit * 0.055f * element.size)
            is EffectElement -> around(element.pos, unit * 0.12f * element.size, unit * 0.12f * element.size)
            is ZoomElement -> around(element.center, w / element.scale / 2f, h / element.scale / 2f)
            is HandElement -> null
        }
    }

    private fun outline(canvas: Canvas, element: Element) {
        if (time < element.startMs || time >= element.endMs) return
        val box = bounds(element) ?: return
        box.inset(-7f * dp, -7f * dp)
        path.reset()
        path.addRoundRect(box, 10f * dp, 10f * dp, Path.Direction.CW)
        line.style = Paint.Style.STROKE
        line.pathEffect = DashPathEffect(floatArrayOf(7f * dp, 5f * dp), 0f)
        line.strokeWidth = 4f * dp
        line.color = 0x99000000.toInt()
        canvas.drawPath(path, line)
        line.strokeWidth = 2f * dp
        line.color = 0xFFFFFFFF.toInt()
        canvas.drawPath(path, line)
        line.pathEffect = null
    }

    /** Recorrido numerado de la mano seleccionada. */
    private fun guides(canvas: Canvas, hand: HandElement) {
        val w = width.toFloat()
        val h = height.toFloat()
        val moves = hand.steps.filter { it.kind != StepKind.WAIT }
        path.reset()
        path.moveTo(hand.from.x * w, hand.from.y * h)
        for (step in moves) {
            if (step.path.isEmpty()) path.lineTo(step.target.x * w, step.target.y * h)
            else step.path.forEach { path.lineTo(it.x * w, it.y * h) }
        }
        line.style = Paint.Style.STROKE
        line.strokeWidth = 2f * dp
        line.color = 0xCC9B8CFF.toInt()
        line.pathEffect = DashPathEffect(floatArrayOf(6f * dp, 5f * dp), 0f)
        canvas.drawPath(path, line)
        line.pathEffect = null
        moves.forEachIndexed { i, step ->
            val at = step.path.firstOrNull() ?: step.target
            val x = at.x * w
            val y = at.y * h
            line.style = Paint.Style.FILL
            line.color = 0xE69B8CFF.toInt()
            canvas.drawCircle(x, y, 10f * dp, line)
            line.color = 0xFFFFFFFF.toInt()
            line.textAlign = Paint.Align.CENTER
            line.textSize = 11f * dp
            canvas.drawText((i + 1).toString(), x, y - (line.ascent() + line.descent()) / 2f, line)
        }
    }
}

/** Video (TextureView) con la capa de elementos y el zoom de cámara. */
@SuppressLint("ViewConstructor")
class StageView(context: Context) : FrameLayout(context) {
    val video = TextureView(context)
    private val overlay = OverlayView(context)
    private val content = FrameLayout(context)
    private var zoom = ZoomState(1f, 0.5f, 0.5f)

    init {
        val fill = FrameLayout.LayoutParams.MATCH_PARENT
        content.addView(video, FrameLayout.LayoutParams(fill, fill))
        content.addView(overlay, FrameLayout.LayoutParams(fill, fill))
        addView(content, FrameLayout.LayoutParams(fill, fill))
        outlineProvider = ViewOutlineProvider.BOUNDS
        clipToOutline = true
    }

    fun show(elements: List<Element>, time: Long, selection: Element?, draft: Element?) {
        overlay.show(elements, time, selection, draft)
        zoom = Zoom.at(elements, time)
        applyZoom()
    }

    private fun applyZoom() {
        content.pivotX = 0f
        content.pivotY = 0f
        content.scaleX = zoom.scale
        content.scaleY = zoom.scale
        content.translationX = width * (0.5f - zoom.cx * zoom.scale)
        content.translationY = height * (0.5f - zoom.cy * zoom.scale)
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        applyZoom()
    }
}

@Composable
fun PreviewStage(state: EditorState, player: ExoPlayer, modifier: Modifier = Modifier) {
    BoxWithConstraints(modifier, contentAlignment = Alignment.Center) {
        val aspect = state.project.width.toFloat() / state.project.height.coerceAtLeast(1)
        val width = if (maxHeight * aspect < maxWidth) maxHeight * aspect else maxWidth
        val height = width / aspect
        AndroidView(
            factory = { context -> StageView(context).also { player.setVideoTextureView(it.video) } },
            update = { view ->
                val selection = if (state.playing) null else state.selected
                view.show(state.project.elements, state.time, selection, state.draft)
            },
            modifier = Modifier
                .size(width, height)
                .clip(RoundedCornerShape(12.dp))
                .pointerInput(state) {
                    awaitEachGesture {
                        val down = awaitFirstDown()
                        val zoom = Zoom.at(state.project.elements, state.time)
                        fun videoPoint(o: Offset) = Pt(
                            zoom.cx + (o.x / size.width - 0.5f) / zoom.scale,
                            zoom.cy + (o.y / size.height - 0.5f) / zoom.scale
                        )
                        state.touchDown(videoPoint(down.position))
                        var moved = false
                        var last = down.position
                        while (true) {
                            val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                            last = change.position
                            if (!moved && (last - down.position).getDistance() > viewConfiguration.touchSlop) {
                                moved = true
                            }
                            if (!change.pressed) break
                            if (moved) {
                                state.touchMove(videoPoint(last))
                                change.consume()
                            }
                        }
                        state.touchUp(videoPoint(last), moved)
                    }
                }
        )
    }
}
