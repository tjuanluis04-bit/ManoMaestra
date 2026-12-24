package com.manomaestra.studio.engine

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

enum class HandPose { POINT, PRESS }

data class Ripple(val at: Pt, val age: Float, val color: Int)
data class PaintTrace(val path: List<Pt>, val progress: Float, val color: Int, val brush: BrushKind)
data class PaletteState(val anchor: Pt, val selected: Int, val alpha: Float, val chosen: Boolean)

/** Todo lo que hay que dibujar de una mano en un instante concreto. */
data class HandFrame(
    val tip: Pt,
    val pose: HandPose,
    val angle: Float,
    val scale: Float,
    val squash: Float,
    val alpha: Float,
    val sparks: Float,
    val paintColor: Int,
    val holdProgress: Float,
    val trail: List<Pt>,
    val ripples: List<Ripple>,
    val traces: List<PaintTrace>,
    val palette: PaletteState?
)

/**
 * Motor de coreografías: convierte una lista de pasos en una animación.
 * Es una función pura del tiempo, así que la vista previa, las manos en vivo
 * y la exportación producen exactamente lo mismo.
 */
object Choreography {
    const val AUTO_ANGLE = 1000f
    private const val RIPPLE_MS = 650f
    private val rippleColor = 0xFFFFC93C.toInt()

    fun approachMs(a: Pt, b: Pt): Long {
        val d = a.dist(b)
        return if (d < 0.01f) 0L else (220f + d * 620f).toLong().coerceAtMost(950L)
    }

    private fun entry(s: HandStep): Pt = s.path.firstOrNull() ?: s.target
    private fun exit(s: HandStep): Pt = s.path.lastOrNull() ?: s.target

    fun totalMs(el: HandElement): Long {
        var pos = el.from
        var total = 0L
        for (s in el.steps) {
            total += approachMs(pos, entry(s)) + s.ms.coerceAtLeast(1L)
            pos = exit(s)
        }
        return total
    }

    fun endPosition(el: HandElement): Pt = el.steps.lastOrNull()?.let { exit(it) } ?: el.from

    fun angleAt(el: HandElement, p: Pt): Float =
        if (el.angle != AUTO_ANGLE) el.angle else if (p.y > 0.8f) -150f else -24f

    fun frame(el: HandElement, t: Long): HandFrame? {
        if (t < el.startMs || t >= el.endMs) return null
        val local = t - el.startMs
        var pos = el.from
        var angle = angleAt(el, pos)
        var pose = HandPose.POINT
        var squash = 1f
        var sparks = 0f
        var paint = 0
        var hold = -1f
        var trail: List<Pt> = emptyList()
        var palette: PaletteState? = null
        var busy = false
        val ripples = ArrayList<Ripple>()
        val traces = ArrayList<PaintTrace>()
        var cursor = 0L

        fun ripple(at: Pt, instant: Long) {
            val age = (local - instant) / RIPPLE_MS
            if (age >= 0f && age <= 1f) ripples.add(Ripple(at, age, rippleColor))
        }

        for (step in el.steps) {
            if (local < cursor) break
            val from = pos
            val start = entry(step)
            val approach = approachMs(from, start)
            val length = step.ms.coerceAtLeast(1L)
            val actionStart = cursor + approach
            val actionEnd = actionStart + length
            val color = if (step.color != 0) step.color else if (paint != 0) paint else Palette.DEFAULT

            when (step.kind) {
                StepKind.TAP, StepKind.COLOR -> ripple(start, actionStart + length * 35 / 100)
                StepKind.DOUBLE_TAP -> {
                    ripple(start, actionStart + length * 22 / 100)
                    ripple(start, actionStart + length * 62 / 100)
                }
                StepKind.LONG_PRESS -> ripple(start, actionStart + length * 85 / 100)
                else -> Unit
            }
            if (step.kind == StepKind.COLOR && local < actionEnd + 400) {
                val fadeIn = ((local - cursor) / 250f).coerceIn(0f, 1f)
                val fadeOut = ((actionEnd + 400 - local) / 250f).coerceIn(0f, 1f)
                palette = PaletteState(
                    step.target, Palette.indexOf(step.color), min(fadeIn, fadeOut),
                    local >= actionStart + length * 35 / 100
                )
            }

            if (local < actionStart) {
                val p = Ease.inOut((local - cursor).toFloat() / approach)
                pos = arc(from, start, p)
                angle = angleAt(el, from) + (angleAt(el, start) - angleAt(el, from)) * p
                busy = true
            } else if (local < actionEnd) {
                val u = (local - actionStart).toFloat() / length
                pos = start
                angle = angleAt(el, start)
                busy = true
                when (step.kind) {
                    StepKind.MOVE, StepKind.WAIT -> busy = false
                    StepKind.TAP, StepKind.COLOR -> {
                        val k = press(u, 0.35f)
                        if (k > 0.3f) pose = HandPose.PRESS
                        squash = 1f - 0.08f * k
                        sparks = spark(u, 0.3f)
                        if (step.kind == StepKind.COLOR && u >= 0.35f) paint = color
                    }
                    StepKind.DOUBLE_TAP -> {
                        val k = max(press(u, 0.22f), press(u, 0.62f))
                        if (k > 0.3f) pose = HandPose.PRESS
                        squash = 1f - 0.08f * k
                        sparks = max(spark(u, 0.18f), spark(u, 0.58f))
                    }
                    StepKind.LONG_PRESS -> if (u > 0.1f && u < 0.9f) {
                        pose = HandPose.PRESS
                        squash = 0.93f
                        hold = ((u - 0.1f) / 0.72f).coerceIn(0f, 1f)
                    }
                    StepKind.SWIPE -> {
                        val p = Ease.inOut((u - 0.15f) / 0.7f)
                        pos = pointAt(step.path, p, start)
                        if (u > 0.08f && u < 0.92f) {
                            pose = HandPose.PRESS
                            squash = 0.95f
                            trail = slice(step.path, max(0f, p - 0.5f), p)
                        }
                    }
                    StepKind.DRAW -> {
                        val p = ((u - 0.05f) / 0.9f).coerceIn(0f, 1f)
                        pos = pointAt(step.path, p, start)
                        traces.add(PaintTrace(step.path, p, color, step.brush))
                        paint = color
                    }
                }
            } else {
                pos = exit(step)
                angle = angleAt(el, pos)
                if (step.kind == StepKind.DRAW) {
                    traces.add(PaintTrace(step.path, 1f, color, step.brush))
                    paint = color
                }
                if (step.kind == StepKind.COLOR) paint = color
            }
            cursor = actionEnd
        }

        if (!busy) pos = Pt(pos.x, pos.y + 0.0035f * sin(local / 330f))

        var alpha = 1f
        var scale = 1f
        if (el.fade) {
            val enter = (local / 280f).coerceIn(0f, 1f)
            scale = 0.6f + 0.4f * Ease.outBack(enter)
            alpha = min(enter, ((el.endMs - t) / 220f).coerceIn(0f, 1f))
        }
        return HandFrame(pos, pose, angle, scale, squash, alpha, sparks, paint, hold, trail, ripples, traces, palette)
    }

    private fun press(u: Float, center: Float): Float = (1f - abs(u - center) / 0.22f).coerceIn(0f, 1f)

    private fun spark(u: Float, start: Float): Float =
        if (u > start && u < start + 0.45f) ((u - start) / 0.45f).coerceAtLeast(0.01f) else 0f

    /** Desplazamiento en arco, como se mueve una mano de verdad. */
    private fun arc(a: Pt, b: Pt, p: Float): Pt {
        val base = a.lerp(b, p)
        var nx = -(b.y - a.y)
        var ny = b.x - a.x
        val n = hypot(nx, ny)
        if (n < 0.0001f) return base
        if (ny > 0f) {
            nx = -nx
            ny = -ny
        }
        val bulge = sin(p * PI).toFloat() * 0.1f * a.dist(b)
        return Pt(base.x + nx / n * bulge, base.y + ny / n * bulge)
    }

    fun pointAt(path: List<Pt>, p: Float, fallback: Pt): Pt {
        if (path.isEmpty()) return fallback
        var total = 0f
        for (i in 1 until path.size) total += path[i - 1].dist(path[i])
        if (total <= 0f) return path.first()
        var rest = total * p.coerceIn(0f, 1f)
        for (i in 1 until path.size) {
            val d = path[i - 1].dist(path[i])
            if (rest <= d && d > 0f) return path[i - 1].lerp(path[i], rest / d)
            rest -= d
        }
        return path.last()
    }

    private fun slice(path: List<Pt>, from: Float, to: Float): List<Pt> =
        if (path.size < 2) emptyList() else (0..12).map { pointAt(path, from + (to - from) * it / 12f, path.first()) }
}
