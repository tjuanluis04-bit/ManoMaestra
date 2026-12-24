package com.manomaestra.studio.export

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.net.Uri
import android.os.Handler
import android.os.Looper
import androidx.media3.common.Effect
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.effect.BitmapOverlay
import androidx.media3.effect.MatrixTransformation
import androidx.media3.effect.OverlayEffect
import androidx.media3.effect.Presentation
import androidx.media3.effect.TextureOverlay
import androidx.media3.transformer.Composition
import androidx.media3.transformer.DefaultEncoderFactory
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.Effects
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.ProgressHolder
import androidx.media3.transformer.Transformer
import androidx.media3.transformer.VideoEncoderSettings
import com.google.common.collect.ImmutableList
import com.manomaestra.studio.data.Media
import com.manomaestra.studio.engine.Element
import com.manomaestra.studio.engine.Project
import com.manomaestra.studio.engine.SceneRenderer
import com.manomaestra.studio.engine.Zoom
import com.manomaestra.studio.engine.ZoomElement
import java.io.File
import kotlin.math.min
import kotlin.math.roundToInt

/** Convierte el tiempo de cada fotograma exportado al tiempo de la línea de tiempo. */
private class FrameClock(private val trimStartMs: Long) {
    private var firstUs: Long? = null

    @Synchronized
    fun toTimeline(presentationTimeUs: Long): Long {
        val first = firstUs ?: presentationTimeUs.also { firstUs = it }
        return trimStartMs + (presentationTimeUs - first) / 1000L
    }
}

/** Capa con las manos y elementos, dibujada con el mismo motor que la vista previa. */
private class SceneOverlay(
    private val elements: List<Element>,
    private val width: Int,
    private val height: Int,
    private val clock: FrameClock
) : BitmapOverlay() {
    private val renderer = SceneRenderer()
    private val buffers = Array(2) { Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888) }
    private val canvases = Array(2) { Canvas(buffers[it]) }
    private var index = 0
    private var blank = false
    private var lastTimeUs = Long.MIN_VALUE

    override fun getBitmap(presentationTimeUs: Long): Bitmap {
        if (presentationTimeUs == lastTimeUs) return buffers[index]
        lastTimeUs = presentationTimeUs
        val t = clock.toTimeline(presentationTimeUs)
        val active = elements.any { it !is ZoomElement && t >= it.startMs && t < it.endMs }
        if (!active && blank) return buffers[index]
        // Se alternan dos imágenes para que la GPU note que cambió.
        index = 1 - index
        buffers[index].eraseColor(Color.TRANSPARENT)
        if (active) renderer.draw(canvases[index], width, height, t, elements)
        blank = !active
        return buffers[index]
    }
}

class VideoExporter(private val context: Context) {
    private val handler = Handler(Looper.getMainLooper())
    private var transformer: Transformer? = null
    private var output: File? = null

    private fun even(value: Float): Int = (value / 2f).roundToInt() * 2

    /** [shortSide] limita el lado corto (720, 1080); 0 conserva el tamaño original. */
    fun outputSize(project: Project, shortSide: Int): Pair<Int, Int> {
        val scale = if (shortSide <= 0) 1f else min(1f, shortSide.toFloat() / min(project.width, project.height))
        return even(project.width * scale) to even(project.height * scale)
    }

    fun start(
        project: Project,
        shortSide: Int,
        progress: (Int) -> Unit,
        done: (File) -> Unit,
        failed: (String) -> Unit
    ) {
        cancel()
        try {
            val (width, height) = outputSize(project, shortSide)
            val file = File(Media.appFolder(context, "exportados"), "tutorial_${System.currentTimeMillis()}.mp4")
            output = file

            val clipping = MediaItem.ClippingConfiguration.Builder().setStartPositionMs(project.trimStartMs)
            if (project.trimEndMs < project.durationMs) clipping.setEndPositionMs(project.trimEndMs)
            val item = MediaItem.Builder()
                .setUri(Uri.parse(project.videoUri))
                .setClippingConfiguration(clipping.build())
                .build()

            val clock = FrameClock(project.trimStartMs)
            val videoEffects = ArrayList<Effect>()
            videoEffects.add(Presentation.createForWidthAndHeight(width, height, Presentation.LAYOUT_SCALE_TO_FIT))
            val overlay: TextureOverlay = SceneOverlay(project.elements, width, height, clock)
            videoEffects.add(OverlayEffect(ImmutableList.of(overlay)))
            if (project.elements.any { it is ZoomElement }) {
                videoEffects.add(object : MatrixTransformation {
                    override fun getMatrix(presentationTimeUs: Long): Matrix {
                        val zoom = Zoom.at(project.elements, clock.toTimeline(presentationTimeUs))
                        val matrix = Matrix()
                        matrix.setScale(zoom.scale, zoom.scale)
                        // Coordenadas de GPU: de -1 a 1, con la Y hacia arriba.
                        matrix.preTranslate(-(zoom.cx * 2f - 1f), -(1f - zoom.cy * 2f))
                        return matrix
                    }
                })
            }

            val bitrate = (width.toLong() * height * 30 * 15 / 100).toInt().coerceIn(3_000_000, 16_000_000)
            val encoder = DefaultEncoderFactory.Builder(context)
                .setRequestedVideoEncoderSettings(VideoEncoderSettings.Builder().setBitrate(bitrate).build())
                .build()

            val next = Transformer.Builder(context)
                .setVideoMimeType(MimeTypes.VIDEO_H264)
                .setEncoderFactory(encoder)
                .addListener(object : Transformer.Listener {
                    override fun onCompleted(composition: Composition, exportResult: ExportResult) {
                        stopPolling()
                        transformer = null
                        done(file)
                    }

                    override fun onError(
                        composition: Composition,
                        exportResult: ExportResult,
                        exportException: ExportException
                    ) {
                        stopPolling()
                        transformer = null
                        file.delete()
                        failed(exportException.message ?: "Error ${exportException.errorCode}")
                    }
                })
                .build()
            transformer = next

            val edited = EditedMediaItem.Builder(item)
                .setEffects(Effects(emptyList(), videoEffects))
                .build()
            next.start(edited, file.absolutePath)
            poll(next, progress)
        } catch (e: Exception) {
            transformer = null
            output?.delete()
            failed(e.message ?: e.javaClass.simpleName)
        }
    }

    private fun poll(active: Transformer, onProgress: (Int) -> Unit) {
        val holder = ProgressHolder()
        handler.post(object : Runnable {
            override fun run() {
                if (transformer !== active) return
                if (active.getProgress(holder) == Transformer.PROGRESS_STATE_AVAILABLE) onProgress(holder.progress)
                handler.postDelayed(this, 250L)
            }
        })
    }

    private fun stopPolling() {
        handler.removeCallbacksAndMessages(null)
    }

    fun cancel() {
        stopPolling()
        transformer?.let {
            it.cancel()
            output?.delete()
        }
        transformer = null
    }
}
