package com.manomaestra.studio.record

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowManager
import android.widget.GridLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import com.manomaestra.studio.R
import com.manomaestra.studio.data.CustomHands
import com.manomaestra.studio.data.Media
import com.manomaestra.studio.data.Prefs
import com.manomaestra.studio.engine.HandPainter
import com.manomaestra.studio.engine.HandPose
import com.manomaestra.studio.engine.HandStyles
import com.manomaestra.studio.engine.Palette
import kotlin.math.abs

/** Burbuja arrastrable con las herramientas de grabación. */
@SuppressLint("ViewConstructor", "ClickableViewAccessibility", "SetTextI18n")
class FloatingToolbar(
    context: Context,
    private val listener: Listener,
    private val windows: WindowManager,
    private val discreet: Boolean
) : LinearLayout(context) {

    interface Listener {
        fun onTool(tool: LiveTool)
        fun onPlaySequence()
        fun onStyle(id: String)
        fun onColor(index: Int)
        fun onUndo()
        fun onClear()
        fun onMarker()
        fun onPassThrough(enabled: Boolean)
        fun onToggleHand()
        fun onPauseToggle()
        fun onStopRequested()
    }

    private enum class Section { NONE, MENU, HANDS, COLORS }

    private companion object {
        const val INK = 0xF20E0F19.toInt()
        const val CORAL = 0xFFFF6B4A.toInt()
        const val MINT = 0xFF3EE0B5.toInt()
        const val VIOLET = 0xFF9B8CFF.toInt()
        const val SUN = 0xFFFFC93C.toInt()
    }

    private val params = WindowManager.LayoutParams(
        WindowManager.LayoutParams.WRAP_CONTENT,
        WindowManager.LayoutParams.WRAP_CONTENT,
        WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
        PixelFormat.TRANSLUCENT
    )

    private val bubble = LinearLayout(context)
    private val bubbleIcon = ImageView(context)
    private val timer = TextView(context)
    private val modeButton = ImageView(context)
    private val playButton = ImageView(context)
    private val panel = LinearLayout(context)

    private var section = Section.NONE
    private var tool = LiveTool.HAND
    private var passThrough = true
    private var paused = false

    init {
        params.gravity = Gravity.TOP or Gravity.START
        params.x = dp(10)
        params.y = dp(96)
        orientation = LinearLayout.VERTICAL

        bubble.orientation = LinearLayout.VERTICAL
        bubble.gravity = Gravity.CENTER
        bubble.background = round(INK, dp(32), MINT)
        bubbleIcon.setImageResource(R.drawable.ic_hand)
        val iconSize = dp(if (discreet) 18 else 26)
        bubble.addView(bubbleIcon, LinearLayout.LayoutParams(iconSize, iconSize))
        timer.setTextColor(Color.WHITE)
        timer.textSize = if (discreet) 9f else 11f
        timer.gravity = Gravity.CENTER
        timer.text = "…"
        bubble.addView(timer)
        val size = dp(if (discreet) 44 else 60)
        addView(bubble, LinearLayout.LayoutParams(size, size))

        quickButton(modeButton, R.drawable.ic_brush, CORAL) { setPassThrough(!passThrough) }
        modeButton.visibility = if (discreet) View.GONE else View.VISIBLE
        quickButton(playButton, R.drawable.ic_play, VIOLET) { listener.onPlaySequence() }
        playButton.visibility = View.GONE

        panel.orientation = LinearLayout.VERTICAL
        panel.background = round(INK, dp(22))
        panel.setPadding(dp(8), dp(8), dp(8), dp(8))
        panel.visibility = View.GONE
        val panelParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT
        )
        panelParams.topMargin = dp(8)
        addView(panel, panelParams)

        bubble.setOnTouchListener(dragger())
        if (discreet) alpha = 0.6f
    }

    private fun quickButton(button: ImageView, icon: Int, color: Int, action: () -> Unit) {
        button.setImageResource(icon)
        button.setPadding(dp(11), dp(11), dp(11), dp(11))
        button.background = round(color, dp(24))
        button.setOnClickListener { action() }
        val cell = LinearLayout.LayoutParams(dp(46), dp(46))
        cell.topMargin = dp(8)
        cell.leftMargin = dp(if (discreet) 0 else 7)
        addView(button, cell)
    }

    fun show() {
        windows.addView(this, params)
    }

    fun dismiss() {
        runCatching { windows.removeView(this) }
    }

    fun expand() {
        open(Section.MENU)
    }

    fun setTime(ms: Long, isPaused: Boolean, recording: Boolean) {
        paused = isPaused
        timer.text = when {
            !recording -> "…"
            isPaused -> "II " + Media.clock(ms)
            else -> Media.clock(ms)
        }
    }

    fun clampToScreen() {
        val metrics = resources.displayMetrics
        params.x = params.x.coerceIn(0, (metrics.widthPixels - dp(60)).coerceAtLeast(0))
        params.y = params.y.coerceIn(0, (metrics.heightPixels - dp(130)).coerceAtLeast(0))
        update()
    }

    private fun update() {
        if (isAttachedToWindow) windows.updateViewLayout(this, params)
    }

    private fun dragger() = object : View.OnTouchListener {
        private var startX = 0
        private var startY = 0
        private var rawX = 0f
        private var rawY = 0f
        private var moved = false
        private val slop = ViewConfiguration.get(context).scaledTouchSlop

        override fun onTouch(v: View, event: MotionEvent): Boolean {
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    startX = params.x
                    startY = params.y
                    rawX = event.rawX
                    rawY = event.rawY
                    moved = false
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = event.rawX - rawX
                    val dy = event.rawY - rawY
                    if (abs(dx) > slop || abs(dy) > slop) moved = true
                    if (moved) {
                        params.x = startX + dx.toInt()
                        params.y = startY + dy.toInt()
                        update()
                    }
                }
                MotionEvent.ACTION_UP -> if (!moved) {
                    open(if (section == Section.NONE) Section.MENU else Section.NONE)
                }
            }
            return true
        }
    }

    private fun open(next: Section) {
        section = next
        panel.removeAllViews()
        when (next) {
            Section.NONE -> Unit
            Section.MENU -> menu()
            Section.HANDS -> hands()
            Section.COLORS -> colors()
        }
        panel.visibility = if (next == Section.NONE) View.GONE else View.VISIBLE
        alpha = if (discreet && next == Section.NONE) 0.6f else 1f
    }

    private fun menu() {
        val grid = GridLayout(context)
        grid.columnCount = 3
        fun add(icon: Int, label: String, active: Boolean, action: () -> Unit) {
            val cell = GridLayout.LayoutParams()
            cell.width = dp(70)
            cell.height = dp(54)
            grid.addView(item(icon, label, active, action), cell)
        }
        LiveTool.entries.forEach { t -> add(t.icon, t.label, t == tool && !passThrough) { pick(t) } }
        add(R.drawable.ic_hand, "Estilo", false) { open(Section.HANDS) }
        add(R.drawable.ic_palette, "Color", false) { open(Section.COLORS) }
        add(R.drawable.ic_eye, "Ver mano", false) {
            listener.onToggleHand()
            open(Section.NONE)
        }
        add(R.drawable.ic_undo, "Deshacer", false) { listener.onUndo() }
        add(R.drawable.ic_delete, "Borrar", false) { listener.onClear() }
        add(R.drawable.ic_flag, "Marcar", false) {
            listener.onMarker()
            flash()
            open(Section.NONE)
        }
        add(
            if (passThrough) R.drawable.ic_brush else R.drawable.ic_cursor,
            if (passThrough) "Dibujar" else "Usar app", false
        ) {
            setPassThrough(!passThrough)
            open(Section.NONE)
        }
        add(if (paused) R.drawable.ic_play else R.drawable.ic_pause, if (paused) "Seguir" else "Pausa", paused) {
            listener.onPauseToggle()
            open(Section.NONE)
        }
        add(R.drawable.ic_stop, "Terminar", true) { listener.onStopRequested() }
        panel.addView(grid)
    }

    private fun item(icon: Int, label: String, active: Boolean, action: () -> Unit): View {
        val box = LinearLayout(context)
        box.orientation = LinearLayout.VERTICAL
        box.gravity = Gravity.CENTER
        box.background = round(if (active) CORAL else Color.TRANSPARENT, dp(14))
        val image = ImageView(context)
        image.setImageResource(icon)
        box.addView(image, LinearLayout.LayoutParams(dp(22), dp(22)))
        val text = TextView(context)
        text.text = label
        text.textSize = 10.5f
        text.maxLines = 1
        text.gravity = Gravity.CENTER
        text.setTextColor(Color.WHITE)
        box.addView(text)
        box.setOnClickListener { action() }
        return box
    }

    private fun header(title: String): View {
        val text = TextView(context)
        text.text = "‹  $title"
        text.textSize = 13f
        text.setTextColor(Color.WHITE)
        text.setPadding(dp(8), dp(6), dp(8), dp(10))
        text.setOnClickListener { open(Section.MENU) }
        return text
    }

    private fun hands() {
        panel.addView(header("Elige tu mano"))
        val row = LinearLayout(context)
        val current = Prefs.handStyle(context)
        val ids = HandStyles.all.map { it.id } + CustomHands.list().map { it.id }
        ids.forEach { id ->
            val thumb = HandThumb(context, id)
            thumb.background = round(if (id == current) CORAL else Color.TRANSPARENT, dp(14))
            thumb.setOnClickListener {
                listener.onStyle(id)
                open(Section.NONE)
            }
            row.addView(thumb, LinearLayout.LayoutParams(dp(56), dp(70)))
        }
        val scroll = HorizontalScrollView(context)
        scroll.addView(row)
        panel.addView(scroll, LinearLayout.LayoutParams(dp(210), LinearLayout.LayoutParams.WRAP_CONTENT))
    }

    private fun colors() {
        panel.addView(header("Color"))
        val grid = GridLayout(context)
        grid.columnCount = 5
        Palette.colors.forEachIndexed { i, color ->
            val dot = View(context)
            dot.background = round(color, dp(19), Color.WHITE)
            dot.setOnClickListener {
                listener.onColor(i)
                open(Section.NONE)
            }
            val cell = GridLayout.LayoutParams()
            cell.width = dp(36)
            cell.height = dp(36)
            cell.setMargins(dp(3), dp(3), dp(3), dp(3))
            grid.addView(dot, cell)
        }
        panel.addView(grid)
    }

    private fun pick(next: LiveTool) {
        tool = next
        listener.onTool(next)
        setPassThrough(false)
        bubbleIcon.setImageResource(next.icon)
        playButton.visibility = if (next == LiveTool.SEQUENCE) View.VISIBLE else View.GONE
        open(Section.NONE)
    }

    private fun setPassThrough(enabled: Boolean) {
        if (passThrough == enabled) return
        passThrough = enabled
        listener.onPassThrough(enabled)
        bubble.background = round(INK, dp(32), ringColor())
        modeButton.setImageResource(if (enabled) R.drawable.ic_brush else R.drawable.ic_cursor)
        modeButton.background = round(if (enabled) CORAL else MINT, dp(24))
    }

    private fun ringColor(): Int = if (passThrough) MINT else CORAL

    private fun flash() {
        bubble.background = round(INK, dp(32), SUN)
        postDelayed({ bubble.background = round(INK, dp(32), ringColor()) }, 700L)
    }

    private fun round(fill: Int, radius: Int, ring: Int = Color.TRANSPARENT): GradientDrawable {
        val shape = GradientDrawable()
        shape.setColor(fill)
        shape.cornerRadius = radius.toFloat()
        if (ring != Color.TRANSPARENT) shape.setStroke(dp(2), ring)
        return shape
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()
}

@SuppressLint("ViewConstructor")
private class HandThumb(context: Context, private val styleId: String) : View(context) {
    private val painter = HandPainter()

    override fun onDraw(canvas: Canvas) {
        val size = height * 0.74f
        val custom = CustomHands.image(styleId)
        if (custom == null) {
            painter.draw(canvas, styleId, HandPose.POINT, width * 0.42f, height * 0.15f, size)
        } else {
            val drawnWidth = size * custom.bitmap.width / custom.bitmap.height
            painter.draw(
                canvas, styleId, HandPose.POINT,
                width / 2f + (custom.hotX - 0.5f) * drawnWidth, height * 0.13f + custom.hotY * size, size
            )
        }
    }
}
