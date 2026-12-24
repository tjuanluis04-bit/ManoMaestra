package com.manomaestra.studio.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.net.Uri
import com.manomaestra.studio.engine.CustomHandImage
import com.manomaestra.studio.engine.CustomHandProvider
import com.manomaestra.studio.engine.HandPainter
import com.manomaestra.studio.engine.newId
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.max

data class CustomHand(val id: String, val name: String, val file: String, val hotX: Float, val hotY: Float)

/** Manos que el usuario importa desde sus propias imágenes. */
object CustomHands : CustomHandProvider {
    private var folder: File? = null
    private val cache = ConcurrentHashMap<String, CustomHandImage>()

    @Volatile
    private var hands: List<CustomHand> = emptyList()

    fun init(context: Context) {
        val dir = File(context.filesDir, "hands").apply { mkdirs() }
        folder = dir
        hands = readIndex(File(dir, "index.json"))
        HandPainter.customProvider = this
    }

    fun list(): List<CustomHand> = hands

    override fun image(styleId: String): CustomHandImage? {
        cache[styleId]?.let { return it }
        val dir = folder ?: return null
        val hand = hands.firstOrNull { it.id == styleId } ?: return null
        val bitmap = BitmapFactory.decodeFile(File(dir, hand.file).absolutePath) ?: return null
        val image = CustomHandImage(bitmap, hand.hotX, hand.hotY)
        cache[styleId] = image
        return image
    }

    fun add(bitmap: Bitmap, hotX: Float, hotY: Float) {
        val dir = folder ?: return
        val key = newId()
        val file = "$key.png"
        File(dir, file).outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        hands = hands + CustomHand("custom:$key", "Mi mano ${hands.size + 1}", file, hotX, hotY)
        writeIndex()
    }

    fun delete(id: String) {
        val dir = folder ?: return
        hands.firstOrNull { it.id == id }?.let { File(dir, it.file).delete() }
        hands = hands.filterNot { it.id == id }
        cache.remove(id)
        writeIndex()
    }

    private fun writeIndex() {
        val dir = folder ?: return
        val array = JSONArray()
        hands.forEach {
            array.put(
                JSONObject().put("id", it.id).put("name", it.name).put("file", it.file)
                    .put("x", it.hotX.toDouble()).put("y", it.hotY.toDouble())
            )
        }
        File(dir, "index.json").writeText(array.toString())
    }

    private fun readIndex(file: File): List<CustomHand> = runCatching {
        val array = JSONArray(file.readText())
        (0 until array.length()).map {
            val o = array.getJSONObject(it)
            CustomHand(o.getString("id"), o.getString("name"), o.getString("file"), o.getDouble("x").toFloat(), o.getDouble("y").toFloat())
        }
    }.getOrDefault(emptyList())
}

/** Prepara una imagen importada: reduce, quita el fondo blanco y recorta. */
object HandImport {
    fun load(context: Context, uri: Uri): Bitmap? = runCatching {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        var sample = 1
        while (max(bounds.outWidth, bounds.outHeight) / sample > 900) sample *= 2
        val options = BitmapFactory.Options().apply {
            inSampleSize = sample
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, options) }
    }.getOrNull()

    fun prepare(source: Bitmap, removeWhite: Boolean): Bitmap {
        val w = source.width
        val h = source.height
        val pixels = IntArray(w * h)
        source.getPixels(pixels, 0, w, 0, 0, w, h)
        if (removeWhite) clearBackground(pixels, w, h)

        var left = w
        var top = h
        var right = -1
        var bottom = -1
        for (i in pixels.indices) {
            if (Color.alpha(pixels[i]) > 20) {
                val x = i % w
                val y = i / w
                if (x < left) left = x
                if (x > right) right = x
                if (y < top) top = y
                if (y > bottom) bottom = y
            }
        }
        val full = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        full.setPixels(pixels, 0, w, 0, 0, w, h)
        if (right < left || bottom < top) return full
        return Bitmap.createBitmap(full, left, top, right - left + 1, bottom - top + 1)
    }

    /** Propone como yema el punto opaco más alto. */
    fun tipOf(bitmap: Bitmap): Pair<Float, Float> {
        val w = bitmap.width
        val h = bitmap.height
        val row = IntArray(w)
        for (y in 0 until h) {
            bitmap.getPixels(row, 0, w, 0, y, w, 1)
            val opaque = row.indices.filter { Color.alpha(row[it]) > 128 }
            if (opaque.isNotEmpty()) {
                return (opaque.average().toFloat() / w) to ((y + h * 0.03f) / h)
            }
        }
        return 0.5f to 0.05f
    }

    private fun clearBackground(pixels: IntArray, w: Int, h: Int) {
        val visited = BooleanArray(w * h)
        val queue = IntArray(w * h)
        var head = 0
        var tail = 0
        fun push(i: Int) {
            if (visited[i]) return
            val c = pixels[i]
            val background = Color.alpha(c) < 20 || (Color.red(c) > 228 && Color.green(c) > 228 && Color.blue(c) > 228)
            if (background) {
                visited[i] = true
                queue[tail++] = i
            }
        }
        for (x in 0 until w) {
            push(x)
            push((h - 1) * w + x)
        }
        for (y in 0 until h) {
            push(y * w)
            push(y * w + w - 1)
        }
        while (head < tail) {
            val i = queue[head++]
            pixels[i] = 0
            val x = i % w
            val y = i / w
            if (x > 0) push(i - 1)
            if (x < w - 1) push(i + 1)
            if (y > 0) push(i - w)
            if (y < h - 1) push(i + w)
        }
    }
}
