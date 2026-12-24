package com.manomaestra.studio.ui

import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.SeekParameters
import com.manomaestra.studio.R
import com.manomaestra.studio.data.Media
import com.manomaestra.studio.data.Prefs
import com.manomaestra.studio.data.ProjectStore
import com.manomaestra.studio.engine.Project
import com.manomaestra.studio.engine.TextElement
import com.manomaestra.studio.export.VideoExporter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun EditorScreen(projectId: String, onBack: () -> Unit) {
    val context = LocalContext.current
    val store = remember { ProjectStore(context) }
    val loaded = remember(projectId) { store.load(projectId) }
    if (loaded == null) {
        LaunchedEffect(projectId) { onBack() }
    } else {
        key(projectId) { Editor(loaded, store, onBack) }
    }
}

@Composable
private fun Editor(initial: Project, store: ProjectStore, onBack: () -> Unit) {
    val context = LocalContext.current
    val state = remember { EditorState(initial, store, Prefs.handStyle(context)) }
    val player = remember {
        ExoPlayer.Builder(context).build().apply {
            setMediaItem(MediaItem.fromUri(Uri.parse(initial.videoUri)))
            setSeekParameters(SeekParameters.EXACT)
            prepare()
            seekTo(initial.trimStartMs)
        }
    }
    var renaming by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<TextElement?>(null) }
    var exporting by remember { mutableStateOf(false) }

    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onPlayerError(error: PlaybackException) {
                Toast.makeText(context, "No se puede reproducir este video", Toast.LENGTH_LONG).show()
            }
        }
        player.addListener(listener)
        onDispose {
            player.removeListener(listener)
            player.release()
        }
    }

    val owner = LocalLifecycleOwner.current
    DisposableEffect(owner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE) state.playing = false
        }
        owner.lifecycle.addObserver(observer)
        onDispose { owner.lifecycle.removeObserver(observer) }
    }

    // Con el video en marcha manda el reproductor; en pausa, la línea de tiempo.
    LaunchedEffect(state.playing) {
        if (!state.playing) {
            player.pause()
            return@LaunchedEffect
        }
        val end = state.project.trimEndMs
        if (state.time >= end - 50L || state.time < state.project.trimStartMs) state.time = state.project.trimStartMs
        player.seekTo(state.time)
        player.play()
        while (state.playing) {
            withFrameMillis { }
            val position = player.currentPosition
            if (position >= end || player.playbackState == Player.STATE_ENDED) {
                state.time = end
                state.playing = false
            } else if (player.playbackState == Player.STATE_READY) {
                state.time = position
            }
        }
        player.pause()
    }
    LaunchedEffect(player) {
        snapshotFlow { state.time to state.playing }.collect { (time, playing) ->
            if (!playing) player.seekTo(time)
        }
    }

    val frames by produceState(emptyList<ImageBitmap>()) {
        value = withContext(Dispatchers.IO) {
            val count = (initial.durationMs / 2000L).toInt().coerceIn(8, 36)
            val times = (0 until count).map { initial.durationMs * it / count + initial.durationMs / count / 2 }
            Media.frames(context, Uri.parse(initial.videoUri), times, 160).map { it.asImageBitmap() }
        }
    }

    BackHandler {
        when {
            state.mode != Mode.Idle -> state.mode = Mode.Idle
            state.selectedId != null -> state.selectedId = null
            else -> onBack()
        }
    }

    Column(Modifier.fillMaxSize().background(Tone.Ink).statusBarsPadding().navigationBarsPadding()) {
        Row(
            Modifier.fillMaxWidth().padding(start = 4.dp, end = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack) { Icon(painterResource(R.drawable.ic_back), "Volver") }
            Text(
                state.project.name, style = MaterialTheme.typography.titleMedium, maxLines = 1,
                overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f).clickable { renaming = true }
            )
            IconButton(onClick = { state.undo() }, enabled = state.canUndo) {
                Icon(painterResource(R.drawable.ic_undo), "Deshacer")
            }
            Button(
                onClick = {
                    state.playing = false
                    exporting = true
                },
                contentPadding = PaddingValues(horizontal = 16.dp)
            ) { Text("Exportar") }
        }
        PreviewStage(state, player, Modifier.weight(1f).fillMaxWidth().padding(horizontal = 10.dp, vertical = 4.dp))
        Transport(state)
        Timeline(state, frames, Modifier.fillMaxWidth().height(140.dp))
        EditorPanel(state, onEditText = { editing = it }, modifier = Modifier.fillMaxWidth().height(164.dp))
    }

    state.textAnchor?.let { anchor ->
        TextPrompt("Nuevo texto", "", "Añadir", key = anchor, onDismiss = { state.textAnchor = null }) {
            state.addText(it)
        }
    }
    editing?.let { element ->
        TextPrompt("Editar texto", element.text, "Guardar", key = element.id, onDismiss = { editing = null }) {
            if (it.isNotBlank()) state.replace(element.copy(text = it.trim()))
            editing = null
        }
    }
    if (renaming) {
        TextPrompt("Nombre del tutorial", state.project.name, "Guardar", key = "name", onDismiss = { renaming = false }) {
            state.rename(it)
            renaming = false
        }
    }
    if (exporting) ExportDialog(state.project) { exporting = false }
}

@Composable
private fun Transport(state: EditorState) {
    Row(
        Modifier.fillMaxWidth().height(42.dp).padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        IconButton(onClick = { state.playing = !state.playing }) {
            Icon(
                painterResource(if (state.playing) R.drawable.ic_pause else R.drawable.ic_play),
                if (state.playing) "Pausar" else "Reproducir"
            )
        }
        Text(
            Media.preciseClock(state.time) + " / " + Media.clock(state.project.durationMs),
            style = MaterialTheme.typography.labelLarge
        )
        Spacer(Modifier.weight(1f))
        Text("Marcar", style = MaterialTheme.typography.labelMedium, color = Tone.Muted)
        IconButton(onClick = { state.toggleMarker() }) {
            Icon(painterResource(R.drawable.ic_flag), "Poner o quitar marcador", tint = Tone.Sun)
        }
    }
}

@Composable
private fun TextPrompt(
    title: String,
    initial: String,
    confirm: String,
    key: Any,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit
) {
    var text by remember(key) { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { OutlinedTextField(text, { text = it }, placeholder = { Text("Escribe aquí") }, maxLines = 3) },
        confirmButton = { TextButton(onClick = { onConfirm(text) }) { Text(confirm) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancelar") } }
    )
}

private sealed interface ExportStage {
    data object Choose : ExportStage
    data class Working(val percent: Int) : ExportStage
    data class Done(val uri: Uri, val inGallery: Boolean) : ExportStage
    data class Failed(val message: String) : ExportStage
}

@Composable
private fun ExportDialog(project: Project, onClose: () -> Unit) {
    val context = LocalContext.current
    val view = LocalView.current
    val scope = rememberCoroutineScope()
    val exporter = remember { VideoExporter(context) }
    var stage by remember { mutableStateOf<ExportStage>(ExportStage.Choose) }
    val working = stage is ExportStage.Working

    DisposableEffect(Unit) { onDispose { exporter.cancel() } }
    DisposableEffect(working) {
        view.keepScreenOn = working
        onDispose { view.keepScreenOn = false }
    }

    fun start(shortSide: Int) {
        stage = ExportStage.Working(0)
        exporter.start(
            project, shortSide,
            progress = { stage = ExportStage.Working(it) },
            done = { file ->
                scope.launch {
                    val name = project.name.replace(Regex("[^\\p{L}\\p{N} ._-]"), " ").trim().ifEmpty { "tutorial" }
                    val saved = withContext(Dispatchers.IO) { Media.saveToGallery(context, file, "$name.mp4") }
                    stage = ExportStage.Done(saved ?: Media.fileUri(context, file), saved != null)
                }
            },
            failed = { stage = ExportStage.Failed(it) }
        )
    }

    AlertDialog(
        onDismissRequest = { if (!working) onClose() },
        title = {
            Text(
                when (stage) {
                    ExportStage.Choose -> "Exportar tutorial"
                    is ExportStage.Working -> "Creando tu video…"
                    is ExportStage.Done -> "¡Tutorial listo!"
                    is ExportStage.Failed -> "No se pudo exportar"
                }
            )
        },
        text = {
            when (val current = stage) {
                ExportStage.Choose -> Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Elige la calidad. Las manos y efectos quedan grabados en el video.")
                    PillRow {
                        Pill("Original", false) { start(0) }
                        Pill("1080p", true) { start(1080) }
                        Pill("720p", false) { start(720) }
                    }
                }
                is ExportStage.Working -> Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    LinearProgressIndicator(progress = { current.percent / 100f }, modifier = Modifier.fillMaxWidth())
                    Text("${current.percent}% · no cierres esta pantalla")
                }
                is ExportStage.Done -> Text(
                    if (current.inGallery) "Guardado en Películas/ManoMaestra."
                    else "Guardado. Usa Compartir para enviarlo o copiarlo."
                )
                is ExportStage.Failed -> Text(current.message + "\n\nPrueba con una calidad más baja.")
            }
        },
        confirmButton = {
            when (val current = stage) {
                is ExportStage.Done -> TextButton(onClick = { Media.share(context, current.uri) }) { Text("Compartir") }
                is ExportStage.Failed -> TextButton(onClick = { stage = ExportStage.Choose }) { Text("Reintentar") }
                else -> Unit
            }
        },
        dismissButton = {
            TextButton(onClick = onClose) { Text(if (stage is ExportStage.Done) "Cerrar" else "Cancelar") }
        }
    )
}
