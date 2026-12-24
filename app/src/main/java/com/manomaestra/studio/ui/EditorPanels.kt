package com.manomaestra.studio.ui

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.manomaestra.studio.R
import com.manomaestra.studio.data.CustomHands
import com.manomaestra.studio.data.Media
import com.manomaestra.studio.data.Prefs
import com.manomaestra.studio.engine.BadgeElement
import com.manomaestra.studio.engine.BrushKind
import com.manomaestra.studio.engine.Choreography
import com.manomaestra.studio.engine.EffectKind
import com.manomaestra.studio.engine.Element
import com.manomaestra.studio.engine.HandElement
import com.manomaestra.studio.engine.HandStyles
import com.manomaestra.studio.engine.ShapeElement
import com.manomaestra.studio.engine.ShapeKind
import com.manomaestra.studio.engine.StepKind
import com.manomaestra.studio.engine.TextElement
import com.manomaestra.studio.engine.TextKind
import com.manomaestra.studio.engine.ZoomElement
import com.manomaestra.studio.engine.label
import kotlin.math.abs

/** Panel inferior: cambia según la herramienta, la secuencia o el elemento elegido. */
@Composable
fun EditorPanel(state: EditorState, onEditText: (TextElement) -> Unit, modifier: Modifier = Modifier) {
    val mode = state.mode
    val selected = state.selected
    val scroll = remember(mode, selected?.id) { ScrollState(0) }
    Column(
        modifier
            .clip(RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp))
            .background(Tone.Panel)
            .verticalScroll(scroll)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(9.dp)
    ) {
        when {
            mode == Mode.Trim -> TrimPanel(state)
            mode is Mode.Place -> PlacePanel(state, mode.tool)
            mode is Mode.Steps -> StepsPanel(state, mode.handId)
            selected != null -> Inspector(state, selected, onEditText)
            else -> ToolDock(state)
        }
    }
}

@Composable
private fun ToolDock(state: EditorState) {
    val rows = Tool.entries.chunked(5)
    rows.forEachIndexed { index, tools ->
        Row(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
            tools.forEach { tool ->
                val guide = tool == Tool.GUIDE
                ToolButton(
                    tool.icon, tool.label, Modifier.weight(1f),
                    tint = if (guide) Color.White else Tone.Cloud,
                    background = if (guide) Tone.Coral else Tone.PanelHi
                ) {
                    state.selectedId = null
                    state.playing = false
                    state.mode = Mode.Place(tool)
                }
            }
            if (index == rows.lastIndex) {
                ToolButton(R.drawable.ic_trim, "Recortar", Modifier.weight(1f)) {
                    state.selectedId = null
                    state.mode = Mode.Trim
                }
            }
        }
    }
}

@Composable
private fun PanelHeader(title: String, hint: String, action: String = "Listo", onAction: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(hint, style = MaterialTheme.typography.bodySmall, color = Tone.Muted, maxLines = 2)
        }
        Pill(action, true, onClick = onAction)
    }
}

@Composable
private fun PlacePanel(state: EditorState, tool: Tool) {
    val context = LocalContext.current
    PanelHeader(if (tool == Tool.GUIDE) "Paso guiado" else tool.label, tool.hint) { state.mode = Mode.Idle }
    when (tool) {
        Tool.GUIDE -> {
            SwitchRow("Acercar la cámara", "Zoom suave hacia el punto", state.guideZoom) { state.guideZoom = it }
            ColorDots(state.color) { state.color = it }
        }
        Tool.HAND -> {
            StepKinds(state)
            HandStrip(state.styleId) {
                state.styleId = it
                Prefs.setHandStyle(context, it)
            }
            if (state.stepKind.usesColor) ColorDots(state.color) { state.color = it }
        }
        Tool.PAINT -> {
            Brushes(state)
            ColorDots(state.color) { state.color = it }
        }
        Tool.ARROW -> ColorDots(state.color) { state.color = it }
        Tool.SHAPE -> {
            PillRow {
                listOf(ShapeKind.RECT, ShapeKind.OVAL, ShapeKind.FILL).forEach {
                    Pill(it.label, state.shape == it) { state.shape = it }
                }
            }
            ColorDots(state.color) { state.color = it }
        }
        Tool.SPOT -> Unit
        Tool.TEXT -> {
            PillRow { TextKind.entries.forEach { Pill(it.label, state.textKind == it) { state.textKind = it } } }
            ColorDots(state.color) { state.color = it }
        }
        Tool.ZOOM -> PillRow {
            ZOOMS.forEach { Pill("$it×", state.zoomScale == it) { state.zoomScale = it } }
        }
        Tool.EFFECT -> {
            PillRow { EffectKind.entries.forEach { Pill(it.label, state.effect == it) { state.effect = it } } }
            ColorDots(state.color) { state.color = it }
        }
    }
}

private val ZOOMS = listOf(1.4f, 1.8f, 2.4f, 3f)

@Composable
private fun StepKinds(state: EditorState) {
    PillRow {
        StepKind.entries.filter { it != StepKind.WAIT }.forEach {
            Pill(it.label, state.stepKind == it) { state.stepKind = it }
        }
    }
}

@Composable
private fun Brushes(state: EditorState) {
    PillRow { BrushKind.entries.forEach { Pill(it.label, state.brush == it) { state.brush = it } } }
}

@Composable
private fun HandStrip(selected: String, onPick: (String) -> Unit) {
    val ids = HandStyles.all.map { it.id } + CustomHands.list().map { it.id }
    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        items(ids, key = { it }) { id ->
            val active = id == selected
            HandPreview(
                id,
                Modifier
                    .size(46.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(if (active) Tone.Line else Tone.PanelHi)
                    .border(2.dp, if (active) Tone.Coral else Color.Transparent, RoundedCornerShape(14.dp))
                    .clickable { onPick(id) }
                    .padding(3.dp),
                animated = false
            )
        }
    }
}

@Composable
private fun StepsPanel(state: EditorState, handId: String) {
    val hand = state.find(handId) as? HandElement
    if (hand == null) {
        LaunchedEffect(handId) { state.mode = Mode.Idle }
        return
    }
    val kind = state.stepKind
    val hint = when {
        kind.needsDrag -> "Arrastra sobre el video para marcar el recorrido."
        kind == StepKind.COLOR -> "Toca donde quieres que aparezca la paleta."
        else -> "Toca el video y la mano irá hasta allí."
    }
    val count = hand.steps.size
    PanelHeader("Secuencia · $count " + if (count == 1) "paso" else "pasos", hint) {
        state.selectedId = handId
        state.mode = Mode.Idle
    }
    StepKinds(state)
    if (kind == StepKind.DRAW) Brushes(state)
    if (kind.usesColor) ColorDots(state.color) { state.color = it }
    PillRow {
        Pill("▶ Ver secuencia", false) {
            state.time = hand.startMs
            state.playing = true
        }
        Pill("+ Pausa", false) {
            state.addStep(handId, Choreography.endPosition(hand), emptyList(), StepKind.WAIT)
        }
        Pill("Quitar último", false) { state.removeLastStep(handId) }
    }
}

private val DIRECTIONS = listOf(
    Choreography.AUTO_ANGLE to "Auto",
    0f to "↑",
    -45f to "↖",
    45f to "↗",
    -90f to "←",
    90f to "→",
    180f to "↓"
)

@Composable
private fun Inspector(state: EditorState, element: Element, onEditText: (TextElement) -> Unit) {
    PanelHeader(
        element.label,
        "${Media.preciseClock(element.startMs)} – ${Media.preciseClock(element.endMs)} · arrástralo para moverlo",
        "Cerrar"
    ) { state.selectedId = null }

    Row(
        Modifier.horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        if (element is HandElement) {
            ToolButton(R.drawable.ic_sequence, "Pasos", tint = Tone.Coral) {
                state.playing = false
                state.time = (element.startMs + Choreography.totalMs(element) - 1L).coerceIn(0L, state.project.durationMs)
                state.mode = Mode.Steps(element.id)
            }
        }
        if (element is TextElement) {
            ToolButton(R.drawable.ic_text, "Escribir", tint = Tone.Mint) { onEditText(element) }
        }
        ToolButton(R.drawable.ic_flag, "Desde aquí") { state.startHere(element) }
        ToolButton(R.drawable.ic_copy, "Duplicar") { state.duplicate(element) }
        ToolButton(R.drawable.ic_delete, "Borrar", tint = Tone.Coral) { state.delete(element.id) }
    }

    PillRow {
        Pill("−0,5 s", false) { state.lengthen(element, -500L) }
        Pill("+0,5 s", false) { state.lengthen(element, 500L) }
        if (element is ZoomElement) {
            ZOOMS.forEach { Pill("$it×", abs(element.scale - it) < 0.05f) { state.replace(element.copy(scale = it)) } }
        } else if (!(element is ShapeElement && element.kind == ShapeKind.SPOTLIGHT)) {
            val factor = state.factorOf(element)
            listOf("S" to 0.72f, "M" to 1f, "L" to 1.4f).forEach { (name, value) ->
                Pill(name, abs(factor - value) < 0.08f) { state.resize(element, value) }
            }
        }
        if (element is BadgeElement) {
            Pill("Nº −", false) { state.replace(element.copy(number = (element.number - 1).coerceAtLeast(1))) }
            Pill("Nº +", false) { state.replace(element.copy(number = element.number + 1)) }
        }
        if (element is HandElement) {
            val index = DIRECTIONS.indexOfFirst { it.first == element.angle }.coerceAtLeast(0)
            Pill("Apunta: " + DIRECTIONS[index].second, false) {
                state.replace(element.copy(angle = DIRECTIONS[(index + 1) % DIRECTIONS.size].first))
            }
        }
    }

    if (element is HandElement) {
        HandStrip(element.styleId) { state.replace(element.copy(styleId = it)) }
    }
    state.colorOf(element)?.let { current -> ColorDots(current) { state.recolor(element, it) } }
}

@Composable
private fun TrimPanel(state: EditorState) {
    PanelHeader("Recortar", "Mueve la línea de tiempo y marca dónde empieza y dónde acaba.") {
        state.mode = Mode.Idle
    }
    Text(
        "Se exporta de ${Media.preciseClock(state.project.trimStartMs)} a ${Media.preciseClock(state.project.trimEndMs)}",
        style = MaterialTheme.typography.bodyMedium
    )
    PillRow {
        Pill("Empieza aquí", false) { state.trimStartHere() }
        Pill("Acaba aquí", false) { state.trimEndHere() }
        Pill("Todo el video", false) { state.resetTrim() }
    }
}
