package com.olzhasstik.madplus.overlay

import android.content.Context
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.provider.Settings
import android.view.Gravity
import android.view.MotionEvent
import android.view.WindowManager
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import kotlin.math.roundToInt

internal class ManualGearControlsOverlay(
    context: Context,
    private val onUpshift: () -> Unit,
    private val onDownshift: () -> Unit,
) {
    private val appContext = context.applicationContext
    private val windowManager = appContext.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val preferences = appContext.getSharedPreferences("madplus_settings", Context.MODE_PRIVATE)
    private val density = appContext.resources.displayMetrics.density
    private var attached = false
    private val controls: LinearLayout by lazy(LazyThreadSafetyMode.NONE) {
        LinearLayout(appContext).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(dp(4), dp(4), dp(4), dp(4))
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(38).toFloat()
                setColor(0x660B0F12)
            }
            val dragHandle = TextView(appContext).apply {
                text = "MOVE"
                textSize = 9f
                gravity = Gravity.CENTER
                setTextColor(0xCCFFFFFF.toInt())
                contentDescription = "Drag manual gear controls"
                setOnTouchListener { _, event ->
                    when (event.actionMasked) {
                        MotionEvent.ACTION_DOWN -> {
                            dragStartX = event.rawX
                            dragStartY = event.rawY
                            dragOriginX = params.x
                            dragOriginY = params.y
                            true
                        }
                        MotionEvent.ACTION_MOVE -> {
                            params.x = (dragOriginX - (event.rawX - dragStartX)).roundToInt()
                                .coerceIn(0, (appContext.resources.displayMetrics.widthPixels - dp(66)).coerceAtLeast(0))
                            params.y = (dragOriginY - (event.rawY - dragStartY)).roundToInt()
                                .coerceIn(0, (appContext.resources.displayMetrics.heightPixels - dp(150)).coerceAtLeast(0))
                            if (attached) windowManager.updateViewLayout(controls, params)
                            true
                        }
                        MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                            preferences.edit()
                                .putInt(POS_X, params.x)
                                .putInt(POS_Y, params.y)
                                .apply()
                            true
                        }
                        else -> false
                    }
                }
            }
            addView(dragHandle, LinearLayout.LayoutParams(dp(58), dp(16)))
            addView(gearButton("+", "Upshift", onUpshift))
            addView(
                gearButton("-", "Downshift", onDownshift),
                LinearLayout.LayoutParams(dp(58), dp(58)).apply { topMargin = dp(6) },
            )
        }
    }

    private val params = WindowManager.LayoutParams(
        dp(66),
        dp(150),
        WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
            WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
        PixelFormat.TRANSLUCENT,
    ).apply {
        gravity = Gravity.RIGHT or Gravity.BOTTOM
        x = preferences.getInt(POS_X, dp(24)).coerceAtLeast(0)
        y = preferences.getInt(POS_Y, dp(100)).coerceAtLeast(0)
    }
    private var dragStartX = 0f
    private var dragStartY = 0f
    private var dragOriginX = 0
    private var dragOriginY = 0

    fun show() {
        if (attached || !Settings.canDrawOverlays(appContext)) return
        windowManager.addView(controls, params)
        attached = true
    }

    fun hide() {
        if (!attached) return
        windowManager.removeView(controls)
        attached = false
    }

    private fun gearButton(label: String, description: String, onClick: () -> Unit): Button =
        Button(appContext).apply {
            text = label
            contentDescription = description
            textSize = 28f
            isAllCaps = false
            setTextColor(0xFFFFFFFF.toInt())
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(0xDD13A86B.toInt())
                setStroke(dp(1), 0xFFB8FFD6.toInt())
            }
            setOnClickListener { onClick() }
            layoutParams = LinearLayout.LayoutParams(dp(58), dp(58))
        }

    private fun dp(value: Int): Int = (value * density).roundToInt()

    private companion object {
        const val POS_X = "manual_gear_controls_pos_x"
        const val POS_Y = "manual_gear_controls_pos_y"
    }
}
