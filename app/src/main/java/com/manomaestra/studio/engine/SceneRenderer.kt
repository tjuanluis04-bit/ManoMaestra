package com.manomaestra.studio.engine

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PathMeasure
import android.graphics.RectF
import android.graphics.Typeface
import java.util.Random
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

data class ZoomState(val scale: Float, val cx: Float, val cy: Float)

object Zoom {
    fun at(elements: List<Element>, t: Long): ZoomState {
        var best: ZoomElement? = null
        for (e in elements) {
            if (e is ZoomElement && t >= e.startMs && t < e.endMs) {
                val current = best
                if (current == null || e.startMs >= current.startMs) best = e
            }
        }
        val z = best ?: return ZoomState(1f, 0.5f, 0.5f)
        val ramp = min(450f, z.durationMs / 3f).coerceAtLeast(1f)
        val k = Ease.inOut(min((t - z.startMs) / ramp, (z.endMs - t) / ramp))
        val scale = max(1f, 1f + (z.scale - 1f) * k)
        val margin = 0.5f / scale
        return ZoomState(scale, z.center.x.coerceIn(margin, 1f - margin), z.center.y.coerceIn(margin, 1f - margin))
    }
}

/**
 * Pinta todos los elementos de un instante. Se usa igual en la vista previa,
 * en la capa flotante y en la exportación: lo que ves es lo que sale.
 * Cada hilo debe usar su propia instancia.
 */
class SceneRenderer {
    companion object {
        @Volatile
        var typeface: Typeface = Typeface.DEFAULT_BOLD
        private const val HAND_PAINT_WIDTH = 20f
        private const val INK = 0xFF15161F.toInt()
        private const val WHITE = 0xFFFFFFFF.toInt()
    }

    val hands = HandPainter()
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val path = Path()
    private val segment = Path()
    private val rect = RectF()
    private val pos = FloatArray(2)
    private val tan = FloatArray(2)

    fun draw(canvas: Canvas, w: Int, h: Int, t: Long, elements: List<Element>) {
        if (w <= 0 || h <= 0) return
        val u = min(w, h) / 1080f
        val active = elements.filter { t >= it.startMs && t < it.endMs }
        spotlights(canvas, w, h, u, t, active)
        for (e in active) {
            if (e is HandElement || e is ZoomElement) continue
            if (e is ShapeElement && e.kind == ShapeKind.SPOTLIGHT) continue
            val fade = fadeOut(e, t)
            val layered = fade < 0.999f
            if (layered) {
                rect.set(0f, 0f, w.toFloat(), h.toFloat())
                canvas.saveLayerAlpha(rect, (fade * 255).toInt())
            }
            when (e) {
                is ShapeElement -> shape(canvas, w, h, u, t, e)
                is StrokeElement -> brush(
                    canvas, w, h, u, e.points, if (e.animate) reveal(e, t, 900f) else 1f,
                    e.color, e.width, e.brush, e.id.hashCode()
                )
                is ArrowElement -> arrow(canvas, w, h, u, t, e)
                is EffectElement -> effect(canvas, w, h, u, t, e)
                is BadgeElement -> badge(canvas, w, h, u, t, e)
                is TextElement -> text(canvas, w, h, u, t, e)
                is HandElement, is ZoomElement -> Unit
            }
            if (layered) canvas.restore()
        }
        for (e in active) if (e is HandElement) hand(canvas, w, h, u, t, e)
    }

    private fun fadeOut(e: Element, t: Long): Float = ((e.endMs - t) / 250f).coerceIn(0f, 1f)

    private fun reveal(e: Element, t: Long, ms: Float): Float {
        val d = min(ms, e.durationMs / 2f).coerceAtLeast(1f)
        return Ease.inOut((t - e.startMs) / d)
    }

    private fun pop(e: Element, t: Long): Float = 0.4f + 0.6f * Ease.outBack((t - e.startMs) / 320f)

    private fun fill(color: Int) {
        paint.reset()
        paint.isAntiAlias = true
        paint.style = Paint.Style.FILL
        paint.color = color
    }

    private fun stroke(color: Int, width: Float) {
        paint.reset()
        paint.isAntiAlias = true
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = width
        paint.strokeCap = Paint.Cap.ROUND
        paint.strokeJoin = Paint.Join.ROUND
        paint.color = color
    }

    private fun isLight(color: Int): Boolean =
        (Color.red(color) * 299 + Color.green(color) * 587 + Color.blue(color) * 114) / 1000 > 165

    private fun bounds(a: Pt, b: Pt, w: Int, h: Int) {
        rect.set(min(a.x, b.x) * w, min(a.y, b.y) * h, max(a.x, b.x) * w, max(a.y, b.y) * h)
    }

    private fun spotlights(canvas: Canvas, w: Int, h: Int, u: Float, t: Long, active: List<Element>) {
        val lights = active.filterIsInstance<ShapeElement>().filter { it.kind == ShapeKind.SPOTLIGHT }
        if (lights.isEmpty()) return
        var alpha = 0f
        path.reset()
        path.fillType = Path.FillType.EVEN_ODD
        path.addRect(0f, 0f, w.toFloat(), h.toFloat(), Path.Direction.CW)
        for (e in lights) {
            alpha = max(alpha, min(((t - e.startMs) / 300f).coerceIn(0f, 1f), fadeOut(e, t)))
            bounds(e.a, e.b, w, h)
            val r = min(rect.width(), rect.height()) / 2f
            path.addRoundRect(rect, r, r, Path.Direction.CW)
        }
        fill(Color.argb((alpha * 175).toInt(), 8, 9, 20))
        canvas.drawPath(path, paint)
        path.fillType = Path.FillType.WINDING
        for (e in lights) {
            bounds(e.a, e.b, w, h)
            val r = min(rect.width(), rect.height()) / 2f
            stroke(WHITE, 5f * u)
            paint.alpha = (alpha * 220).toInt()
            canvas.drawRoundRect(rect, r, r, paint)
        }
    }

    private fun halo(canvas: Canvas, shape: Path, color: Int, width: Float, u: Float) {
        stroke(if (isLight(color)) 0x88000000.toInt() else 0xCCFFFFFF.toInt(), width + 9f * u)
        canvas.drawPath(shape, paint)
        stroke(color, width)
        canvas.drawPath(shape, paint)
    }

    private fun shape(canvas: Canvas, w: Int, h: Int, u: Float, t: Long, e: ShapeElement) {
        bounds(e.a, e.b, w, h)
        val p = if (e.animate) reveal(e, t, 600f) else 1f
        if (e.kind == ShapeKind.FILL) {
            fill(e.color)
            paint.alpha = 100
            val right = rect.left + rect.width() * p
            canvas.drawRoundRect(RectF(rect.left, rect.top, right, rect.bottom), 16f * u, 16f * u, paint)
            return
        }
        path.reset()
        if (e.kind == ShapeKind.OVAL) path.addOval(rect, Path.Direction.CW)
        else path.addRoundRect(rect, 28f * u, 28f * u, Path.Direction.CW)
        segment.reset()
        val measure = PathMeasure(path, false)
        measure.getSegment(0f, measure.length * p, segment, true)
        halo(canvas, segment, e.color, e.width * u, u)
    }

    private fun arrow(canvas: Canvas, w: Int, h: Int, u: Float, t: Long, e: ArrowElement) {
        val ax = e.a.x * w
        val ay = e.a.y * h
        val bx = e.b.x * w
        val by = e.b.y * h
        val dx = bx - ax
        val dy = by - ay
        if (hypot(dx, dy) < 4f) return
        path.reset()
        path.moveTo(ax, ay)
        if (e.curved) path.quadTo((ax + bx) / 2f + dy * 0.18f, (ay + by) / 2f - dx * 0.18f, bx, by)
        else path.lineTo(bx, by)
        val p = if (e.animate) reveal(e, t, 650f) else 1f
        val measure = PathMeasure(path, false)
        val end = measure.length * p
        if (end < 2f || !measure.getPosTan(end, pos, tan)) return
        val size = e.width * u * 2.4f + 18f * u
        segment.reset()
        measure.getSegment(0f, max(0f, end - size * 0.5f), segment, true)
        halo(canvas, segment, e.color, e.width * u, u)

        val tx = tan[0]
        val ty = tan[1]
        val head = Path()
        head.moveTo(pos[0] + tx * size * 0.35f, pos[1] + ty * size * 0.35f)
        head.lineTo(pos[0] - tx * size * 0.75f - ty * size * 0.62f, pos[1] - ty * size * 0.75f + tx * size * 0.62f)
        head.lineTo(pos[0] - tx * size * 0.75f + ty * size * 0.62f, pos[1] - ty * size * 0.75f - tx * size * 0.62f)
        head.close()
        stroke(if (isLight(e.color)) 0x88000000.toInt() else 0xCCFFFFFF.toInt(), 9f * u)
        canvas.drawPath(head, paint)
        fill(e.color)
        canvas.drawPath(head, paint)
    }

    private fun brush(
        canvas: Canvas, w: Int, h: Int, u: Float, points: List<Pt>, progress: Float,
        color: Int, width: Float, kind: BrushKind, seed: Int
    ) {
        if (points.isEmpty() || progress <= 0f) return
        path.reset()
        path.moveTo(points[0].x * w, points[0].y * h)
        if (points.size == 1) {
            path.lineTo(points[0].x * w + 0.5f, points[0].y * h)
        } else {
            for (i in 1 until points.size - 1) {
                val mx = (points[i].x + points[i + 1].x) / 2f * w
                val my = (points[i].y + points[i + 1].y) / 2f * h
                path.quadTo(points[i].x * w, points[i].y * h, mx, my)
            }
            val last = points[points.size - 1]
            path.lineTo(last.x * w, last.y * h)
        }
        val measure = PathMeasure(path, false)
        var shown = path
        if (progress < 1f) {
            segment.reset()
            measure.getSegment(0f, measure.length * progress, segment, true)
            shown = segment
        }
        val s = width * u
        when (kind) {
            BrushKind.MARKER -> line(canvas, shown, color, s, 255)
            BrushKind.HIGHLIGHT -> line(canvas, shown, color, s * 2.6f, 105)
            BrushKind.NEON -> {
                line(canvas, shown, color, s * 3.2f, 45)
                line(canvas, shown, color, s * 2.0f, 105)
                line(canvas, shown, color, s * 1.15f, 255)
                line(canvas, shown, WHITE, s * 0.4f, 235)
            }
            BrushKind.SPRAY -> {
                val random = Random(seed.toLong())
                val total = measure.length * progress
                val step = max(3f, 6f * u)
                var d = 0f
                fill(color)
                paint.alpha = 210
                while (d <= total) {
                    if (measure.getPosTan(d, pos, null)) {
                        repeat(7) {
                            val a = random.nextFloat() * 2f * PI.toFloat()
                            val r = sqrt(random.nextFloat()) * s * 1.5f
                            canvas.drawCircle(pos[0] + cos(a) * r, pos[1] + sin(a) * r, (1.5f + random.nextFloat() * 2.2f) * u, paint)
                        }
                    }
                    d += step
                }
            }
        }
    }

    private fun line(canvas: Canvas, shape: Path, color: Int, width: Float, alpha: Int) {
        stroke(color, width)
        paint.alpha = alpha
        canvas.drawPath(shape, paint)
    }

    private fun ripple(canvas: Canvas, x: Float, y: Float, u: Float, age: Float, color: Int) {
        val r = (24f + 92f * age) * u
        val a = (1f - age).coerceIn(0f, 1f)
        fill(color)
        paint.alpha = (a * 80).toInt()
        canvas.drawCircle(x, y, r, paint)
        stroke(WHITE, 13f * u)
        paint.alpha = (a * 220).toInt()
        canvas.drawCircle(x, y, r, paint)
        stroke(color, 7f * u)
        paint.alpha = (a * 255).toInt()
        canvas.drawCircle(x, y, r, paint)
    }

    private fun star(canvas: Canvas, x: Float, y: Float, r: Float, color: Int) {
        val star = Path()
        val k = r * 0.22f
        star.moveTo(x, y - r)
        star.quadTo(x + k, y - k, x + r, y)
        star.quadTo(x + k, y + k, x, y + r)
        star.quadTo(x - k, y + k, x - r, y)
        star.quadTo(x - k, y - k, x, y - r)
        star.close()
        fill(color)
        canvas.drawPath(star, paint)
    }

    private fun effect(canvas: Canvas, w: Int, h: Int, u: Float, t: Long, e: EffectElement) {
        val x = e.pos.x * w
        val y = e.pos.y * h
        val s = u * e.size
        val age = t - e.startMs
        when (e.kind) {
            EffectKind.RIPPLE -> {
                ripple(canvas, x, y, s, (age % 1000L) / 1000f, e.color)
                ripple(canvas, x, y, s, ((age + 500L) % 1000L) / 1000f, e.color)
            }
            EffectKind.BURST -> {
                val k = (age % 800L) / 800f
                val r0 = (36f + 70f * k) * s
                val r1 = r0 + 46f * s * (1f - k)
                for (pass in 0..1) {
                    stroke(if (pass == 0) WHITE else e.color, (if (pass == 0) 18f else 10f) * s)
                    paint.alpha = ((1f - k * k) * 255).toInt()
                    for (i in 0 until 10) {
                        val a = i * PI.toFloat() / 5f
                        canvas.drawLine(x + cos(a) * r0, y + sin(a) * r0, x + cos(a) * r1, y + sin(a) * r1, paint)
                    }
                }
            }
            EffectKind.SPARKLE -> {
                val random = Random(e.id.hashCode().toLong())
                repeat(10) {
                    val dx = (random.nextFloat() - 0.5f) * 280f * s
                    val dy = (random.nextFloat() - 0.5f) * 280f * s
                    val size = (12f + random.nextFloat() * 22f) * s
                    val twinkle = abs(sin(age / 240f + random.nextFloat() * 6f))
                    star(canvas, x + dx, y + dy, size * twinkle * 1.15f, WHITE)
                    star(canvas, x + dx, y + dy, size * twinkle * 0.8f, e.color)
                }
            }
            EffectKind.CONFETTI -> {
                val sec = age / 1000f
                val alpha = (1f - (sec - 1.3f) / 0.8f).coerceIn(0f, 1f)
                if (alpha <= 0f) return
                val random = Random(e.id.hashCode().toLong())
                repeat(70) {
                    val a = random.nextFloat() * 2f * PI.toFloat()
                    val speed = 180f + random.nextFloat() * 520f
                    val px = x + cos(a) * speed * s * sec * 0.75f
                    val py = y + (sin(a) * speed - 320f) * s * sec + 520f * s * sec * sec
                    fill(Palette.colors[random.nextInt(7)])
                    paint.alpha = (alpha * 255).toInt()
                    canvas.save()
                    canvas.rotate(random.nextFloat() * 360f + sec * 420f, px, py)
                    canvas.drawRect(px - 7f * s, py - 12f * s, px + 7f * s, py + 12f * s, paint)
                    canvas.restore()
                }
            }
        }
    }

    private fun badge(canvas: Canvas, w: Int, h: Int, u: Float, t: Long, e: BadgeElement) {
        val x = e.pos.x * w
        val y = e.pos.y * h
        val r = 50f * u * e.size * pop(e, t)
        fill(0x55000000)
        canvas.drawCircle(x + 3f * u, y + 7f * u, r + 4f * u, paint)
        fill(e.color)
        canvas.drawCircle(x, y, r, paint)
        stroke(WHITE, 8f * u * e.size)
        canvas.drawCircle(x, y, r, paint)
        fill(if (isLight(e.color)) INK else WHITE)
        paint.typeface = typeface
        paint.textSize = r * 1.15f
        paint.textAlign = Paint.Align.CENTER
        canvas.drawText(e.number.toString(), x, y - (paint.ascent() + paint.descent()) / 2f, paint)
    }

    private fun wrap(text: String, maxWidth: Float): List<String> {
        val out = ArrayList<String>()
        for (paragraph in text.split('\n')) {
            var line = ""
            for (word in paragraph.split(' ')) {
                val candidate = if (line.isEmpty()) word else "$line $word"
                if (line.isNotEmpty() && paint.measureText(candidate) > maxWidth) {
                    out.add(line)
                    line = word
                } else {
                    line = candidate
                }
            }
            out.add(line)
        }
        return out
    }

    private fun text(canvas: Canvas, w: Int, h: Int, u: Float, t: Long, e: TextElement) {
        val base = when (e.kind) {
            TextKind.TITLE -> 72f
            TextKind.BUBBLE -> 46f
            TextKind.CAPTION -> 42f
            TextKind.NOTE -> 44f
        } * u * e.size
        paint.reset()
        paint.isAntiAlias = true
        paint.typeface = typeface
        paint.textSize = base
        val lines = wrap(e.text, w * 0.76f)
        var textWidth = 0f
        for (line in lines) textWidth = max(textWidth, paint.measureText(line))
        val lineHeight = base * 1.3f
        val padX = base * 0.7f
        val padY = base * 0.36f
        val boxW = textWidth + padX * 2f
        val boxH = lines.size * lineHeight + padY * 2f
        val anchorX = e.pos.x * w
        val anchorY = e.pos.y * h
        val margin = 12f * u
        val cx = if (boxW + margin * 2f < w) anchorX.coerceIn(boxW / 2f + margin, w - boxW / 2f - margin) else w / 2f
        var top = anchorY - boxH / 2f
        var above = true
        if (e.kind == TextKind.BUBBLE) {
            top = anchorY - 30f * u - boxH
            if (top < margin) {
                top = anchorY + 30f * u
                above = false
            }
        }
        val box = RectF(cx - boxW / 2f, top, cx + boxW / 2f, top + boxH)
        val radius = min(base * 0.55f, boxH / 2f)
        val scale = pop(e, t)

        canvas.save()
        canvas.scale(scale, scale, anchorX, anchorY)
        if (e.kind == TextKind.NOTE) canvas.rotate(-3f, cx, box.centerY())

        fill(0x44000000)
        canvas.drawRoundRect(RectF(box.left, box.top + 9f * u, box.right, box.bottom + 9f * u), radius, radius, paint)
        var ink = WHITE
        when (e.kind) {
            TextKind.BUBBLE -> {
                val pointer = Path()
                val px = anchorX.coerceIn(box.left + radius + 20f * u, max(box.left + radius + 20f * u, box.right - radius - 20f * u))
                val edge = if (above) box.bottom else box.top
                pointer.moveTo(px - 20f * u, edge)
                pointer.lineTo(anchorX, anchorY)
                pointer.lineTo(px + 20f * u, edge)
                pointer.close()
                stroke(e.color, 12f * u)
                canvas.drawPath(pointer, paint)
                canvas.drawRoundRect(box, radius, radius, paint)
                fill(WHITE)
                canvas.drawRoundRect(box, radius, radius, paint)
                canvas.drawPath(pointer, paint)
                ink = INK
            }
            TextKind.TITLE -> {
                fill(e.color)
                canvas.drawRoundRect(box, radius, radius, paint)
                ink = if (isLight(e.color)) INK else WHITE
            }
            TextKind.CAPTION -> {
                fill(0xD60C0D16.toInt())
                canvas.drawRoundRect(box, radius, radius, paint)
                ink = WHITE
            }
            TextKind.NOTE -> {
                val paper = if (e.color == WHITE || e.color == INK) 0xFFFFE066.toInt() else e.color
                fill(paper)
                canvas.drawRoundRect(box, 8f * u, 8f * u, paint)
                ink = if (isLight(paper)) INK else WHITE
            }
        }
        fill(ink)
        paint.typeface = typeface
        paint.textSize = base
        paint.textAlign = Paint.Align.CENTER
        lines.forEachIndexed { i, line ->
            val middle = box.top + padY + lineHeight * i + lineHeight / 2f
            canvas.drawText(line, cx, middle - (paint.ascent() + paint.descent()) / 2f, paint)
        }
        canvas.restore()
    }

    private fun hand(canvas: Canvas, w: Int, h: Int, u: Float, t: Long, e: HandElement) {
        val f = Choreography.frame(e, t) ?: return
        for (trace in f.traces) {
            brush(canvas, w, h, u, trace.path, trace.progress, trace.color, HAND_PAINT_WIDTH, trace.brush, 7)
        }
        if (f.trail.size > 1) {
            for (i in 1 until f.trail.size) {
                val a = f.trail[i - 1]
                val b = f.trail[i]
                stroke(WHITE, (8f + i * 2.6f) * u)
                paint.alpha = i * 17
                canvas.drawLine(a.x * w, a.y * h, b.x * w, b.y * h, paint)
            }
        }
        f.palette?.let { palette(canvas, w, h, u, it) }
        for (r in f.ripples) ripple(canvas, r.at.x * w, r.at.y * h, u, r.age, r.color)
        val x = f.tip.x * w
        val y = f.tip.y * h
        if (f.holdProgress >= 0f) {
            val ring = RectF(x - 58f * u, y - 58f * u, x + 58f * u, y + 58f * u)
            stroke(0x88000000.toInt(), 14f * u)
            canvas.drawArc(ring, 0f, 360f, false, paint)
            stroke(0xFF3EE0B5.toInt(), 10f * u)
            canvas.drawArc(ring, -90f, 360f * f.holdProgress, false, paint)
        }
        hands.draw(
            canvas, e.styleId, f.pose, x, y, e.size * min(w, h) * f.scale,
            f.angle, f.squash, f.alpha, f.paintColor, f.sparks
        )
    }

    private fun palette(canvas: Canvas, w: Int, h: Int, u: Float, p: PaletteState) {
        val step = Palette.spacingPx(w, h)
        val y = p.anchor.y * h
        val left = p.anchor.x * w - p.selected * step
        val alpha = p.alpha.coerceIn(0f, 1f)
        val panel = RectF(left - step * 0.7f, y - step * 0.72f, left + step * (Palette.colors.size - 1) + step * 0.7f, y + step * 0.72f)
        fill(0xFF1C1E2E.toInt())
        paint.alpha = (alpha * 240).toInt()
        canvas.drawRoundRect(panel, step * 0.72f, step * 0.72f, paint)
        val r = step * 0.38f
        Palette.colors.forEachIndexed { i, color ->
            val x = left + i * step
            fill(color)
            paint.alpha = (alpha * 255).toInt()
            canvas.drawCircle(x, y, r, paint)
            stroke(WHITE, 3f * u)
            paint.alpha = (alpha * 160).toInt()
            canvas.drawCircle(x, y, r, paint)
            if (p.chosen && i == p.selected) {
                stroke(WHITE, 7f * u)
                paint.alpha = (alpha * 255).toInt()
                canvas.drawCircle(x, y, r + 10f * u, paint)
            }
        }
    }
}
