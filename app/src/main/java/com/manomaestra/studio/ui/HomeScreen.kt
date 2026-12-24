package com.manomaestra.studio.ui

import android.net.Uri
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.manomaestra.studio.R
import com.manomaestra.studio.data.CustomHands
import com.manomaestra.studio.data.Media
import com.manomaestra.studio.data.Prefs
import com.manomaestra.studio.data.ProjectStore
import com.manomaestra.studio.engine.HandStyles
import com.manomaestra.studio.engine.Project
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun HomeScreen(onRecord: () -> Unit, onImport: () -> Unit, onOpen: (String) -> Unit, onHands: () -> Unit) {
    val context = LocalContext.current
    val store = remember { ProjectStore(context) }
    var projects by remember { mutableStateOf(emptyList<Project>()) }
    var style by remember { mutableStateOf(Prefs.handStyle(context)) }
    var showRecord by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf<Project?>(null) }

    val owner = LocalLifecycleOwner.current
    DisposableEffect(owner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                projects = store.all()
                style = Prefs.handStyle(context)
            }
        }
        owner.lifecycle.addObserver(observer)
        onDispose { owner.lifecycle.removeObserver(observer) }
    }

    LazyColumn(
        Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding(),
        contentPadding = PaddingValues(start = 18.dp, end = 18.dp, top = 12.dp, bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            Column {
                Text("ManoMaestra", style = MaterialTheme.typography.headlineMedium)
                Text(
                    "Tutoriales que se entienden a la primera",
                    style = MaterialTheme.typography.bodyMedium, color = Tone.Muted
                )
            }
        }
        item { HeroDemo(style, Modifier.fillMaxWidth().height(196.dp)) }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                ActionCard(
                    R.drawable.ic_record, "Grabar pantalla", "Con manos en vivo",
                    Brush.linearGradient(listOf(Color(0xFFFF8A5B), Color(0xFFF2466E))), Modifier.weight(1f)
                ) { showRecord = true }
                ActionCard(
                    R.drawable.ic_video, "Editar un video", "Importa y anima",
                    Brush.linearGradient(listOf(Color(0xFF6C5CE7), Color(0xFF3E7BFA))), Modifier.weight(1f),
                    onImport
                )
            }
        }
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Tu mano", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                TextButton(onClick = onHands) { Text("Ver todas") }
            }
        }
        item {
            val options = HandStyles.all.map { it.id to it.name } + CustomHands.list().map { it.id to it.name }
            LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                items(options, key = { it.first }) { (id, name) ->
                    HandChoice(id, name, id == style) {
                        style = id
                        Prefs.setHandStyle(context, id)
                    }
                }
            }
        }
        item { Text("Tus tutoriales", style = MaterialTheme.typography.titleMedium) }
        if (projects.isEmpty()) {
            item {
                Column(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp)).background(Tone.Panel).padding(22.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    HandPreview(style, Modifier.size(86.dp))
                    Text("Aquí aparecerá tu primer tutorial", style = MaterialTheme.typography.titleSmall)
                    Text(
                        "Graba la pantalla o importa un video para empezar.",
                        style = MaterialTheme.typography.bodySmall, color = Tone.Muted, textAlign = TextAlign.Center
                    )
                }
            }
        }
        items(projects, key = { it.id }) { project ->
            ProjectCard(project, onOpen = { onOpen(project.id) }, onDelete = { deleting = project })
        }
    }

    if (showRecord) {
        RecordSheet(onDismiss = { showRecord = false }) {
            showRecord = false
            onRecord()
        }
    }

    deleting?.let { project ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text("¿Borrar «${project.name}»?") },
            text = { Text("Se borran sus elementos y, si lo grabaste con ManoMaestra, también el video original.") },
            confirmButton = {
                TextButton(onClick = {
                    store.delete(project)
                    projects = store.all()
                    deleting = null
                }) { Text("Borrar") }
            },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text("Cancelar") } }
        )
    }
}

@Composable
private fun ActionCard(
    icon: Int, title: String, subtitle: String, brush: Brush, modifier: Modifier, onClick: () -> Unit
) {
    Column(
        modifier.clip(RoundedCornerShape(24.dp)).background(brush).clickable(onClick = onClick).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Box(Modifier.size(42.dp).clip(CircleShape).background(Color(0x33FFFFFF)), contentAlignment = Alignment.Center) {
            Icon(painterResource(icon), null, Modifier.size(24.dp), tint = Color.White)
        }
        Spacer(Modifier.height(6.dp))
        Text(title, style = MaterialTheme.typography.titleSmall, color = Color.White, maxLines = 1)
        Text(subtitle, style = MaterialTheme.typography.bodySmall, color = Color(0xDDFFFFFF), maxLines = 1)
    }
}

@Composable
private fun HandChoice(id: String, name: String, selected: Boolean, onClick: () -> Unit) {
    Column(
        Modifier
            .width(92.dp)
            .clip(RoundedCornerShape(20.dp))
            .background(if (selected) Tone.PanelHi else Tone.Panel)
            .border(2.dp, if (selected) Tone.Coral else Color.Transparent, RoundedCornerShape(20.dp))
            .clickable(onClick = onClick)
            .padding(8.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        HandPreview(id, Modifier.size(64.dp), animated = selected)
        Text(
            name, style = MaterialTheme.typography.labelSmall, maxLines = 1,
            overflow = TextOverflow.Ellipsis, color = if (selected) Tone.Cloud else Tone.Muted
        )
    }
}

@Composable
private fun ProjectCard(project: Project, onOpen: () -> Unit, onDelete: () -> Unit) {
    val context = LocalContext.current
    val thumbnail by produceState<ImageBitmap?>(null, project.id) {
        value = withContext(Dispatchers.IO) {
            Media.frame(context, Uri.parse(project.videoUri), 600L, 260)?.asImageBitmap()
        }
    }
    val date = remember(project.createdAt) {
        SimpleDateFormat("d MMM", Locale("es")).format(Date(project.createdAt))
    }
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp)).background(Tone.Panel)
            .clickable(onClick = onOpen).padding(10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Box(
            Modifier.size(60.dp, 84.dp).clip(RoundedCornerShape(14.dp)).background(Tone.PanelHi),
            contentAlignment = Alignment.Center
        ) {
            val image = thumbnail
            if (image != null) Image(image, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            else Icon(painterResource(R.drawable.ic_video), null, tint = Tone.Muted)
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(project.name, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
            val count = project.elements.size
            Text(
                "${Media.clock(project.durationMs)} · $count " + (if (count == 1) "elemento" else "elementos") + " · $date",
                style = MaterialTheme.typography.bodySmall, color = Tone.Muted
            )
        }
        IconButton(onClick = onDelete) {
            Icon(painterResource(R.drawable.ic_delete), "Borrar", tint = Tone.Muted)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun RecordSheet(onDismiss: () -> Unit, onStart: () -> Unit) {
    val context = LocalContext.current
    var settings by remember { mutableStateOf(Prefs.record(context)) }
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = Tone.Panel
    ) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState())
                .padding(start = 22.dp, end = 22.dp, bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text("Grabar pantalla", style = MaterialTheme.typography.titleLarge)
            Text("Calidad", style = MaterialTheme.typography.labelLarge, color = Tone.Muted)
            PillRow {
                Pill("1080p", settings.quality == 1080) { settings = settings.copy(quality = 1080) }
                Pill("720p", settings.quality == 720) { settings = settings.copy(quality = 720) }
                Spacer(Modifier.width(10.dp))
                Pill("30 fps", settings.fps == 30) { settings = settings.copy(fps = 30) }
                Pill("60 fps", settings.fps == 60) { settings = settings.copy(fps = 60) }
            }
            SwitchRow("Micrófono", "Graba tu voz mientras explicas", settings.mic) { settings = settings.copy(mic = it) }
            SwitchRow("Cuenta atrás", "3, 2, 1 antes de empezar", settings.countdown) {
                settings = settings.copy(countdown = it)
            }
            SwitchRow("Controles discretos", "Solo una burbuja pequeña en pantalla", settings.discreet) {
                settings = settings.copy(discreet = it)
            }
            Text(
                "La burbuja de controles también queda en el video: llévala a una esquina.",
                style = MaterialTheme.typography.bodySmall, color = Tone.Muted
            )
            Button(
                onClick = {
                    Prefs.saveRecord(context, settings)
                    onStart()
                },
                modifier = Modifier.fillMaxWidth().padding(top = 6.dp).height(54.dp),
                shape = RoundedCornerShape(18.dp)
            ) { Text("Empezar a grabar", style = MaterialTheme.typography.titleMedium) }
        }
    }
}
