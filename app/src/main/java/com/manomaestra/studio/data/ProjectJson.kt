package com.manomaestra.studio.data

import com.manomaestra.studio.engine.ArrowElement
import com.manomaestra.studio.engine.BadgeElement
import com.manomaestra.studio.engine.BrushKind
import com.manomaestra.studio.engine.Choreography
import com.manomaestra.studio.engine.EffectElement
import com.manomaestra.studio.engine.EffectKind
import com.manomaestra.studio.engine.Element
import com.manomaestra.studio.engine.HandElement
import com.manomaestra.studio.engine.HandStep
import com.manomaestra.studio.engine.Project
import com.manomaestra.studio.engine.Pt
import com.manomaestra.studio.engine.ShapeElement
import com.manomaestra.studio.engine.ShapeKind
import com.manomaestra.studio.engine.StepKind
import com.manomaestra.studio.engine.StrokeElement
import com.manomaestra.studio.engine.TextElement
import com.manomaestra.studio.engine.TextKind
import com.manomaestra.studio.engine.ZoomElement
import org.json.JSONArray
import org.json.JSONObject

/** Guarda y lee proyectos en JSON. */
object ProjectJson {
    fun encode(p: Project): String {
        val elements = JSONArray()
        p.elements.forEach { elements.put(element(it)) }
        val markers = JSONArray()
        p.markers.forEach { markers.put(it) }
        return JSONObject()
            .put("id", p.id)
            .put("name", p.name)
            .put("videoUri", p.videoUri)
            .put("width", p.width)
            .put("height", p.height)
            .put("durationMs", p.durationMs)
            .put("createdAt", p.createdAt)
            .put("trimStartMs", p.trimStartMs)
            .put("trimEndMs", p.trimEndMs)
            .put("markers", markers)
            .put("elements", elements)
            .toString()
    }

    fun decode(text: String): Project {
        val o = JSONObject(text)
        val duration = o.getLong("durationMs")
        val elements = o.optJSONArray("elements")
        val markers = o.optJSONArray("markers")
        return Project(
            id = o.getString("id"),
            name = o.getString("name"),
            videoUri = o.getString("videoUri"),
            width = o.getInt("width"),
            height = o.getInt("height"),
            durationMs = duration,
            createdAt = o.getLong("createdAt"),
            elements = if (elements == null) emptyList()
            else (0 until elements.length()).mapNotNull { element(elements.getJSONObject(it)) },
            markers = if (markers == null) emptyList() else (0 until markers.length()).map { markers.getLong(it) },
            trimStartMs = o.optLong("trimStartMs", 0L),
            trimEndMs = o.optLong("trimEndMs", duration)
        )
    }

    private fun pt(p: Pt): JSONArray = JSONArray().put(p.x.toDouble()).put(p.y.toDouble())

    private fun pt(a: JSONArray): Pt = Pt(a.getDouble(0).toFloat(), a.getDouble(1).toFloat())

    private fun pts(list: List<Pt>): JSONArray {
        val a = JSONArray()
        list.forEach { a.put(pt(it)) }
        return a
    }

    private fun pts(a: JSONArray?): List<Pt> =
        if (a == null) emptyList() else (0 until a.length()).map { pt(a.getJSONArray(it)) }

    private fun step(s: HandStep): JSONObject = JSONObject()
        .put("kind", s.kind.name)
        .put("target", pt(s.target))
        .put("path", pts(s.path))
        .put("color", s.color)
        .put("ms", s.ms)
        .put("brush", s.brush.name)

    private fun step(o: JSONObject): HandStep = HandStep(
        kind = StepKind.valueOf(o.getString("kind")),
        target = pt(o.getJSONArray("target")),
        path = pts(o.optJSONArray("path")),
        color = o.optInt("color", 0),
        ms = o.getLong("ms"),
        brush = BrushKind.valueOf(o.optString("brush", BrushKind.MARKER.name))
    )

    private fun element(e: Element): JSONObject {
        val o = JSONObject().put("id", e.id).put("start", e.startMs).put("dur", e.durationMs)
        when (e) {
            is HandElement -> {
                val steps = JSONArray()
                e.steps.forEach { steps.put(step(it)) }
                o.put("type", "hand").put("style", e.styleId).put("size", e.size.toDouble())
                    .put("from", pt(e.from)).put("angle", e.angle.toDouble()).put("steps", steps)
            }
            is StrokeElement -> o.put("type", "stroke").put("points", pts(e.points)).put("color", e.color)
                .put("width", e.width.toDouble()).put("brush", e.brush.name)
            is ArrowElement -> o.put("type", "arrow").put("a", pt(e.a)).put("b", pt(e.b)).put("color", e.color)
                .put("width", e.width.toDouble()).put("curved", e.curved)
            is ShapeElement -> o.put("type", "shape").put("kind", e.kind.name).put("a", pt(e.a)).put("b", pt(e.b))
                .put("color", e.color).put("width", e.width.toDouble())
            is TextElement -> o.put("type", "text").put("pos", pt(e.pos)).put("text", e.text)
                .put("kind", e.kind.name).put("color", e.color).put("size", e.size.toDouble())
            is BadgeElement -> o.put("type", "badge").put("pos", pt(e.pos)).put("number", e.number)
                .put("color", e.color).put("size", e.size.toDouble())
            is EffectElement -> o.put("type", "effect").put("pos", pt(e.pos)).put("kind", e.kind.name)
                .put("color", e.color).put("size", e.size.toDouble())
            is ZoomElement -> o.put("type", "zoom").put("center", pt(e.center)).put("scale", e.scale.toDouble())
        }
        return o
    }

    private fun element(o: JSONObject): Element? = runCatching<Element?> {
        val id = o.getString("id")
        val start = o.getLong("start")
        val dur = o.getLong("dur")
        val color = o.optInt("color", 0)
        val size = o.optDouble("size", 1.0).toFloat()
        val width = o.optDouble("width", 14.0).toFloat()
        when (o.getString("type")) {
            "hand" -> {
                val steps = o.getJSONArray("steps")
                HandElement(
                    id, start, dur, o.getString("style"), size, pt(o.getJSONArray("from")),
                    (0 until steps.length()).map { step(steps.getJSONObject(it)) },
                    o.optDouble("angle", Choreography.AUTO_ANGLE.toDouble()).toFloat()
                )
            }
            "stroke" -> StrokeElement(id, start, dur, pts(o.getJSONArray("points")), color, width, BrushKind.valueOf(o.getString("brush")))
            "arrow" -> ArrowElement(id, start, dur, pt(o.getJSONArray("a")), pt(o.getJSONArray("b")), color, width, o.optBoolean("curved", true))
            "shape" -> ShapeElement(id, start, dur, ShapeKind.valueOf(o.getString("kind")), pt(o.getJSONArray("a")), pt(o.getJSONArray("b")), color, width)
            "text" -> TextElement(id, start, dur, pt(o.getJSONArray("pos")), o.getString("text"), TextKind.valueOf(o.getString("kind")), color, size)
            "badge" -> BadgeElement(id, start, dur, pt(o.getJSONArray("pos")), o.getInt("number"), color, size)
            "effect" -> EffectElement(id, start, dur, pt(o.getJSONArray("pos")), EffectKind.valueOf(o.getString("kind")), color, size)
            "zoom" -> ZoomElement(id, start, dur, pt(o.getJSONArray("center")), o.getDouble("scale").toFloat())
            else -> null
        }
    }.getOrNull()
}
