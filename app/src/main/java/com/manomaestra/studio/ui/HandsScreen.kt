package com.manomaestra.studio.ui

import android.graphics.Bitmap
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.manomaestra.studio.R
import com.manomaestra.studio.data.CustomHands
import com.manomaestra.studio.data.HandImport
import com.manomaestra.studio.data.Prefs
import com.manomaestra.studio.engine.HandStyles
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Galería de manos: elegir, importar y borrar. */
@Composable
fun HandsScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var selected by remember { mutableStateOf(Prefs.handStyle(context)) }
    var customs by remember { mutableStateOf(CustomHands.list()) }
    var importing by remember { mutableStateOf<Bitmap?>(null) }
    BackHandler(onBack = onBack)

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) {
            scope.launch {
                val bitmap = withContext(Dispatchers.IO) { HandImport.load(context, uri) }
                if (bitmap == null) {
                    Toast.makeText(context, "No se pudo abrir esa imagen", Toast.LENGTH_LONG).show()
                } else {
                    importing = bitmap
                }
            }
        }
    }

    fun choose(id: String) {
        selected = id
        Prefs.setHandStyle(context, id)
    }

    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        ScreenHeader("Manos animadas", onBack)
        LazyVerticalGrid(
            columns = GridCells.Adaptive(100.dp),
            modifier = Modifier.weight(1f).navigationBarsPadding(),
            contentPadding = PaddingValues(16.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                Text(
                    "Toca una para usarla. Todas señalan y pulsan.",
                    style = MaterialTheme.typography.bodySmall, color = Tone.Muted
                )
            }
            items(HandStyles.all, key = { it.id }) { style ->
                HandTile(style.id, style.name, selected == style.id, onClick = { choose(style.id) })
            }
            items(customs, key = { it.id }) { hand ->
                HandTile(hand.id, hand.name, selected == hand.id, onClick = { choose(hand.id) }) {
                    CustomHands.delete(hand.id)
                    customs = CustomHands.list()
                    if (selected == hand.id) choose(HandStyles.all.first().id)
                }
            }
            item {
                Column(
                    Modifier
                        .aspectRatio(0.82f)
                        .clip(RoundedCornerShape(22.dp))
                        .border(2.dp, Tone.Line, RoundedCornerShape(22.dp))
                        .clickable { picker.launch("image/*") }
                        .padding(8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    Text("+", style = MaterialTheme.typography.headlineMedium, color = Tone.Coral)
                    Text(
                        "Importar mi mano", style = MaterialTheme.typography.labelMedium,
                        textAlign = TextAlign.Center
                    )
                }
            }
        }
    }

    importing?.let { source ->
        ImportDialog(source, onDismiss = { importing = null }) { bitmap, x, y ->
            CustomHands.add(bitmap, x, y)
            customs = CustomHands.list()
            customs.lastOrNull()?.let { choose(it.id) }
            importing = null
        }
    }
}

@Composable
private fun HandTile(id: String, name: String, selected: Boolean, onClick: () -> Unit, onDelete: (() -> Unit)? = null) {
    Box(
        Modifier
            .aspectRatio(0.82f)
            .clip(RoundedCornerShape(22.dp))
            .background(if (selected) Tone.PanelHi else Tone.Panel)
            .border(2.dp, if (selected) Tone.Coral else Color.Transparent, RoundedCornerShape(22.dp))
            .clickable(onClick = onClick)
    ) {
        Column(Modifier.fillMaxSize().padding(8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            HandPreview(id, Modifier.weight(1f).fillMaxWidth(), animated = selected)
            Text(name, style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (onDelete != null) {
            IconButton(onClick = onDelete, modifier = Modifier.align(Alignment.TopEnd).size(34.dp)) {
                Icon(painterResource(R.drawable.ic_delete), "Borrar", Modifier.size(18.dp), tint = Tone.Muted)
            }
        }
    }
}

/** Quita el fondo y marca dónde está la yema del dedo. */
@Composable
private fun ImportDialog(source: Bitmap, onDismiss: () -> Unit, onSave: (Bitmap, Float, Float) -> Unit) {
    var removeWhite by remember { mutableStateOf(true) }
    val prepared by produceState<Bitmap?>(null, source, removeWhite) {
        value = withContext(Dispatchers.Default) { HandImport.prepare(source, removeWhite) }
    }
    var tip by remember(prepared) { mutableStateOf(prepared?.let { HandImport.tipOf(it) } ?: (0.5f to 0.05f)) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Importar mano") },
        text = {
            Column {
                Text("Toca la yema del dedo que señala.", style = MaterialTheme.typography.bodySmall, color = Tone.Muted)
                BoxWithConstraints(
                    Modifier.padding(vertical = 8.dp).fillMaxWidth().height(230.dp)
                        .clip(RoundedCornerShape(16.dp)).background(Color(0xFF3A3F5C)),
                    contentAlignment = Alignment.Center
                ) {
                    val bitmap = prepared
                    if (bitmap != null) {
                        val aspect = bitmap.width.toFloat() / bitmap.height
                        val boxWidth = if (maxHeight * aspect < maxWidth) maxHeight * aspect else maxWidth
                        val boxHeight = boxWidth / aspect
                        Box(
                            Modifier.size(boxWidth, boxHeight).pointerInput(bitmap) {
                                detectTapGestures { tip = (it.x / size.width) to (it.y / size.height) }
                            }
                        ) {
                            val image = remember(bitmap) { bitmap.asImageBitmap() }
                            Image(image, null, Modifier.fillMaxSize(), contentScale = ContentScale.FillBounds)
                            Canvas(Modifier.fillMaxSize()) {
                                val at = Offset(tip.first * size.width, tip.second * size.height)
                                drawCircle(Color.White, 11.dp.toPx(), at, style = Stroke(3.dp.toPx()))
                                drawCircle(Tone.Coral, 5.dp.toPx(), at)
                            }
                        }
                    }
                }
                SwitchRow("Quitar fondo blanco", "Para dibujos sobre fondo claro", removeWhite) { removeWhite = it }
            }
        },
        confirmButton = {
            TextButton(onClick = { prepared?.let { onSave(it, tip.first, tip.second) } }) { Text("Guardar") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancelar") } }
    )
}
