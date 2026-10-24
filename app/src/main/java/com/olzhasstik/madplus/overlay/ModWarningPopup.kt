package com.olzhasstik.madplus.overlay

import android.content.Context
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView

/** Mod algilaninca ust ortada kisa sure gosterilen kucuk uyari. */
internal class ModWarningPopup(context: Context) {
    private val appContext = context.applicationContext
    private val wm = appContext.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val handler = Handler(Looper.getMainLooper())
    private var view: View? = null
    private val hideRunnable = Runnable { hide() }

    private fun dp(value: Float): Int =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, value, appContext.resources.displayMetrics).toInt()

    fun show(
        durationMs: Long = 14_000L,
        message: String = modMessage(null),
    ) {
        handler.post {
            if (!Settings.canDrawOverlays(appContext)) return@post
            hide()
            val yellow = Color.parseColor("#FFD600")
            val row = LinearLayout(appContext).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(10f), dp(7f), dp(12f), dp(7f))
                background = GradientDrawable().apply {
                    setColor(Color.argb(0xB3, 0, 0, 0)) // ~%70 opak
                    cornerRadius = dp(10f).toFloat()
                }
                addView(TriangleView(appContext, yellow), LinearLayout.LayoutParams(dp(18f), dp(16f)).apply {
                    rightMargin = dp(8f)
                })
                addView(TextView(appContext).apply {
                    text = message
                    setTextColor(yellow)
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
                    maxLines = 6
                })
            }
            val params = WindowManager.LayoutParams(
                (appContext.resources.displayMetrics.widthPixels * 0.62f).toInt()
                    .coerceAtMost(dp(420f)),
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT,
            ).apply {
                gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
                y = dp(12f)
            }
            try {
                wm.addView(row, params)
                view = row
                handler.postDelayed(hideRunnable, durationMs)
            } catch (_: Exception) {
            }
        }
    }

    companion object {
        @Suppress("UNUSED_PARAMETER")
        private fun mistakeLine(code: String?): String =
            " If you think this is a mistake, send the session code of this race (Profile > race history > " +
                "open the race) to our moderator team."

        fun modMessage(code: String?): String =
            "We noticed a mod in this session. Your records and PBs will be flagged as modded " +
                "and won't count for benchmarks or track leaderboards." + mistakeLine(code)

        fun cutMessage(code: String?): String =
            "This lap looks like it cut the track. It was flagged and won't count " +
                "for benchmarks or track leaderboards." + mistakeLine(code)
    }

    fun hide() {
        handler.removeCallbacks(hideRunnable)
        view?.let { runCatching { wm.removeView(it) } }
        view = null
    }

    private class TriangleView(context: Context, private val color: Int) : View(context) {
        private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = this@TriangleView.color }
        private val mark = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = Color.BLACK }
        private val path = Path()

        override fun onDraw(canvas: android.graphics.Canvas) {
            val w = width.toFloat()
            val h = height.toFloat()
            path.reset()
            path.moveTo(w / 2f, 0f)
            path.lineTo(w, h)
            path.lineTo(0f, h)
            path.close()
            canvas.drawPath(path, fill)
            canvas.drawRect(w / 2f - w * 0.06f, h * 0.36f, w / 2f + w * 0.06f, h * 0.68f, mark)
            canvas.drawCircle(w / 2f, h * 0.82f, w * 0.07f, mark)
        }
    }
}
