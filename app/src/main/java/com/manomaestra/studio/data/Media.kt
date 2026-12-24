package com.manomaestra.studio.data

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.core.content.FileProvider
import java.io.File
import java.util.Locale

data class VideoInfo(val width: Int, val height: Int, val durationMs: Long)

object Media {
    fun appFolder(context: Context, name: String): File =
        File(context.getExternalFilesDir(Environment.DIRECTORY_MOVIES) ?: context.filesDir, name).apply { mkdirs() }

    fun info(context: Context, uri: Uri): VideoInfo? {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(context, uri)
            fun read(key: Int): Long? = retriever.extractMetadata(key)?.toLongOrNull()
            var w = read(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toInt()
            var h = read(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toInt()
            val rotation = read(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toInt() ?: 0
            val duration = read(MediaMetadataRetriever.METADATA_KEY_DURATION)
            if (rotation == 90 || rotation == 270) w = h.also { h = w }
            val width = w
            val height = h
            if (width == null || height == null || duration == null || width <= 0 || height <= 0) null
            else VideoInfo(width, height, duration)
        } catch (e: Exception) {
            null
        } finally {
            retriever.release()
        }
    }

    fun frame(context: Context, uri: Uri, ms: Long, maxSide: Int): Bitmap? = frames(context, uri, listOf(ms), maxSide).firstOrNull()

    fun frames(context: Context, uri: Uri, times: List<Long>, maxSide: Int): List<Bitmap> {
        val retriever = MediaMetadataRetriever()
        val out = ArrayList<Bitmap>()
        try {
            retriever.setDataSource(context, uri)
            for (ms in times) {
                val bitmap = if (Build.VERSION.SDK_INT >= 27) {
                    retriever.getScaledFrameAtTime(ms * 1000, MediaMetadataRetriever.OPTION_CLOSEST_SYNC, maxSide, maxSide)
                } else {
                    retriever.getFrameAtTime(ms * 1000, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                }
                if (bitmap != null) out.add(bitmap)
            }
        } catch (e: Exception) {
            // Sin miniaturas: la app sigue funcionando.
        } finally {
            retriever.release()
        }
        return out
    }

    /** Copia el video a Películas/ManoMaestra (Android 10 o superior). */
    fun saveToGallery(context: Context, file: File, name: String): Uri? {
        if (Build.VERSION.SDK_INT < 29) return null
        return try {
            val values = ContentValues()
            values.put(MediaStore.MediaColumns.DISPLAY_NAME, name)
            values.put(MediaStore.MediaColumns.MIME_TYPE, "video/mp4")
            values.put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_MOVIES + "/ManoMaestra")
            values.put(MediaStore.MediaColumns.IS_PENDING, 1)
            val resolver = context.contentResolver
            val uri = resolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values) ?: return null
            resolver.openOutputStream(uri)?.use { output -> file.inputStream().use { it.copyTo(output) } }
            val done = ContentValues()
            done.put(MediaStore.MediaColumns.IS_PENDING, 0)
            resolver.update(uri, done, null, null)
            uri
        } catch (e: Exception) {
            null
        }
    }

    fun fileUri(context: Context, file: File): Uri =
        FileProvider.getUriForFile(context, context.packageName + ".files", file)

    fun share(context: Context, uri: Uri) {
        val send = Intent(Intent.ACTION_SEND)
            .setType("video/mp4")
            .putExtra(Intent.EXTRA_STREAM, uri)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        context.startActivity(Intent.createChooser(send, "Compartir tutorial").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    fun clock(ms: Long): String = String.format(Locale.US, "%d:%02d", ms / 60000, (ms / 1000) % 60)

    fun preciseClock(ms: Long): String = clock(ms) + "." + (ms % 1000) / 100
}
