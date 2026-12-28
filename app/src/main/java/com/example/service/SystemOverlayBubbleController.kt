package com.example.service

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.provider.Settings
import android.text.TextUtils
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
    private var headerStatusText: TextView? = null
    private var statsSummaryText: TextView? = null
    private var detailMessageText: TextView? = null
    private var toggleButtonText: TextView? = null
    private var params: WindowManager.LayoutParams? = null
    private var expanded = false

    @SuppressLint("ClickableViewAccessibility")
    fun show() {
        if (!Settings.canDrawOverlays(context)) return
        if (rootView != null) return

        val container = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.TOP
        }

        val bubble = TextView(context).apply {
            text = "PW"
            textSize = 13f
            typeface = Typeface.DEFAULT_BOLD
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

        // Panneau détaillé de résumé dans la bulle
        val menu = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
            setPadding(24, 20, 24, 20)
            background = GradientDrawable().apply {
                cornerRadius = 28f
                setColor(Color.parseColor("#10141D"))
                setStroke(2, Color.parseColor("#1E2534"))
            }
        }
        menuView = menu

        val header = TextView(context).apply {
            text = "PR Work · En veille"
            textSize = 13f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.parseColor("#10B981"))
            setPadding(0, 0, 0, 6)
        }
        headerStatusText = header

        val stats = TextView(context).apply {
            text = "Cycle : 0/50 · Solde : --"
            textSize = 12f
            setTextColor(Color.parseColor("#F1F5F9"))
            setPadding(0, 0, 0, 4)
        }
        statsSummaryText = stats

        val detail = TextView(context).apply {
            text = "Appuyez sur Démarrer pour lancer le bot"
            textSize = 11f
            setTextColor(Color.parseColor("#94A3B8"))
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.END
            setPadding(0, 0, 0, 14)
        }
        detailMessageText = detail

        val actionsRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        val toggleBtn = buildActionButton("Démarrer", primary = true) {
            onToggleRun()
        }
        toggleButtonText = toggleBtn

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

        actionsRow.addView(toggleBtn)
        actionsRow.addView(browserBtn)
        actionsRow.addView(scriptsBtn)
        actionsRow.addView(consoleBtn)

        menu.addView(header)
        menu.addView(stats)
        menu.addView(detail)
        menu.addView(actionsRow)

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
            y = 220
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
        updateSummary(
            isRunning = isRunning,
            phaseLabel = if (isRunning) "Bot actif" else "En veille",
            batchCompleted = batchCount,
            batchLimit = 50,
            balanceText = null,
            detailMessage = null
        )
    }

    fun updateSummary(
        isRunning: Boolean,
        phaseLabel: String,
        batchCompleted: Int,
        batchLimit: Int,
        balanceText: String?,
        detailMessage: String?
    ) {
        rootView?.post {
            bubbleText?.text = if (isRunning) "$batchCompleted" else "PW"
            (bubbleText?.background as? GradientDrawable)?.setColor(
                Color.parseColor(if (isRunning) "#10B981" else "#1E2534")
            )
            bubbleText?.setTextColor(
                Color.parseColor(if (isRunning) "#090B10" else "#F1F5F9")
            )

            headerStatusText?.text = "PR Work · $phaseLabel"
            headerStatusText?.setTextColor(
                Color.parseColor(if (isRunning) "#10B981" else "#94A3B8")
            )

            val solde = balanceText ?: "--"
            statsSummaryText?.text = "Cycle : $batchCompleted/$batchLimit · Solde : $solde"

            if (!detailMessage.isNullOrBlank()) {
                detailMessageText?.text = detailMessage
            }

            toggleButtonText?.text = if (isRunning) "Arrêter" else "Démarrer"
            (toggleButtonText?.background as? GradientDrawable)?.setColor(
                Color.parseColor(if (isRunning) "#F43F5E" else "#10B981")
            )
        }
    }

    private fun toggleMenu() {
        expanded = !expanded
        menuView?.visibility = if (expanded) View.VISIBLE else View.GONE
    }

    private fun buildActionButton(label: String, primary: Boolean = false, onClick: () -> Unit): TextView {
        return TextView(context).apply {
            text = label
            textSize = 11f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.parseColor(if (primary) "#090B10" else "#F1F5F9"))
            setPadding(18, 10, 18, 10)
            background = GradientDrawable().apply {
                cornerRadius = 14f
                setColor(Color.parseColor(if (primary) "#10B981" else "#1E2534"))
            }
            val lp = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                marginEnd = 10
            }
            layoutParams = lp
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
        headerStatusText = null
        statsSummaryText = null
        detailMessageText = null
        toggleButtonText = null
    }
}
