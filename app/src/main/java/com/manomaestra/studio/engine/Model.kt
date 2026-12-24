package com.manomaestra.studio.engine

import java.util.UUID

enum class StepKind(val label: String, val defaultMs: Long) {
    TAP("Tocar", 650),
    MOVE("Señalar", 900),
    DOUBLE_TAP("Doble toque", 900),
    LONG_PRESS("Mantener", 1300),
    SWIPE("Deslizar", 900),
    DRAW("Pintar", 1500),
    COLOR("Elegir color", 900),
    WAIT("Esperar", 800)
}

enum class BrushKind(val label: String) { MARKER("Marcador"), HIGHLIGHT("Resaltador"), NEON("Neón"), SPRAY("Aerosol") }

enum class ShapeKind(val label: String) { RECT("Marco"), OVAL("Círculo"), FILL("Resaltado"), SPOTLIGHT("Foco") }

enum class TextKind(val label: String) { BUBBLE("Globo"), TITLE("Título"), CAPTION("Subtítulo"), NOTE("Nota") }

enum class EffectKind(val label: String) { RIPPLE("Ondas"), BURST("Estallido"), SPARKLE("Destellos"), CONFETTI("Confeti") }

object Palette {
    val colors: List<Int> = listOf(
        0xFFFF4D5E.toInt(), 0xFFFF9F1C.toInt(), 0xFFFFD60A.toInt(), 0xFF2EC4B6.toInt(), 0xFF2F80FF.toInt(),
        0xFF8B5CF6.toInt(), 0xFFFF5DA2.toInt(), 0xFFFFFFFF.toInt(), 0xFF15161F.toInt()
    )
    val DEFAULT: Int = colors[0]
    fun indexOf(color: Int): Int = colors.indexOf(color).coerceAtLeast(0)

    fun spacingPx(w: Int, h: Int): Float = 92f * minOf(w, h) / 1080f

    /** Posición de la muestra [index] en una paleta centrada en [center]. */
    fun target(center: Pt, index: Int, w: Int, h: Int): Pt {
        val step = spacingPx(w, h) / w
        val half = step * (colors.size - 1) / 2f
        val cx = if (half * 2f + step < 1f) center.x.coerceIn(half + step / 2f, 1f - half - step / 2f) else 0.5f
        return Pt(cx - half + step * index, center.y.coerceIn(0.05f, 0.95f))
    }
}

data class HandStep(
    val kind: StepKind,
    val target: Pt,
    val path: List<Pt> = emptyList(),
    val color: Int = 0,
    val ms: Long = kind.defaultMs,
    val brush: BrushKind = BrushKind.MARKER
)

sealed class Element {
    abstract val id: String
    abstract val startMs: Long
    abstract val durationMs: Long
    val endMs: Long get() = startMs + durationMs
}

data class HandElement(
    override val id: String,
    override val startMs: Long,
    override val durationMs: Long,
    val styleId: String,
    val size: Float,
    val from: Pt,
    val steps: List<HandStep>,
    val angle: Float = Choreography.AUTO_ANGLE,
    val fade: Boolean = true
) : Element()

data class StrokeElement(
    override val id: String,
    override val startMs: Long,
    override val durationMs: Long,
    val points: List<Pt>,
    val color: Int,
    val width: Float,
    val brush: BrushKind,
    val animate: Boolean = true
) : Element()

data class ArrowElement(
    override val id: String,
    override val startMs: Long,
    override val durationMs: Long,
    val a: Pt,
    val b: Pt,
    val color: Int,
    val width: Float,
    val curved: Boolean = true,
    val animate: Boolean = true
) : Element()

data class ShapeElement(
    override val id: String,
    override val startMs: Long,
    override val durationMs: Long,
    val kind: ShapeKind,
    val a: Pt,
    val b: Pt,
    val color: Int,
    val width: Float = 14f,
    val animate: Boolean = true
) : Element()

data class TextElement(
    override val id: String,
    override val startMs: Long,
    override val durationMs: Long,
    val pos: Pt,
    val text: String,
    val kind: TextKind,
    val color: Int,
    val size: Float = 1f
) : Element()

data class BadgeElement(
    override val id: String,
    override val startMs: Long,
    override val durationMs: Long,
    val pos: Pt,
    val number: Int,
    val color: Int,
    val size: Float = 1f
) : Element()

data class EffectElement(
    override val id: String,
    override val startMs: Long,
    override val durationMs: Long,
    val pos: Pt,
    val kind: EffectKind,
    val color: Int,
    val size: Float = 1f
) : Element()

data class ZoomElement(
    override val id: String,
    override val startMs: Long,
    override val durationMs: Long,
    val center: Pt,
    val scale: Float = 1.8f
) : Element()

data class Project(
    val id: String,
    val name: String,
    val videoUri: String,
    val width: Int,
    val height: Int,
    val durationMs: Long,
    val createdAt: Long,
    val elements: List<Element> = emptyList(),
    val markers: List<Long> = emptyList(),
    val trimStartMs: Long = 0L,
    val trimEndMs: Long = durationMs
)

fun newId(): String = UUID.randomUUID().toString().take(8)

fun Element.retimed(start: Long, duration: Long): Element = when (this) {
    is HandElement -> copy(startMs = start, durationMs = duration)
    is StrokeElement -> copy(startMs = start, durationMs = duration)
    is ArrowElement -> copy(startMs = start, durationMs = duration)
    is ShapeElement -> copy(startMs = start, durationMs = duration)
    is TextElement -> copy(startMs = start, durationMs = duration)
    is BadgeElement -> copy(startMs = start, durationMs = duration)
    is EffectElement -> copy(startMs = start, durationMs = duration)
    is ZoomElement -> copy(startMs = start, durationMs = duration)
}

fun Element.copied(newId: String, start: Long): Element = when (this) {
    is HandElement -> copy(id = newId, startMs = start)
    is StrokeElement -> copy(id = newId, startMs = start)
    is ArrowElement -> copy(id = newId, startMs = start)
    is ShapeElement -> copy(id = newId, startMs = start)
    is TextElement -> copy(id = newId, startMs = start)
    is BadgeElement -> copy(id = newId, startMs = start)
    is EffectElement -> copy(id = newId, startMs = start)
    is ZoomElement -> copy(id = newId, startMs = start)
}

fun Element.translated(d: Pt): Element = when (this) {
    is HandElement -> copy(
        from = from + d,
        steps = steps.map { s -> s.copy(target = s.target + d, path = s.path.map { it + d }) }
    )
    is StrokeElement -> copy(points = points.map { it + d })
    is ArrowElement -> copy(a = a + d, b = b + d)
    is ShapeElement -> copy(a = a + d, b = b + d)
    is TextElement -> copy(pos = (pos + d).clamped())
    is BadgeElement -> copy(pos = (pos + d).clamped())
    is EffectElement -> copy(pos = (pos + d).clamped())
    is ZoomElement -> copy(center = (center + d).clamped())
}

val Element.label: String
    get() = when (this) {
        is HandElement -> "Mano · " + steps.size + if (steps.size == 1) " paso" else " pasos"
        is StrokeElement -> brush.label
        is ArrowElement -> "Flecha"
        is ShapeElement -> kind.label
        is TextElement -> text.replace('\n', ' ')
        is BadgeElement -> "Paso $number"
        is EffectElement -> kind.label
        is ZoomElement -> "Zoom"
    }

val Element.tint: Int
    get() = when (this) {
        is HandElement -> 0xFFFF6B4A.toInt()
        is StrokeElement -> 0xFFE5549B.toInt()
        is ArrowElement -> 0xFF3B9BFF.toInt()
        is ShapeElement -> 0xFF7C6CF2.toInt()
        is TextElement -> 0xFF1FA98A.toInt()
        is BadgeElement -> 0xFFD98A00.toInt()
        is EffectElement -> 0xFFB24FD0.toInt()
        is ZoomElement -> 0xFF56627E.toInt()
    }
