package com.manomaestra.studio

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.media.projection.MediaProjectionConfig
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import com.manomaestra.studio.data.Media
import com.manomaestra.studio.data.Prefs
import com.manomaestra.studio.data.ProjectStore
import com.manomaestra.studio.engine.Project
import com.manomaestra.studio.engine.newId
import com.manomaestra.studio.record.StudioService
import com.manomaestra.studio.ui.EditorScreen
import com.manomaestra.studio.ui.HandsScreen
import com.manomaestra.studio.ui.HomeScreen
import com.manomaestra.studio.ui.StudioTheme
import com.manomaestra.studio.ui.Tone
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainActivity : ComponentActivity() {
    companion object {
        const val EXTRA_PROJECT = "projectId"
    }

    private var requestedProject by mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val bars = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        enableEdgeToEdge(statusBarStyle = bars, navigationBarStyle = bars)
        if (savedInstanceState == null) requestedProject = intent?.getStringExtra(EXTRA_PROJECT)
        setContent {
            StudioTheme {
                Surface(Modifier.fillMaxSize(), color = Tone.Ink) {
                    StudioRoot(requestedProject) { requestedProject = null }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        intent.getStringExtra(EXTRA_PROJECT)?.let { requestedProject = it }
    }
}

@Composable
private fun StudioRoot(requestedProject: String?, onConsumed: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var route by rememberSaveable { mutableStateOf("home") }
    var askOverlay by remember { mutableStateOf(false) }

    LaunchedEffect(requestedProject) {
        if (requestedProject != null) {
            route = "editor:$requestedProject"
            onConsumed()
        }
    }

    val captureLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val data = result.data
        if (result.resultCode == Activity.RESULT_OK && data != null) {
            ContextCompat.startForegroundService(context, StudioService.startIntent(context, result.resultCode, data))
            (context as? Activity)?.moveTaskToBack(true)
        }
    }

    fun askForCapture() {
        val manager = context.getSystemService(MediaProjectionManager::class.java)
        val intent = if (Build.VERSION.SDK_INT >= 34) {
            manager.createScreenCaptureIntent(MediaProjectionConfig.createConfigForDefaultDisplay())
        } else {
            manager.createScreenCaptureIntent()
        }
        captureLauncher.launch(intent)
    }

    // Se sigue adelante aunque se rechace el micrófono: se graba sin voz.
    val permissionLauncher =
        rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { askForCapture() }

    fun record() {
        if (!Settings.canDrawOverlays(context)) {
            askOverlay = true
            return
        }
        if (StudioService.isRunning) {
            Toast.makeText(context, "Ya hay una grabación en marcha", Toast.LENGTH_SHORT).show()
            return
        }
        val wanted = ArrayList<String>()
        if (Prefs.record(context).mic) wanted.add(Manifest.permission.RECORD_AUDIO)
        if (Build.VERSION.SDK_INT >= 33) wanted.add(Manifest.permission.POST_NOTIFICATIONS)
        val missing = wanted.filter {
            ContextCompat.checkSelfPermission(context, it) != PackageManager.PERMISSION_GRANTED
        }
        if (missing.isEmpty()) askForCapture() else permissionLauncher.launch(missing.toTypedArray())
    }

    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            runCatching {
                context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            scope.launch {
                val info = withContext(Dispatchers.IO) { Media.info(context, uri) }
                if (info == null) {
                    Toast.makeText(context, "No se pudo leer ese video", Toast.LENGTH_LONG).show()
                } else {
                    val project = Project(
                        id = newId(), name = "Video importado", videoUri = uri.toString(),
                        width = info.width, height = info.height, durationMs = info.durationMs,
                        createdAt = System.currentTimeMillis()
                    )
                    ProjectStore(context).save(project)
                    route = "editor:${project.id}"
                }
            }
        }
    }

    val current = route
    when {
        current.startsWith("editor:") -> EditorScreen(current.removePrefix("editor:")) { route = "home" }
        current == "hands" -> HandsScreen { route = "home" }
        else -> HomeScreen(
            onRecord = { record() },
            onImport = { importLauncher.launch(arrayOf("video/*")) },
            onOpen = { route = "editor:$it" },
            onHands = { route = "hands" }
        )
    }

    if (askOverlay) {
        AlertDialog(
            onDismissRequest = { askOverlay = false },
            title = { Text("Permite mostrar sobre otras apps") },
            text = {
                Text(
                    "Así las manos y los controles aparecen mientras grabas.\n\n" +
                        "Si el interruptor sale bloqueado: Ajustes > Apps > ManoMaestra > menú ⋮ > " +
                        "Permitir ajustes restringidos."
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    askOverlay = false
                    context.startActivity(
                        Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${context.packageName}"))
                    )
                }) { Text("Abrir ajustes") }
            },
            dismissButton = { TextButton(onClick = { askOverlay = false }) { Text("Ahora no") } }
        )
    }
}
