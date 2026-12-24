package com.manomaestra.studio.engine

import android.graphics.Path
import kotlin.math.hypot

/** Punto normalizado (0..1) respecto al fotograma del video. */
data class Pt(val x: Float, val y: Float) {
    operator fun plus(o: Pt) = Pt(x + o.x, y + o.y)
    operator fun minus(o: Pt) = Pt(x - o.x, y - o.y)
    fun dist(o: Pt): Float = hypot(x - o.x, y - o.y)
    fun lerp(o: Pt, t: Float) = Pt(x + (o.x - x) * t, y + (o.y - y) * t)
    fun clamped() = Pt(x.coerceIn(0f, 1f), y.coerceIn(0f, 1f))
}

object Ease {
    fun inOut(t: Float): Float {
        val p = t.coerceIn(0f, 1f)
        if (p < 0.5f) return 4f * p * p * p
        val q = -2f * p + 2f
        return 1f - q * q * q / 2f
    }

    fun outBack(t: Float): Float {
        val q = t.coerceIn(0f, 1f) - 1f
        return 1f + 2.70158f * q * q * q + 1.70158f * q * q
    }
}

/** Lector mínimo de rutas estilo SVG: M, L, Q, C y Z con coordenadas absolutas. */
object PathData {
    private val token = Regex("[MLQCZ]|-?\\d*\\.?\\d+")

    fun parse(d: String): Path {
        val path = Path()
        val t = token.findAll(d).map { it.value }.toList()
        var i = 0
        var cmd = 'M'
        fun n(): Float = t[i++].toFloat()
        while (i < t.size) {
            if (t[i][0].isLetter()) {
                cmd = t[i][0]
                i++
            }
            when (cmd) {
                'M' -> {
                    path.moveTo(n(), n())
                    cmd = 'L'
                }
                'L' -> path.lineTo(n(), n())
                'Q' -> path.quadTo(n(), n(), n(), n())
                'C' -> path.cubicTo(n(), n(), n(), n(), n(), n())
                else -> path.close()
            }
        }
        return path
    }
}
