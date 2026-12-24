package com.manomaestra.studio.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.manomaestra.studio.R
import com.manomaestra.studio.data.CustomHands
import com.manomaestra.studio.engine.BadgeElement
import com.manomaestra.studio.engine.EffectElement
import com.manomaestra.studio.engine.EffectKind
import com.manomaestra.studio.engine.Element
import com.manomaestra.studio.engine.HandElement
import com.manomaestra.studio.engine.HandPainter
import com.manomaestra.studio.engine.HandPose
import com.manomaestra.studio.engine.HandStep
import com.manomaestra.studio.engine.Palette
import com.manomaestra.studio.engine.Pt
import com.manomaestra.studio.engine.SceneRenderer
import com.manomaestra.studio.engine.StepKind
import com.manomaestra.studio.engine.TextElement
import com.manomaestra.studio.engine.TextKind

/** Dibuja una mano centrada en un recuadro, también las importadas. */
fun drawHandCentered(
    painter: HandPainter,
    canvas: android.graphics.Canvas,
    styleId: String,
    pose: HandPose,
    width: Float,
    height: Float,
    sparks: Float = 0f
) {
    val size = height * 0.74f
    val custom = CustomHands.image(styleId)
    var x = width / 2f - 16f * size / 240f
    var y = (height - size) / 2f + 12f * size / 240f + height * 0.04f
    if (custom != null) {
        val drawnWidth = size * custom.bitmap.width / custom.bitmap.height
        x = width / 2f + (custom.hotX - 0.5f) * drawnWidth
        y = (height - size) / 2f + custom.hotY * size
    }
    val squash = if (pose == HandPose.PRESS) 0.95f else 1f
    painter.draw(canvas, styleId, pose, x, y, size, 0f, squash, 1f, 0, sparks)
}

/** Mano que señala y, cada cierto tiempo, pulsa. */
@Composable
fun HandPreview(styleId: String, modifier: Modifier = Modifier, animated: Boolean = true) {
    val painter = remember { HandPainter() }
    var time by remember { mutableLongStateOf(0L) }
    if (animated) {
        LaunchedEffect(Unit) {
            while (true) withFrameMillis { time = it }
        }
    }
    Canvas(modifier) {
        val cycle = (time % 1800L) / 1800f
        val pressing = animated && cycle > 0.55f && cycle < 0.78f
        val sparks = if (animated && cycle > 0.57f && cycle < 0.9f) (cycle - 0.57f) / 0.33f else 0f
        val pose = if (pressing) HandPose.PRESS else HandPose.POINT
        drawIntoCanvas { drawHandCentered(painter, it.nativeCanvas, styleId, pose, size.width, size.height, sparks) }
    }
}

private const val DEMO_LOOP = 6500L

private fun demoScene(style: String): List<Element> = listOf(
    HandElement(
        "demo", 0L, DEMO_LOOP, style, 0.44f, Pt(0.92f, 0.98f), listOf(
            HandStep(StepKind.TAP, Pt(0.23f, 0.36f)),
            HandStep(
                StepKind.DRAW, Pt(0.84f, 0.66f),
                path = listOf(Pt(0.42f, 0.68f), Pt(0.52f, 0.58f), Pt(0.63f, 0.72f), Pt(0.73f, 0.58f), Pt(0.84f, 0.66f)),
                color = Palette.colors[3], ms = 1500L
            ),
            HandStep(StepKind.LONG_PRESS, Pt(0.68f, 0.3f))
        )
    ),
    BadgeElement("n", 600L, DEMO_LOOP - 600L, Pt(0.09f, 0.22f), 1, Palette.colors[1], 1.4f),
    TextElement("t", 900L, DEMO_LOOP - 900L, Pt(0.25f, 0.32f), "Toca aquí", TextKind.BUBBLE, Palette.colors[0], 1.5f),
    EffectElement("s", 4300L, 1900L, Pt(0.84f, 0.28f), EffectKind.SPARKLE, Palette.colors[2], 1.1f)
)

/** Demostración animada de la portada, hecha con el mismo motor que los tutoriales. */
@Composable
fun HeroDemo(styleId: String, modifier: Modifier = Modifier) {
    val renderer = remember { SceneRenderer() }
    val scene = remember(styleId) { demoScene(styleId) }
    var time by remember { mutableLongStateOf(0L) }
    LaunchedEffect(Unit) {
        val start = withFrameMillis { it }
        while (true) withFrameMillis { time = (it - start) % DEMO_LOOP }
    }
    Canvas(modifier.clip(RoundedCornerShape(26.dp))) {
        val w = size.width
        val h = size.height
        drawRect(Color(0xFF262A48))
        drawRoundRect(Color(0xFFF4F3FB), Offset(w * 0.06f, h * 0.12f), Size(w * 0.88f, h * 0.76f), CornerRadius(h * 0.07f))
        drawRoundRect(Color(0xFF4C8DFF), Offset(w * 0.12f, h * 0.3f), Size(w * 0.23f, h * 0.13f), CornerRadius(h * 0.05f))
        for (i in 0..2) {
            drawRoundRect(
                Color(0xFFDADCEA), Offset(w * 0.12f, h * (0.52f + i * 0.1f)),
                Size(w * (0.7f - i * 0.11f), h * 0.05f), CornerRadius(h * 0.025f)
            )
        }
        drawIntoCanvas { renderer.draw(it.nativeCanvas, w.toInt(), h.toInt(), time, scene) }
    }
}

@Composable
fun Pill(text: String, selected: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Text(
        text,
        modifier = modifier
            .clip(CircleShape)
            .background(if (selected) Tone.Coral else Tone.PanelHi)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 7.dp),
        color = if (selected) Color.White else Tone.Cloud,
        style = MaterialTheme.typography.labelLarge,
        maxLines = 1
    )
}

@Composable
fun PillRow(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Row(
        modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) { content() }
}

@Composable
fun ColorDots(selected: Int, modifier: Modifier = Modifier, onPick: (Int) -> Unit) {
    Row(
        modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(vertical = 2.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Palette.colors.forEach { color ->
            val active = color == selected
            Box(
                Modifier
                    .size(29.dp)
                    .clip(CircleShape)
                    .background(Color(color))
                    .border(if (active) 3.dp else 1.dp, if (active) Color.White else Color(0x55FFFFFF), CircleShape)
                    .clickable { onPick(color) }
            )
        }
    }
}

/** Botón con icono y rótulo para las barras del editor. */
@Composable
fun ToolButton(
    icon: Int,
    label: String,
    modifier: Modifier = Modifier,
    tint: Color = Tone.Cloud,
    background: Color = Tone.PanelHi,
    onClick: () -> Unit
) {
    Column(
        modifier
            .widthIn(min = 68.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(background)
            .clickable(onClick = onClick)
            .padding(horizontal = 3.dp, vertical = 9.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        Icon(painterResource(icon), null, Modifier.size(22.dp), tint = tint)
        Text(
            label, style = MaterialTheme.typography.labelSmall, color = Tone.Cloud,
            maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center
        )
    }
}

@Composable
fun SwitchRow(title: String, subtitle: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable { onChange(!checked) }.padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = Tone.Muted)
        }
        Switch(checked, onChange, colors = SwitchDefaults.colors(checkedTrackColor = Tone.Coral))
    }
}

@Composable
fun ScreenHeader(title: String, onBack: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        IconButton(onClick = onBack) { Icon(painterResource(R.drawable.ic_back), "Volver") }
        Text(title, style = MaterialTheme.typography.titleLarge)
    }
}
