package com.manomaestra.studio.engine

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader

/** Mano importada por el usuario: imagen y posición de la yema (0..1). */
class CustomHandImage(val bitmap: Bitmap, val hotX: Float, val hotY: Float)

fun interface CustomHandProvider {
    fun image(styleId: String): CustomHandImage?
}

/** Geometría original de las manos, en una caja de 200 x 240. */
object HandShapes {
    const val BOX_W = 200f
    const val BOX_H = 240f
    val pointTip = Pt(84f, 12f)
    val pressTip = Pt(90f, 38f)

    private const val THUMB = "M 62 200 C 52 184 36 172 22 152 C 6 132 14 112 32 113 C 46 114 54 126 62 138 "
    private const val FINGERS =
        "C 109 80 137 80 139 101 C 143 88 167 90 167 113 C 173 103 192 108 190 131 C 189 163 180 184 166 200 Z"

    const val POINT_PALM = THUMB + "L 62 32 C 62 4 106 4 106 32 L 106 100 " + FINGERS
    const val PRESS_PALM = THUMB + "L 62 74 C 61 48 74 36 92 37 C 113 38 123 56 115 73 C 110 83 106 88 106 100 " + FINGERS
    const val CREASES = "M 106 98 Q 109 113 105 127 M 139 100 Q 140 115 135 129 M 167 112 Q 167 125 161 137 M 62 137 Q 65 154 78 163"
    const val KNUCKLE = "M 83 79 Q 95 85 107 74"
    const val CUFF = "M 60 195 C 90 187 138 187 168 195 C 181 199 181 223 168 228 C 138 240 90 240 60 228 C 47 223 47 199 60 195 Z"
    const val STITCHES = "M 103 156 L 106 175 M 127 155 L 126 175"
}

/** Dibuja una mano con la yema del índice exactamente en el punto pedido. */
class HandPainter {
    companion object {
        @Volatile
        var customProvider: CustomHandProvider? = null
    }

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val pointPalm = PathData.parse(HandShapes.POINT_PALM)
    private val pressPalm = PathData.parse(HandShapes.PRESS_PALM)
    private val creases = PathData.parse(HandShapes.CREASES)
    private val knuckle = PathData.parse(HandShapes.KNUCKLE)
    private val cuff = PathData.parse(HandShapes.CUFF)
    private val stitches = PathData.parse(HandShapes.STITCHES)
    private val pixelCache = HashMap<String, Bitmap>()
    private val rockLight = listOf(
        "M 62 34 L 106 30 L 98 66 L 68 72 Z", "M 62 138 L 106 108 L 112 148 L 76 168 Z",
        "M 108 96 L 138 98 L 140 134 L 112 148 Z", "M 140 134 L 168 108 L 190 128 L 168 150 Z",
        "M 76 168 L 122 190 L 66 200 Z", "M 14 122 L 42 112 L 52 138 L 30 144 Z"
    ).map { PathData.parse(it) }
    private val rockDark = listOf(
        "M 68 72 L 98 66 L 106 108 L 62 122 Z", "M 112 148 L 140 134 L 160 176 L 122 190 Z",
        "M 168 150 L 192 130 L 184 176 L 160 176 Z", "M 30 144 L 52 138 L 76 168 L 54 186 Z"
    ).map { PathData.parse(it) }

    fun draw(
        canvas: Canvas,
        styleId: String,
        pose: HandPose,
        tipX: Float,
        tipY: Float,
        height: Float,
        angle: Float = 0f,
        squash: Float = 1f,
        alpha: Float = 1f,
        paintColor: Int = 0,
        sparks: Float = 0f
    ) {
        if (height <= 1f || alpha <= 0.01f) return
        val custom = if (styleId.startsWith("custom:")) customProvider?.image(styleId) else null
        val style = HandStyles.byId(styleId)
        val s = height / HandShapes.BOX_H
        val tip = if (pose == HandPose.POINT) HandShapes.pointTip else HandShapes.pressTip

        if (custom != null) {
            val k = height / custom.bitmap.height
            canvas.save()
            canvas.translate(tipX, tipY)
            if (angle < -90f || angle > 90f) canvas.rotate(180f)
            canvas.scale(k, k * squash * if (pose == HandPose.PRESS) 0.94f else 1f)
            paint.reset()
            paint.isAntiAlias = true
            paint.isFilterBitmap = true
            paint.alpha = (alpha * 255).toInt()
            canvas.drawBitmap(custom.bitmap, -custom.hotX * custom.bitmap.width, -custom.hotY * custom.bitmap.height, paint)
            canvas.restore()
        }

        canvas.save()
        canvas.translate(tipX, tipY)
        if (custom == null) canvas.rotate(angle)
        canvas.scale(s, s * squash)
        canvas.translate(-tip.x, -tip.y)
        val layered = alpha < 0.999f
        if (layered) canvas.saveLayerAlpha(RectF(-80f, -80f, 280f, 320f), (alpha * 255).toInt())
        if (custom == null) {
            if (style.finish == HandFinish.PIXEL) pixel(canvas, style, pose) else body(canvas, style, pose, true)
        }
        if (sparks > 0f) sparks(canvas, style, tip, sparks)
        if (paintColor != 0) drop(canvas, tip, paintColor)
        if (layered) canvas.restore()
        canvas.restore()
    }

    private fun fill(color: Int, aa: Boolean = true) {
        paint.reset()
        paint.isAntiAlias = aa
        paint.style = Paint.Style.FILL
        paint.color = color
    }

    private fun stroke(color: Int, width: Float, aa: Boolean = true) {
        paint.reset()
        paint.isAntiAlias = aa
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = width
        paint.strokeCap = Paint.Cap.ROUND
        paint.strokeJoin = Paint.Join.ROUND
        paint.color = color
    }

    private fun glow(canvas: Canvas, path: Path, color: Int, width: Float, alpha: Int) {
        stroke(color, width)
        paint.alpha = alpha
        canvas.drawPath(path, paint)
    }

    private fun body(canvas: Canvas, style: HandStyle, pose: HandPose, shadow: Boolean) {
        val aa = shadow
        val palm = if (pose == HandPose.POINT) pointPalm else pressPalm
        if (shadow) {
            fill(0x3A000000)
            canvas.save()
            canvas.translate(8f, 11f)
            canvas.drawPath(palm, paint)
            canvas.drawPath(cuff, paint)
            canvas.restore()
        }
        if (style.finish == HandFinish.NEON) {
            val magenta = 0xFFFF3DF2.toInt()
            for (p in listOf(palm, cuff)) {
                glow(canvas, p, magenta, 30f, 70)
                glow(canvas, p, style.accent, 20f, 120)
            }
        }
        if (style.finish == HandFinish.FANTASY) {
            val gold = 0xFFFFC53D.toInt()
            for (p in listOf(palm, cuff)) {
                glow(canvas, p, gold, 28f, 80)
                glow(canvas, p, gold, 18f, 255)
            }
        }
        part(canvas, palm, style, aa)
        stroke(style.outline, style.stroke * 0.72f, aa)
        canvas.drawPath(creases, paint)
        if (pose == HandPose.PRESS) canvas.drawPath(knuckle, paint)
        part(canvas, cuff, style, aa)
        if (style.stitches) {
            stroke(style.outline, style.stroke * 0.9f, aa)
            canvas.drawPath(stitches, paint)
        }
        if (style.finish == HandFinish.KAWAII) face(canvas, style)
        if (style.finish == HandFinish.GLOSS || style.finish == HandFinish.METAL) shine(canvas, pose)
        if (style.finish == HandFinish.FANTASY) {
            star(canvas, 112f, 150f, 17f, 0xFFFFFFFF.toInt())
            star(canvas, 146f, 172f, 10f, 0xFFFFE27A.toInt())
            star(canvas, 82f, 176f, 9f, 0xFFFFFFFF.toInt())
            star(canvas, 184f, 62f, 13f, 0xFFFFC53D.toInt())
        }
    }

    private fun part(canvas: Canvas, path: Path, style: HandStyle, aa: Boolean) {
        fill(style.shade, aa)
        canvas.drawPath(path, paint)

        canvas.save()
        canvas.clipPath(path)
        canvas.translate(-11f, -9f)
        fill(style.fill, aa)
        if (style.finish == HandFinish.METAL) {
            paint.shader = LinearGradient(
                0f, 0f, 200f, 240f,
                intArrayOf(0xFFF7F9FC.toInt(), 0xFF9CA5B5.toInt(), 0xFFFFFFFF.toInt(), 0xFF7E8797.toInt(), 0xFFD8DDE6.toInt()),
                floatArrayOf(0f, 0.3f, 0.5f, 0.72f, 1f), Shader.TileMode.CLAMP
            )
        } else if (style.fill2 != style.fill) {
            paint.shader = LinearGradient(60f, 10f, 150f, 230f, style.fill, style.fill2, Shader.TileMode.CLAMP)
        }
        canvas.drawPath(path, paint)
        paint.shader = null
        canvas.restore()

        canvas.save()
        canvas.clipPath(path)
        when (style.finish) {
            HandFinish.DOTS -> {
                fill(0xFFFFFFFF.toInt(), aa)
                var row = 0
                var y = 26f
                while (y < 246f) {
                    var x = if (row % 2 == 0) 24f else 43f
                    while (x < 205f) {
                        canvas.drawCircle(x, y, 9f, paint)
                        x += 38f
                    }
                    y += 30f
                    row++
                }
            }
            HandFinish.COMIC -> {
                fill(0x55111118, aa)
                var y = 20f
                var row = 0
                while (y < 240f) {
                    var x = if (row % 2 == 0) 8f else 14f
                    while (x < 200f) {
                        if (x + y > 270f) canvas.drawCircle(x, y, 2.6f, paint)
                        x += 12f
                    }
                    y += 10f
                    row++
                }
            }
            HandFinish.ROCK -> {
                fill(0x66FFFFFF, aa)
                rockLight.forEach { canvas.drawPath(it, paint) }
                fill(0x33000000, aa)
                rockDark.forEach { canvas.drawPath(it, paint) }
                stroke(0x88343128.toInt(), 2.6f, aa)
                rockLight.forEach { canvas.drawPath(it, paint) }
                rockDark.forEach { canvas.drawPath(it, paint) }
            }
            else -> Unit
        }
        canvas.restore()

        val outline = if (style.finish == HandFinish.NEON && path === cuff) 0xFFFF3DF2.toInt() else style.outline
        stroke(outline, style.stroke, aa)
        canvas.drawPath(path, paint)
    }

    private fun face(canvas: Canvas, style: HandStyle) {
        fill(style.outline)
        canvas.drawOval(RectF(97f, 142f, 109f, 160f), paint)
        canvas.drawOval(RectF(133f, 142f, 145f, 160f), paint)
        fill(0xFFFFFFFF.toInt())
        canvas.drawCircle(105f, 147f, 2.6f, paint)
        canvas.drawCircle(141f, 147f, 2.6f, paint)
        fill(0x77FF6F91)
        canvas.drawOval(RectF(80f, 160f, 100f, 172f), paint)
        canvas.drawOval(RectF(142f, 160f, 162f, 172f), paint)
        stroke(style.outline, 4.5f)
        val mouth = Path()
        mouth.moveTo(114f, 163f)
        mouth.quadTo(121f, 173f, 128f, 163f)
        canvas.drawPath(mouth, paint)
    }

    private fun shine(canvas: Canvas, pose: HandPose) {
        val top = if (pose == HandPose.POINT) 18f else 50f
        stroke(0xDDFFFFFF.toInt(), 7f)
        val p = Path()
        p.moveTo(73f, top + 30f)
        p.quadTo(73f, top + 2f, 88f, top)
        p.moveTo(28f, 126f)
        p.quadTo(24f, 134f, 30f, 142f)
        p.moveTo(176f, 124f)
        p.quadTo(181f, 132f, 179f, 144f)
        canvas.drawPath(p, paint)
    }

    private fun star(canvas: Canvas, x: Float, y: Float, r: Float, color: Int) {
        val p = Path()
        val k = r * 0.22f
        p.moveTo(x, y - r)
        p.quadTo(x + k, y - k, x + r, y)
        p.quadTo(x + k, y + k, x, y + r)
        p.quadTo(x - k, y + k, x - r, y)
        p.quadTo(x - k, y - k, x, y - r)
        p.close()
        fill(color)
        canvas.drawPath(p, paint)
    }

    /** Dibuja la mano en baja resolución y la amplía sin suavizado. */
    private fun pixel(canvas: Canvas, style: HandStyle, pose: HandPose) {
        val bitmap = pixelCache.getOrPut(style.id + pose.name) {
            val b = Bitmap.createBitmap(52, 62, Bitmap.Config.ARGB_8888)
            val c = Canvas(b)
            c.scale(0.25f, 0.25f)
            c.translate(4f, 4f)
            body(c, style, pose, false)
            b
        }
        paint.reset()
        paint.isFilterBitmap = false
        canvas.drawBitmap(bitmap, null, RectF(-4f, -4f, 204f, 244f), paint)
    }

    private fun sparks(canvas: Canvas, style: HandStyle, tip: Pt, age: Float) {
        val dirs = floatArrayOf(-0.42f, -0.91f, 0.42f, -0.91f, 0.95f, -0.31f)
        val start = 24f + age * 12f
        val length = 24f * (1f - age * 0.45f)
        val alpha = ((1f - age * age) * 255).toInt().coerceIn(0, 255)
        for (pass in 0..1) {
            stroke(if (pass == 0) 0xFFFFFFFF.toInt() else style.accent, if (pass == 0) 15f else 9f)
            paint.alpha = alpha
            for (i in 0..2) {
                val dx = dirs[i * 2]
                val dy = dirs[i * 2 + 1]
                canvas.drawLine(
                    tip.x + dx * start, tip.y + dy * start,
                    tip.x + dx * (start + length), tip.y + dy * (start + length), paint
                )
            }
        }
    }

    private fun drop(canvas: Canvas, tip: Pt, color: Int) {
        fill(color)
        canvas.drawCircle(tip.x, tip.y + 9f, 16f, paint)
        stroke(0x99000000.toInt(), 3f)
        canvas.drawCircle(tip.x, tip.y + 9f, 16f, paint)
        fill(0xCCFFFFFF.toInt())
        canvas.drawCircle(tip.x - 5f, tip.y + 4f, 4f, paint)
    }
}
