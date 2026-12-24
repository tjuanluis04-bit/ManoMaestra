package com.manomaestra.studio.record

import android.Manifest
import android.app.Activity
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.content.res.Configuration
import android.graphics.PixelFormat
import android.graphics.Point
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.MediaRecorder
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.view.Display
import android.view.Gravity
import android.view.WindowManager
import android.widget.Toast
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import androidx.core.content.IntentCompat
import com.manomaestra.studio.MainActivity
import com.manomaestra.studio.R
import com.manomaestra.studio.data.Media
import com.manomaestra.studio.data.Prefs
import com.manomaestra.studio.data.ProjectStore
import com.manomaestra.studio.data.RecordSettings
import com.manomaestra.studio.engine.Project
import com.manomaestra.studio.engine.newId
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.concurrent.thread
import kotlin.math.min
import kotlin.math.roundToInt

/** Graba la pantalla y mantiene encima la mano y los controles flotantes. */
class StudioService : Service(), FloatingToolbar.Listener {

    companion object {
        private const val ACTION_START = "com.manomaestra.studio.START"
        private const val ACTION_STOP = "com.manomaestra.studio.STOP"
        private const val ACTION_PAUSE = "com.manomaestra.studio.PAUSE"
        private const val ACTION_SHOW = "com.manomaestra.studio.SHOW"
        private const val EXTRA_CODE = "code"
        private const val EXTRA_DATA = "data"
        private const val CHANNEL = "grabacion"
        private const val NOTIFICATION_ID = 7
        private const val TAG = "ManoMaestra"

        @Volatile
        var isRunning: Boolean = false
            private set

        fun startIntent(context: Context, resultCode: Int, data: Intent): Intent =
            Intent(context, StudioService::class.java)
                .setAction(ACTION_START)
                .putExtra(EXTRA_CODE, resultCode)
                .putExtra(EXTRA_DATA, data)

        fun stopIntent(context: Context): Intent =
            Intent(context, StudioService::class.java).setAction(ACTION_STOP)
    }

    private val handler = Handler(Looper.getMainLooper())
    private var settings = RecordSettings()
    private var withMic = false
    private var projection: MediaProjection? = null
    private var virtualDisplay: VirtualDisplay? = null
    private var recorder: MediaRecorder? = null
    private var stage: LiveStage? = null
    private var toolbar: FloatingToolbar? = null
    private var output: File? = null
    private var videoWidth = 0
    private var videoHeight = 0
    private var started = false
    private var recording = false
    private var paused = false
    private var stopping = false
    private var passThrough = true
    private var startedAt = 0L
    private var pausedAt = 0L
    private var pausedTotal = 0L
    private val markers = ArrayList<Long>()

    private val clock = object : Runnable {
        override fun run() {
            toolbar?.setTime(elapsed(), paused, recording)
            handler.postDelayed(this, 500L)
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START -> if (intent != null) begin(intent)
            ACTION_STOP -> finishSession()
            ACTION_PAUSE -> onPauseToggle()
            ACTION_SHOW -> toolbar?.expand()
        }
        if (!started) stopSelf()
        return START_NOT_STICKY
    }

    private fun begin(intent: Intent) {
        if (started) return
        started = true
        isRunning = true
        settings = Prefs.record(this)
        withMic = settings.mic &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        try {
            var type = 0
            if (Build.VERSION.SDK_INT >= 29) type = ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION
            if (Build.VERSION.SDK_INT >= 30 && withMic) type = type or ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
            ServiceCompat.startForeground(this, NOTIFICATION_ID, notification(), type)

            val code = intent.getIntExtra(EXTRA_CODE, Activity.RESULT_CANCELED)
            val data = IntentCompat.getParcelableExtra(intent, EXTRA_DATA, Intent::class.java)
                ?: error("falta el permiso de captura")
            val manager = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
            val session = manager.getMediaProjection(code, data) ?: error("la captura no está disponible")
            session.registerCallback(object : MediaProjection.Callback() {
                override fun onStop() {
                    finishSession()
                }
            }, handler)
            projection = session

            showOverlays()
            val live = stage
            if (settings.countdown && live != null) live.startCountdown { startRecording() }
            else handler.postDelayed({ startRecording() }, 350L)
        } catch (e: Exception) {
            fail(e)
        }
    }

    private fun startRecording() {
        if (stopping || recording) return
        try {
            startEncoder()
            recording = true
            startedAt = SystemClock.elapsedRealtime()
            handler.post(clock)
        } catch (e: Exception) {
            fail(e)
        }
    }

    /** Prueba resoluciones de mayor a menor hasta que el codificador del equipo acepte una. */
    private fun startEncoder() {
        val session = projection ?: error("la captura no está disponible")
        val (realW, realH) = realSize()
        val density = resources.displayMetrics.densityDpi
        val file = File(Media.appFolder(this, "grabaciones"), "tutorial_${System.currentTimeMillis()}.mp4")
        output = file
        var failure: Exception? = null
        for ((w, h) in sizes(realW, realH)) {
            try {
                val next = newRecorder(file, w, h)
                recorder = next
                val display = virtualDisplay
                if (display == null) {
                    virtualDisplay = session.createVirtualDisplay(
                        "ManoMaestra", w, h, density,
                        DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, next.surface, null, handler
                    )
                } else {
                    display.resize(w, h, density)
                    display.setSurface(next.surface)
                }
                next.start()
                videoWidth = w
                videoHeight = h
                return
            } catch (e: Exception) {
                failure = e
                releaseRecorder()
            }
        }
        throw failure ?: IllegalStateException("el equipo no admite la grabación")
    }

    private fun sizes(realW: Int, realH: Int): List<Pair<Int, Int>> =
        listOf(settings.quality, 720, 540)
            .filter { it <= settings.quality }
            .distinct()
            .map { quality ->
                val scale = min(1f, quality.toFloat() / min(realW, realH))
                align(realW * scale) to align(realH * scale)
            }
            .distinct()

    private fun align(value: Float): Int = value.roundToInt() / 8 * 8

    private fun newRecorder(file: File, w: Int, h: Int): MediaRecorder {
        val r = if (Build.VERSION.SDK_INT >= 31) MediaRecorder(this) else @Suppress("DEPRECATION") MediaRecorder()
        try {
            if (withMic) r.setAudioSource(MediaRecorder.AudioSource.MIC)
            r.setVideoSource(MediaRecorder.VideoSource.SURFACE)
            r.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
            r.setOutputFile(file.absolutePath)
            r.setVideoEncoder(MediaRecorder.VideoEncoder.H264)
            r.setVideoSize(w, h)
            r.setVideoFrameRate(settings.fps)
            val bitrate = (w.toLong() * h * settings.fps * 16 / 100).toInt().coerceIn(4_000_000, 18_000_000)
            r.setVideoEncodingBitRate(bitrate)
            if (withMic) {
                r.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
                r.setAudioEncodingBitRate(160_000)
                r.setAudioSamplingRate(44_100)
            }
            r.prepare()
        } catch (e: Exception) {
            r.release()
            throw e
        }
        r.setOnErrorListener { _, _, _ -> handler.post { finishSession() } }
        return r
    }

    private fun elapsed(): Long {
        if (!recording) return 0L
        val end = if (paused) pausedAt else SystemClock.elapsedRealtime()
        return (end - startedAt - pausedTotal).coerceAtLeast(0L)
    }

    private fun finishSession() {
        if (stopping) return
        stopping = true
        handler.removeCallbacksAndMessages(null)
        val elapsedMs = elapsed()
        val saved = recording && runCatching { recorder?.stop() }.isSuccess
        recording = false
        releaseCapture()
        val file = output
        if (saved && file != null && file.length() > 0L) save(file, elapsedMs) else file?.delete()
        close()
    }

    private fun save(file: File, elapsedMs: Long) {
        val uri = Uri.fromFile(file)
        val info = Media.info(this, uri)
        val duration = info?.durationMs ?: elapsedMs
        val project = Project(
            id = newId(),
            name = "Tutorial " + SimpleDateFormat("d MMM, HH:mm", Locale("es", "ES")).format(Date()),
            videoUri = uri.toString(),
            width = info?.width ?: videoWidth,
            height = info?.height ?: videoHeight,
            durationMs = duration,
            createdAt = System.currentTimeMillis(),
            markers = markers.filter { it < duration }
        )
        ProjectStore(this).save(project)
        val app = applicationContext
        thread { Media.saveToGallery(app, file, file.name) }
        // Se puede abrir desde segundo plano gracias al permiso de mostrar sobre otras apps.
        runCatching {
            startActivity(
                Intent(this, MainActivity::class.java)
                    .putExtra(MainActivity.EXTRA_PROJECT, project.id)
                    .addFlags(
                        Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or
                            Intent.FLAG_ACTIVITY_CLEAR_TOP
                    )
            )
        }
    }

    private fun fail(e: Exception) {
        Log.e(TAG, "No se pudo grabar", e)
        Toast.makeText(this, "No se pudo grabar: ${e.message ?: e.javaClass.simpleName}", Toast.LENGTH_LONG).show()
        stopping = true
        handler.removeCallbacksAndMessages(null)
        releaseCapture()
        output?.delete()
        close()
    }

    private fun releaseRecorder() {
        recorder?.let {
            runCatching { it.reset() }
            it.release()
        }
        recorder = null
    }

    private fun releaseCapture() {
        releaseRecorder()
        virtualDisplay?.release()
        virtualDisplay = null
        runCatching { projection?.stop() }
        projection = null
    }

    private fun close() {
        removeOverlays()
        isRunning = false
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        if (started && !stopping) finishSession()
        isRunning = false
        super.onDestroy()
    }

    private fun notification(): Notification {
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        manager.createNotificationChannel(NotificationChannel(CHANNEL, "Grabación", NotificationManager.IMPORTANCE_LOW))
        fun action(name: String, code: Int): PendingIntent = PendingIntent.getService(
            this, code, Intent(this, StudioService::class.java).setAction(name),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        return NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_hand)
            .setContentTitle(if (paused) "Grabación en pausa" else "Grabando tu tutorial")
            .setContentText("Toca para mostrar los controles")
            .setContentIntent(action(ACTION_SHOW, 1))
            .setOngoing(true)
            .addAction(R.drawable.ic_pause, if (paused) "Reanudar" else "Pausar", action(ACTION_PAUSE, 2))
            .addAction(R.drawable.ic_stop, "Terminar", action(ACTION_STOP, 3))
            .build()
    }

    // ---- Capas flotantes ----

    private fun windows(): WindowManager = getSystemService(Context.WINDOW_SERVICE) as WindowManager

    @Suppress("DEPRECATION")
    private fun realSize(): Pair<Int, Int> {
        val manager = getSystemService(Context.DISPLAY_SERVICE) as DisplayManager
        val point = Point()
        manager.getDisplay(Display.DEFAULT_DISPLAY)?.getRealSize(point)
        return point.x to point.y
    }

    private fun stageParams(): WindowManager.LayoutParams {
        val (width, height) = realSize()
        var flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
            WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
        if (passThrough) flags = flags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
        val params = WindowManager.LayoutParams(
            width, height, WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY, flags, PixelFormat.TRANSLUCENT
        )
        params.gravity = Gravity.TOP or Gravity.START
        // Android 12+ solo deja pasar los toques si la capa no es totalmente opaca.
        if (passThrough) params.alpha = 0.8f
        if (Build.VERSION.SDK_INT >= 28) {
            params.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        }
        if (Build.VERSION.SDK_INT >= 30) params.fitInsetsTypes = 0
        return params
    }

    private fun showOverlays() {
        val live = LiveStage(this, Prefs.handStyle(this), 1000L / settings.fps)
        windows().addView(live, stageParams())
        stage = live
        val bar = FloatingToolbar(this, this, windows(), settings.discreet)
        bar.show()
        toolbar = bar
    }

    private fun removeOverlays() {
        stage?.let { runCatching { windows().removeView(it) } }
        stage = null
        toolbar?.dismiss()
        toolbar = null
    }

    private fun updateStage() {
        val live = stage ?: return
        windows().updateViewLayout(live, stageParams())
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        updateStage()
        toolbar?.clampToScreen()
    }

    // ---- Acciones de la barra flotante ----

    override fun onTool(tool: LiveTool) {
        stage?.tool = tool
    }

    override fun onPlaySequence() {
        stage?.playSequence()
    }

    override fun onStyle(id: String) {
        Prefs.setHandStyle(this, id)
        stage?.setStyle(id)
    }

    override fun onColor(index: Int) {
        stage?.pickColor(index)
    }

    override fun onUndo() {
        stage?.undo()
    }

    override fun onClear() {
        stage?.clear()
    }

    override fun onMarker() {
        if (recording) markers.add(elapsed())
    }

    override fun onPassThrough(enabled: Boolean) {
        passThrough = enabled
        updateStage()
    }

    override fun onToggleHand() {
        stage?.toggleHand()
    }

    override fun onPauseToggle() {
        val r = recorder ?: return
        if (!recording) return
        runCatching {
            if (paused) {
                r.resume()
                pausedTotal += SystemClock.elapsedRealtime() - pausedAt
            } else {
                r.pause()
                pausedAt = SystemClock.elapsedRealtime()
            }
            paused = !paused
        }
        (getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager).notify(NOTIFICATION_ID, notification())
        toolbar?.setTime(elapsed(), paused, recording)
    }

    override fun onStopRequested() {
        finishSession()
    }
}
