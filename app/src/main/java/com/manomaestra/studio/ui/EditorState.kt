package com.manomaestra.studio.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.manomaestra.studio.R
import com.manomaestra.studio.data.ProjectStore
import com.manomaestra.studio.engine.ArrowElement
import com.manomaestra.studio.engine.BadgeElement
import com.manomaestra.studio.engine.BrushKind
import com.manomaestra.studio.engine.Choreography
import com.manomaestra.studio.engine.EffectElement
import com.manomaestra.studio.engine.EffectKind
import com.manomaestra.studio.engine.Element
import com.manomaestra.studio.engine.HandElement
import com.manomaestra.studio.engine.HandStep
import com.manomaestra.studio.engine.Palette
import com.manomaestra.studio.engine.Project
import com.manomaestra.studio.engine.Pt
import com.manomaestra.studio.engine.ShapeElement
import com.manomaestra.studio.engine.ShapeKind
import com.manomaestra.studio.engine.StepKind
import com.manomaestra.studio.engine.StrokeElement
import com.manomaestra.studio.engine.TextElement
import com.manomaestra.studio.engine.TextKind
import com.manomaestra.studio.engine.ZoomElement
import com.manomaestra.studio.engine.copied
import com.manomaestra.studio.engine.newId
import com.manomaestra.studio.engine.retimed
import com.manomaestra.studio.engine.translated
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

enum class Tool(val label: String, val icon: Int, val hint: String) {
    GUIDE("Guiado", R.drawable.ic_guide, "Toca donde hay que pulsar: mano, número y globo salen solos."),
    HAND("Mano", R.drawable.ic_hand, "Toca el video y la mano irá hasta ahí."),
    PAINT("Pintar", R.drawable.ic_brush, "Dibuja con el dedo sobre el video."),
    ARROW("Flecha", R.drawable.ic_arrow, "Arrastra desde la cola hasta la punta."),
    SHAPE("Forma", R.drawable.ic_highlight, "Arrastra para rodear la zona."),
    SPOT("Foco", R.drawable.ic_spot, "Arrastra sobre lo que quieres iluminar."),
    TEXT("Texto", R.drawable.ic_text, "Toca donde quieres el texto."),
    ZOOM("Zoom", R.drawable.ic_zoom, "Toca el punto al que acercar la cámara."),
    EFFECT("Efecto", R.drawable.ic_effect, "Toca donde quieres el efecto.")
}

sealed interface Mode {
    data object Idle : Mode
    data object Trim : Mode
    data class Place(val tool: Tool) : Mode
    data class Steps(val handId: String) : Mode
}

val StepKind.needsDrag: Boolean get() = this == StepKind.SWIPE || this == StepKind.DRAW
val StepKind.usesColor: Boolean get() = this == StepKind.DRAW || this == StepKind.COLOR

private const val FOREVER = Long.MAX_VALUE / 4
private const val DRAFT = "draft"

/** Estado del editor: proyecto, instante, selección, herramienta e historial. */
class EditorState(initial: Project, private val store: ProjectStore, initialStyle: String) {
    var project by mutableStateOf(initial)
        private set
    var time by mutableLongStateOf(initial.trimStartMs)
    var playing by mutableStateOf(false)
    var selectedId by mutableStateOf<String?>(null)
    var mode by mutableStateOf<Mode>(Mode.Idle)
    var draft by mutableStateOf<Element?>(null)
        private set
    var canUndo by mutableStateOf(false)
        private set

    /** Punto donde se pidió un texto nuevo, mientras se escribe. */
    var textAnchor by mutableStateOf<Pt?>(null)

    var styleId by mutableStateOf(initialStyle)
    var color by mutableIntStateOf(Palette.DEFAULT)
    var stepKind by mutableStateOf(StepKind.TAP)
    var brush by mutableStateOf(BrushKind.MARKER)
    var shape by mutableStateOf(ShapeKind.RECT)
    var textKind by mutableStateOf(TextKind.BUBBLE)
    var effect by mutableStateOf(EffectKind.BURST)
    var zoomScale by mutableFloatStateOf(1.8f)
    var guideZoom by mutableStateOf(false)

    private val history = ArrayDeque<List<Element>>()
    private var gestureFrom = Pt(0f, 0f)
    private val trail = ArrayList<Pt>()
    private var grabbed: Element? = null
    private var grabbedMoved = false

    val selected: Element? get() = find(selectedId)

    fun find(id: String?): Element? = project.elements.firstOrNull { it.id == id }

    // ---- Historial y guardado ----

    /** Guarda los elementos actuales para poder deshacer. */
    fun checkpoint() {
        history.addLast(project.elements)
        if (history.size > 80) history.removeFirst()
        canUndo = true
    }

    fun persist() {
        store.save(project)
    }

    private fun setElements(elements: List<Element>) {
        project = project.copy(elements = elements)
    }

    private fun commit(elements: List<Element>) {
        checkpoint()
        setElements(elements)
        persist()
    }

    fun undo() {
        val previous = history.removeLastOrNull() ?: return
        setElements(previous)
        persist()
        canUndo = history.isNotEmpty()
        if (selected == null) selectedId = null
        val steps = mode as? Mode.Steps
        if (steps != null && find(steps.handId) == null) mode = Mode.Idle
    }

    // ---- Cambios a elementos ----

    private fun add(element: Element) {
        commit(project.elements + element)
    }

    fun replace(element: Element) {
        commit(project.elements.map { if (it.id == element.id) element else it })
    }

    /** Cambia un elemento sin crear un paso de deshacer (mientras se arrastra). */
    fun preview(element: Element) {
        setElements(project.elements.map { if (it.id == element.id) element else it })
    }

    fun delete(id: String) {
        commit(project.elements.filterNot { it.id == id })
        if (selectedId == id) selectedId = null
        if ((mode as? Mode.Steps)?.handId == id) mode = Mode.Idle
    }

    private fun window(length: Long): Pair<Long, Long> {
        val start = min(time, (project.durationMs - 500L).coerceAtLeast(0L))
        return start to fit(start, length)
    }

    private fun fit(start: Long, length: Long): Long =
        min(length, project.durationMs - start).coerceAtLeast(500L)

    /** Avanza un poco para que lo recién puesto se vea terminado. */
    private fun reveal(element: Element) {
        time = (element.startMs + min(700L, element.durationMs - 100L)).coerceIn(0L, project.durationMs)
    }

    private fun place(element: Element, keepTool: Boolean = false) {
        add(element)
        reveal(element)
        if (keepTool) {
            selectedId = null
        } else {
            selectedId = element.id
            mode = Mode.Idle
        }
    }

    private fun showEndOf(hand: HandElement) {
        time = (hand.startMs + Choreography.totalMs(hand) - 1L).coerceIn(0L, project.durationMs)
    }

    /** Al elegir color, el dedo va a la muestra dentro de una paleta centrada en el toque. */
    private fun aim(kind: StepKind, p: Pt): Pt =
        if (kind == StepKind.COLOR) Palette.target(p, Palette.indexOf(color), project.width, project.height) else p

    private fun newHand(tap: Pt, kind: StepKind, path: List<Pt>): HandElement {
        val target = aim(kind, tap)
        val start = window(1000L).first
        val from = Pt(
            if (target.x > 0.72f) target.x - 0.22f else target.x + 0.22f,
            if (target.y > 0.7f) target.y - 0.2f else target.y + 0.24f
        ).clamped()
        val step = HandStep(kind, target, path, if (kind.usesColor) color else 0, brush = brush)
        val hand = HandElement(newId(), start, 10_000L, styleId, 0.25f, from, listOf(step))
        return hand.copy(durationMs = fit(start, Choreography.totalMs(hand) + 900L))
    }

    /** Paso completo: la mano pulsa y aparecen el número y un globo explicativo. */
    private fun placeGuide(p: Pt) {
        val hand = newHand(p, StepKind.TAP, emptyList())
        val start = hand.startMs
        val duration = fit(start, max(hand.durationMs, 2800L))
        val number = project.elements.count { it is BadgeElement } + 1
        val side = if (p.x < 0.2f) 0.13f else -0.13f
        val bubble = TextElement(newId(), start, duration, p, "Toca aquí", TextKind.BUBBLE, color)
        val added = ArrayList<Element>()
        if (guideZoom) added.add(ZoomElement(newId(), start, duration, p, 1.5f))
        added.add(hand.copy(durationMs = duration))
        added.add(BadgeElement(newId(), start, duration, Pt(p.x + side, p.y + 0.015f).clamped(), number, color))
        added.add(bubble)
        commit(project.elements + added)
        showEndOf(hand)
        selectedId = bubble.id
        mode = Mode.Idle
    }

    /** Añade un movimiento; si la mano está libre, ocurre en el instante actual. */
    fun addStep(handId: String, tap: Pt, path: List<Pt>, kind: StepKind = stepKind) {
        val hand = find(handId) as? HandElement ?: return
        val target = aim(kind, tap)
        val end = Choreography.endPosition(hand)
        val approach = Choreography.approachMs(end, path.firstOrNull() ?: target)
        val gap = time - hand.startMs - Choreography.totalMs(hand) - approach
        val steps = ArrayList(hand.steps)
        if (gap > 150L) steps.add(HandStep(StepKind.WAIT, end, ms = gap))
        steps.add(HandStep(kind, target, path, if (kind.usesColor) color else 0, brush = brush))
        val next = hand.copy(steps = steps)
        val total = Choreography.totalMs(next)
        replace(next.copy(durationMs = fit(next.startMs, max(next.durationMs, total + 700L))))
        showEndOf(next)
    }

    fun removeLastStep(handId: String) {
        val hand = find(handId) as? HandElement ?: return
        var steps = hand.steps.dropLast(1)
        while (steps.lastOrNull()?.kind == StepKind.WAIT) steps = steps.dropLast(1)
        if (steps.isEmpty()) {
            delete(handId)
        } else {
            val next = hand.copy(steps = steps)
            replace(next)
            showEndOf(next)
        }
    }

    fun duplicate(element: Element) {
        val start = min(element.endMs, project.durationMs - 500L).coerceAtLeast(0L)
        val moved = element.copied(newId(), start).translated(Pt(0.04f, 0.03f))
        val clone = moved.retimed(start, fit(start, moved.durationMs))
        add(clone)
        selectedId = clone.id
        reveal(clone)
    }

    fun startHere(element: Element) {
        val start = min(time, project.durationMs - 500L).coerceAtLeast(0L)
        replace(element.retimed(start, fit(start, element.durationMs)))
    }

    fun lengthen(element: Element, delta: Long) {
        val wanted = (element.durationMs + delta).coerceAtLeast(400L)
        val limit = (project.durationMs - element.startMs).coerceAtLeast(400L)
        replace(element.retimed(element.startMs, min(wanted, limit)))
    }

    fun colorOf(element: Element): Int? = when (element) {
        is StrokeElement -> element.color
        is ArrowElement -> element.color
        is ShapeElement -> if (element.kind == ShapeKind.SPOTLIGHT) null else element.color
        is TextElement -> element.color
        is BadgeElement -> element.color
        is EffectElement -> element.color
        is HandElement -> element.steps.firstOrNull { it.kind.usesColor }?.color
        is ZoomElement -> null
    }

    fun recolor(element: Element, value: Int) {
        color = value
        val next: Element = when (element) {
            is StrokeElement -> element.copy(color = value)
            is ArrowElement -> element.copy(color = value)
            is ShapeElement -> element.copy(color = value)
            is TextElement -> element.copy(color = value)
            is BadgeElement -> element.copy(color = value)
            is EffectElement -> element.copy(color = value)
            is HandElement -> element.copy(
                steps = element.steps.map { if (it.kind.usesColor) it.copy(color = value) else it }
            )
            is ZoomElement -> element
        }
        replace(next)
    }

    /** Tamaño relativo: 1 es el normal. */
    fun factorOf(element: Element): Float = when (element) {
        is HandElement -> element.size / 0.25f
        is StrokeElement -> element.width / 14f
        is ArrowElement -> element.width / 14f
        is ShapeElement -> element.width / 14f
        is TextElement -> element.size
        is BadgeElement -> element.size
        is EffectElement -> element.size
        is ZoomElement -> (element.scale - 1f) / 0.8f
    }

    fun resize(element: Element, factor: Float) {
        val next: Element = when (element) {
            is HandElement -> element.copy(size = 0.25f * factor)
            is StrokeElement -> element.copy(width = 14f * factor)
            is ArrowElement -> element.copy(width = 14f * factor)
            is ShapeElement -> element.copy(width = 14f * factor)
            is TextElement -> element.copy(size = factor)
            is BadgeElement -> element.copy(size = factor)
            is EffectElement -> element.copy(size = factor)
            is ZoomElement -> element.copy(scale = 1f + 0.8f * factor)
        }
        replace(next)
    }

    // ---- Proyecto ----

    fun toggleMarker() {
        val near = project.markers.firstOrNull { abs(it - time) < 300L }
        val markers = if (near != null) project.markers - near else (project.markers + time).sorted()
        project = project.copy(markers = markers)
        persist()
    }

    fun trimStartHere() {
        project = project.copy(trimStartMs = min(time, project.trimEndMs - 500L).coerceAtLeast(0L))
        persist()
    }

    fun trimEndHere() {
        project = project.copy(trimEndMs = max(time, project.trimStartMs + 500L).coerceAtMost(project.durationMs))
        persist()
    }

    fun resetTrim() {
        project = project.copy(trimStartMs = 0L, trimEndMs = project.durationMs)
        persist()
    }

    fun rename(name: String) {
        if (name.isBlank()) return
        project = project.copy(name = name.trim())
        persist()
    }

    fun addText(text: String) {
        val anchor = textAnchor ?: return
        textAnchor = null
        if (text.isBlank()) return
        val (start, duration) = window(2800L)
        place(TextElement(newId(), start, duration, anchor, text.trim(), textKind, color))
    }

    // ---- Gestos sobre el video ----

    fun touchDown(p: Pt) {
        playing = false
        gestureFrom = p
        trail.clear()
        trail.add(p.clamped())
        draft = null
        grabbed = null
        grabbedMoved = false
        if (mode == Mode.Idle) {
            grabbed = hitTest(p)
            grabbed?.let { selectedId = it.id }
        }
    }

    fun touchMove(p: Pt) {
        if (trail.isEmpty() || trail.last().dist(p) > 0.004f) trail.add(p.clamped())
        val current = mode
        if (current is Mode.Place) {
            draft = draftFor(current.tool, p)
        } else if (current is Mode.Steps) {
            if (stepKind.needsDrag) draft = sketch()
        } else {
            val original = grabbed ?: return
            if (!grabbedMoved) {
                checkpoint()
                grabbedMoved = true
            }
            preview(original.translated(p - gestureFrom))
        }
    }

    fun touchUp(p: Pt, moved: Boolean) {
        draft = null
        val current = mode
        if (current is Mode.Place) {
            finish(current.tool, p.clamped(), moved)
        } else if (current is Mode.Steps) {
            if (!stepKind.needsDrag) addStep(current.handId, p.clamped(), emptyList())
            else if (moved && trail.size > 1) addStep(current.handId, trail.last(), trail.toList())
        } else if (grabbedMoved) {
            persist()
        } else if (!moved && grabbed == null) {
            selectedId = null
        }
        grabbed = null
    }

    private fun sketch(): StrokeElement =
        StrokeElement(DRAFT, 0L, FOREVER, trail.toList(), color, 14f, brush, animate = false)

    private fun draftFor(tool: Tool, p: Pt): Element? = when (tool) {
        Tool.PAINT -> sketch()
        Tool.ARROW -> ArrowElement(DRAFT, 0L, FOREVER, gestureFrom, p, color, 14f, animate = false)
        Tool.SHAPE -> ShapeElement(DRAFT, 0L, FOREVER, shape, gestureFrom, p, color, animate = false)
        Tool.SPOT -> ShapeElement(DRAFT, 0L, FOREVER, ShapeKind.SPOTLIGHT, gestureFrom, p, color, animate = false)
        Tool.HAND -> if (stepKind.needsDrag) sketch() else null
        else -> null
    }

    private fun finish(tool: Tool, p: Pt, moved: Boolean) {
        when (tool) {
            Tool.GUIDE -> placeGuide(p)
            Tool.HAND -> {
                if (stepKind.needsDrag && (!moved || trail.size < 2)) return
                val path = if (stepKind.needsDrag) trail.toList() else emptyList()
                val hand = newHand(path.lastOrNull() ?: p, stepKind, path)
                add(hand)
                selectedId = hand.id
                mode = Mode.Steps(hand.id)
                showEndOf(hand)
            }
            Tool.PAINT -> if (moved && trail.size > 1) {
                val (start, duration) = window(3000L)
                place(StrokeElement(newId(), start, duration, trail.toList(), color, 14f, brush), keepTool = true)
            }
            Tool.ARROW -> if (gestureFrom.dist(p) > 0.04f) {
                val (start, duration) = window(2500L)
                place(ArrowElement(newId(), start, duration, gestureFrom, p, color, 14f))
            }
            Tool.SHAPE, Tool.SPOT -> {
                val kind = if (tool == Tool.SPOT) ShapeKind.SPOTLIGHT else shape
                val dragged = moved && gestureFrom.dist(p) > 0.04f
                val a = if (dragged) gestureFrom else Pt(p.x - 0.14f, p.y - 0.05f)
                val b = if (dragged) p else Pt(p.x + 0.14f, p.y + 0.05f)
                val (start, duration) = window(2500L)
                place(ShapeElement(newId(), start, duration, kind, a, b, color))
            }
            Tool.TEXT -> textAnchor = p
            Tool.ZOOM -> {
                val (start, duration) = window(2800L)
                place(ZoomElement(newId(), start, duration, p, zoomScale))
            }
            Tool.EFFECT -> {
                val (start, duration) = window(1600L)
                place(EffectElement(newId(), start, duration, p, effect, color))
            }
        }
    }

    private fun hitTest(p: Pt): Element? {
        val active = project.elements.filter { time >= it.startMs && time < it.endMs && it !is ZoomElement }
        val ordered = active.filterNot { it is HandElement } + active.filterIsInstance<HandElement>()
        return ordered.lastOrNull { contains(it, p) }
    }

    private fun contains(element: Element, p: Pt): Boolean {
        val w = project.width.toFloat()
        val h = project.height.toFloat()
        val unit = min(w, h)
        fun distance(a: Pt, b: Pt): Float {
            val px = p.x * w
            val py = p.y * h
            val ax = a.x * w
            val ay = a.y * h
            val dx = b.x * w - ax
            val dy = b.y * h - ay
            val length = dx * dx + dy * dy
            val k = if (length == 0f) 0f else (((px - ax) * dx + (py - ay) * dy) / length).coerceIn(0f, 1f)
            return hypot(px - ax - dx * k, py - ay - dy * k)
        }
        return when (element) {
            is HandElement -> {
                // El cuerpo de la mano queda "detrás" de la yema, girado según su ángulo.
                val frame = Choreography.frame(element, time) ?: return false
                val size = element.size * unit
                val radians = frame.angle * PI.toFloat() / 180f
                val cx = frame.tip.x * w - sin(radians) * size * 0.45f
                val cy = frame.tip.y * h + cos(radians) * size * 0.45f
                hypot(p.x * w - cx, p.y * h - cy) < size * 0.55f
            }
            is StrokeElement -> element.points.indices.any { i ->
                distance(element.points[i], element.points[max(0, i - 1)]) < unit * 0.05f
            }
            is ArrowElement -> distance(element.a, element.b) < unit * 0.07f
            is ShapeElement ->
                p.x in min(element.a.x, element.b.x) - 0.02f..max(element.a.x, element.b.x) + 0.02f &&
                    p.y in min(element.a.y, element.b.y) - 0.02f..max(element.a.y, element.b.y) + 0.02f
            is TextElement -> {
                val dx = abs(p.x - element.pos.x) * w
                val dy = (p.y - element.pos.y) * h
                val above = if (element.kind == TextKind.BUBBLE) 0.17f else 0.08f
                dx < unit * 0.3f * element.size && dy > -unit * above * element.size &&
                    dy < unit * 0.08f * element.size
            }
            is BadgeElement -> distance(element.pos, element.pos) < unit * 0.08f * element.size
            is EffectElement -> distance(element.pos, element.pos) < unit * 0.15f * element.size
            is ZoomElement -> false
        }
    }
}
