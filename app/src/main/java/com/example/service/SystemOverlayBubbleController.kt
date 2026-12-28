package com.example.service

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.provider.Settings
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView
import com.example.domain.AppTab
import kotlin.math.abs

class SystemOverlayBubbleController(
    private val context: Context,
    private val onToggleRun: () -> Unit,
    private val onNavigateTab: (AppTab) -> Unit
) {
    private val windowManager = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private var rootView: LinearLayout? = null
    private var menuView: LinearLayout? = null
    private var bubbleText: TextView? = null
    private var params: WindowManager.LayoutParams? = null
    private var expanded = false

    @SuppressLint("ClickableViewAccessibility")
    fun show() {
        if (!Settings.canDrawOverlays(context)) return
        if (rootView != null) return

        val container = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        val bubble = TextView(context).apply {
            text = "PW"
            textSize = 13f
            setTextColor(Color.parseColor("#090B10"))
            gravity = Gravity.CENTER
            setPadding(24, 24, 24, 24)
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.parseColor("#10B981"))
                setStroke(3, Color.parseColor("#090B10"))
            }
        }
        bubbleText = bubble

        val menu = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            visibility = View.GONE
            setPadding(16, 10, 16, 10)
            background = GradientDrawable().apply {
                cornerRadius = 32f
                setColor(Color.parseColor("#10141D"))
                setStroke(2, Color.parseColor("#1E2534"))
            }
        }
        menuView = menu

        val toggleBtn = buildActionButton("Start / Stop") {
            onToggleRun()
            toggleMenu()
        }
        val browserBtn = buildActionButton("Nav") {
            onNavigateTab(AppTab.BROWSER)
            toggleMenu()
        }
        val scriptsBtn = buildActionButton("JS") {
            onNavigateTab(AppTab.SCRIPTS)
            toggleMenu()
        }
        val consoleBtn = buildActionButton("Logs") {
            onNavigateTab(AppTab.CONSOLE)
            toggleMenu()
        }
        menu.addView(toggleBtn)
        menu.addView(browserBtn)
        menu.addView(scriptsBtn)
        menu.addView(consoleBtn)

        container.addView(bubble)
        container.addView(menu)

        val layoutParams = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = 24
            y = 280
        }
        params = layoutParams

        var startX = 0
        var startY = 0
        var touchX = 0f
        var touchY = 0f

        bubble.setOnTouchListener { _, event ->
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    startX = layoutParams.x
                    startY = layoutParams.y
                    touchX = event.rawX
                    touchY = event.rawY
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    layoutParams.x = startX + (event.rawX - touchX).toInt()
                    layoutParams.y = startY + (event.rawY - touchY).toInt()
                    windowManager.updateViewLayout(container, layoutParams)
                    true
                }
                MotionEvent.ACTION_UP -> {
                    val moved = abs(event.rawX - touchX) + abs(event.rawY - touchY)
                    if (moved < 18f) {
                        toggleMenu()
                    }
                    true
                }
                else -> false
            }
        }

        rootView = container
        runCatching { windowManager.addView(container, layoutParams) }
    }

    fun updateState(isRunning: Boolean, batchCount: Int) {
        bubbleText?.post {
            bubbleText?.text = if (isRunning) "$batchCount" else "PW"
            (bubbleText?.background as? GradientDrawable)?.setColor(
                Color.parseColor(if (isRunning) "#10B981" else "#1E2534")
            )
            bubbleText?.setTextColor(
                Color.parseColor(if (isRunning) "#090B10" else "#F1F5F9")
            )
        }
    }

    private fun toggleMenu() {
        expanded = !expanded
        menuView?.visibility = if (expanded) View.VISIBLE else View.GONE
    }

    private fun buildActionButton(label: String, onClick: () -> Unit): TextView {
        return TextView(context).apply {
            text = label
            textSize = 12f
            setTextColor(Color.parseColor("#F1F5F9"))
            setPadding(18, 12, 18, 12)
            setOnClickListener { onClick() }
        }
    }

    fun hide() {
        rootView?.let { view ->
            runCatching { windowManager.removeView(view) }
        }
        rootView = null
        menuView = null
        bubbleText = null
    }
}
