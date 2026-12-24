package com.manomaestra.studio.record

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import com.manomaestra.studio.R
import com.manomaestra.studio.engine.ArrowElement
import com.manomaestra.studio.engine.BadgeElement
import com.manomaestra.studio.engine.BrushKind
import com.manomaestra.studio.engine.Choreography
import com.manomaestra.studio.engine.Element
import com.manomaestra.studio.engine.HandElement
import com.manomaestra.studio.engine.HandPose
import com.manomaestra.studio.engine.HandStep
import com.manomaestra.studio.engine.Palette
import com.manomaestra.studio.engine.Pt
import com.manomaestra.studio.engine.SceneRenderer
import com.manomaestra.studio.engine.ShapeElement
import com.manomaestra.studio.engine.ShapeKind
import com.manomaestra.studio.engine.StepKind
import com.manomaestra.studio.engine.StrokeElement
import com.manomaestra.studio.engine.newId
import kotlin.math.hypot
import kotlin.math.min

enum class LiveTool(val label: String, val icon: Int) {
    HAND("Mano", R.drawable.ic_hand),
    PAINT("Pintar", R.drawable.ic_brush),
    ARROW("Flecha", R.drawable.ic_arrow),
    HIGHLIGHT("Resaltar", R.drawable.ic_highlight),
    NUMBER("Número", R.drawable.ic_number),
    SEQUENCE("Secuencia", R.drawable.ic_sequence)
}

/** Capa transparente a pantalla completa donde viven la mano y los dibujos en vivo. */
@SuppressLint("ViewConstructor", "ClickableViewAccessibility")
class LiveStage(context: Context, private var styleId: String, private val frameMs: Long) : View(context) {
    private companion object {
        const val FOREVER = Long.MAX_VALUE / 4
        const val LONG_PRESS_MS = 480L
        const val HAND_SIZE = 0.25f
    }

    private val renderer = SceneRenderer()
    private val born = SystemClock.uptimeMillis()
    private val slop = ViewConfiguration.get(context).scaledTouchSlop
    private val ink = Paint(Paint.ANTI_ALIAS_FLAG)
    private val marks = ArrayList<Element>()
    private val sequence = ArrayList<Pt>()
    private val points = ArrayList<Pt>()
    private var hand = newHand(Pt(0.74f, 0.7f), 0L, true)
    private var handVisible = true
    private var badges = 0
    private var color = Palette.DEFAULT
    private var countdownEnd = 0L

    private var downX = 0f
    private var downY = 0f
    private var start = Pt(0f, 0f)
    private var dragging = false
    private var longPressed = false
    private var follow: Pt? = null
    private var draft: Element? = null

    var tool: LiveTool = LiveTool.HAND
        set(value) {
            field = value
            sequence.clear()
            invalidate()
        }

    private val tick = Runnable { invalidate() }

    private val longPress = Runnable {
        longPressed = true
        act(HandStep(StepKind.LONG_PRESS, start))
    }

    private fun now(): Long = SystemClock.uptimeMillis() - born

    private fun newHand(from: Pt, at: Long, fade: Boolean): HandElement =
        HandElement("live", at, FOREVER, styleId, HAND_SIZE, from, emptyList(), fade = fade)

    /** Añade un movimiento a la mano; si estaba quieta, empieza ahora mismo. */
    private fun act(step: HandStep) {
        val t = now()
        var current = hand
        if (current.steps.size >= 24 && t >= current.startMs + Choreography.totalMs(current)) {
            current = newHand(Choreography.endPosition(current), t, false)
        }
        val idle = t - (current.startMs + Choreography.totalMs(current))
        val steps = ArrayList(current.steps)
        if (idle > 0L) steps.add(HandStep(StepKind.WAIT, Choreography.endPosition(current), ms = idle))
        steps.add(step)
        hand = current.copy(steps = steps)
        handVisible = true
        invalidate()
    }

    /** Deja la mano quieta en [p], sin repetir la animación de entrada. */
    private fun park(p: Pt) {
        hand = newHand(p, now(), false)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (countdownEnd > 0L || width == 0 || height == 0) return true
        val p = Pt(event.x / width, event.y / height)
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = event.x
                downY = event.y
                start = p
                dragging = false
                longPressed = false
                draft = null
                points.clear()
                points.add(p)
                if (tool == LiveTool.HAND) postDelayed(longPress, LONG_PRESS_MS)
                if (tool == LiveTool.PAINT) {
                    follow = p
                    replaceDraft(stroke())
                }
            }
            MotionEvent.ACTION_MOVE -> {
                if (!dragging && hypot(event.x - downX, event.y - downY) > slop) {
                    dragging = true
                    removeCallbacks(longPress)
                }
                if (dragging && !longPressed) drag(p)
            }
            MotionEvent.ACTION_UP -> {
                removeCallbacks(longPress)
                release(p)
            }
            MotionEvent.ACTION_CANCEL -> {
                removeCallbacks(longPress)
                draft?.let { marks.remove(it) }
                draft = null
                follow = null
            }
        }
        invalidate()
        return true
    }

    private fun drag(p: Pt) {
        when (tool) {
            LiveTool.HAND -> follow = p
            LiveTool.PAINT -> {
                if (points.last().dist(p) > 0.003f) points.add(p)
                follow = p
                replaceDraft(stroke())
            }
            LiveTool.ARROW -> replaceDraft(
                ArrowElement(draft?.id ?: newId(), now(), FOREVER, start, p, color, 14f, animate = false)
            )
            LiveTool.HIGHLIGHT -> replaceDraft(
                ShapeElement(draft?.id ?: newId(), now(), FOREVER, ShapeKind.FILL, start, p, color, animate = false)
            )
            LiveTool.NUMBER, LiveTool.SEQUENCE -> Unit
        }
    }

    private fun release(p: Pt) {
        when (tool) {
            LiveTool.HAND -> when {
                longPressed -> Unit
                dragging -> park(p)
                else -> act(HandStep(StepKind.TAP, p))
            }
            LiveTool.PAINT -> park(p)
            LiveTool.ARROW -> if (start.dist(p) < 0.04f) {
                draft?.let { marks.remove(it) }
            }
            LiveTool.HIGHLIGHT -> if (!dragging) {
                val rx = 0.09f
                val ry = rx * width / height
                marks.add(
                    ShapeElement(
                        newId(), now(), FOREVER, ShapeKind.OVAL,
                        Pt(p.x - rx, p.y - ry), Pt(p.x + rx, p.y + ry), color
                    )
                )
            }
            LiveTool.NUMBER -> {
                badges++
                marks.add(BadgeElement(newId(), now(), FOREVER, p, badges, color))
            }
            LiveTool.SEQUENCE -> sequence.add(p)
        }
        draft = null
        follow = null
    }

    private fun stroke(): StrokeElement = StrokeElement(
        draft?.id ?: newId(), now(), FOREVER, points.toList(), color, 16f, BrushKind.MARKER, animate = false
    )

    private fun replaceDraft(next: Element) {
        val index = draft?.let { marks.indexOf(it) } ?: -1
        if (index >= 0) marks[index] = next else marks.add(next)
        draft = next
    }

    fun playSequence() {
        val targets = sequence.toList()
        sequence.clear()
        targets.forEach { act(HandStep(StepKind.TAP, it)) }
        invalidate()
    }

    /** La mano abre la paleta y toca el color elegido. */
    fun pickColor(index: Int) {
        color = Palette.colors[index]
        if (handVisible && width > 0 && height > 0) {
            act(HandStep(StepKind.COLOR, Palette.target(Pt(0.5f, 0.84f), index, width, height), color = color))
        }
    }

    fun undo() {
        if (sequence.isNotEmpty()) {
            sequence.removeAt(sequence.lastIndex)
        } else if (marks.isNotEmpty()) {
            val removed = marks.removeAt(marks.lastIndex)
            if (removed is BadgeElement) badges--
        }
        invalidate()
    }

    fun clear() {
        marks.clear()
        sequence.clear()
        badges = 0
        invalidate()
    }

    fun setStyle(id: String) {
        styleId = id
        hand = hand.copy(styleId = id)
        handVisible = true
        invalidate()
    }

    fun toggleHand() {
        handVisible = !handVisible
        if (handVisible) hand = newHand(Choreography.endPosition(hand), now(), true)
        invalidate()
    }

    fun startCountdown(done: () -> Unit) {
        countdownEnd = SystemClock.uptimeMillis() + 3000L
        invalidate()
        postDelayed({
            countdownEnd = 0L
            invalidate()
            // Un instante para que el número desaparezca antes de grabar.
            postDelayed({ done() }, 150L)
        }, 3000L)
    }

    override fun onDraw(canvas: Canvas) {
        val t = now()
        renderer.draw(canvas, width, height, t, marks)
        drawSequence(canvas)
        if (handVisible) {
            val finger = follow
            if (finger == null) {
                renderer.draw(canvas, width, height, t, listOf(hand))
            } else {
                renderer.hands.draw(
                    canvas, styleId, HandPose.PRESS, finger.x * width, finger.y * height,
                    HAND_SIZE * min(width, height), Choreography.angleAt(hand, finger),
                    0.95f, 1f, if (tool == LiveTool.PAINT) color else 0
                )
            }
        }
        if (countdownEnd > 0L) drawCountdown(canvas)
        // Redibuja al ritmo del video: así una pantalla quieta no produce un video a saltos.
        removeCallbacks(tick)
        postDelayed(tick, (frameMs - 8L).coerceAtLeast(1L))
    }

    private fun drawSequence(canvas: Canvas) {
        val unit = min(width, height) / 1080f
        sequence.forEachIndexed { i, p ->
            val x = p.x * width
            val y = p.y * height
            ink.style = Paint.Style.FILL
            ink.color = 0xB39B8CFF.toInt()
            canvas.drawCircle(x, y, 34f * unit, ink)
            label(canvas, (i + 1).toString(), x, y, 38f * unit)
        }
    }

    private fun drawCountdown(canvas: Canvas) {
        val left = (countdownEnd - SystemClock.uptimeMillis()).coerceAtLeast(0L)
        val number = (left / 1000L + 1L).coerceIn(1L, 3L)
        val unit = min(width, height) / 1080f
        ink.style = Paint.Style.FILL
        ink.color = 0xD90E0F19.toInt()
        canvas.drawCircle(width / 2f, height / 2f, 170f * unit, ink)
        label(canvas, number.toString(), width / 2f, height / 2f, 190f * unit)
    }

    private fun label(canvas: Canvas, text: String, x: Float, y: Float, size: Float) {
        ink.color = 0xFFFFFFFF.toInt()
        ink.textAlign = Paint.Align.CENTER
        ink.textSize = size
        ink.typeface = SceneRenderer.typeface
        canvas.drawText(text, x, y - (ink.ascent() + ink.descent()) / 2f, ink)
    }
}
