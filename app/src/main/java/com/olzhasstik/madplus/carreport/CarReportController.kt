package com.olzhasstik.madplus.carreport

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import com.olzhasstik.madplus.MadPlusVpnService
import com.olzhasstik.madplus.auth.SessionStore
import com.olzhasstik.madplus.hub.data.CarCatalog
import com.olzhasstik.madplus.hub.legal.LegalConsent
import com.olzhasstik.madplus.net.PhotonPlayerTracker
import java.util.concurrent.Executors

/**
 * When the game reports a car that is not in [CarCatalog], asks the player (once per car) whether
 * they want to help identify it with a screenshot.
 *
 *  1. Small in-game prompt: Yes / No.
 *  2. Yes -> Android's own screen-capture consent dialog -> one frame is captured.
 *  3. Review overlay: Submit / Discard / Retake. The JPEG lives in memory only; it is never
 *     written to disk and leaves the phone only when the player presses Submit.
 *
 * Runs inside the VPN service, which is only alive while telemetry is being captured.
 */
class CarReportController(context: Context) {

    private val context = context.applicationContext
    private val main = Handler(Looper.getMainLooper())
    private val windowManager = this.context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val io = Executors.newSingleThreadExecutor()
    private val prefs = this.context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private var promptView: View? = null
    private var reviewView: View? = null
    private var activeCarId: Int? = null
    private var screenshot: ByteArray? = null
    private var submitting = false
    private var capturing = false
    private var stopped = false
    private val askedThisRun = HashSet<Int>()
    private var nextEligibilityCheck = 0L
    private var eligible = false

    private val poll = object : Runnable {
        override fun run() {
            if (stopped) return
            try {
                check()
            } catch (e: Exception) {
                // Never let a prompt problem affect telemetry.
            }
            main.postDelayed(this, POLL_MS)
        }
    }

    private val promptTimeout = Runnable { removePrompt() }
    private val reviewTimeout = Runnable { discard(markHandled = false) }

    fun start() {
        if (!MadPlusVpnService.FEATURE_CAR_REPORT) return
        stopped = false
        main.postDelayed(poll, POLL_MS)
    }

    fun stop() {
        stopped = true
        main.removeCallbacksAndMessages(null)
        removePrompt()
        removeReview()
        screenshot = null
        CarCaptureBridge.listener = null
        CarCaptureService.stop(context)
        io.shutdown()
    }

    private fun check() {
        if (promptView != null || reviewView != null || capturing || submitting) return
        val carId = PhotonPlayerTracker.shared.localCarId ?: return
        if (CarCatalog.find(carId) != null) return
        if (carId in askedThisRun || isHandled(carId)) return
        if (!Settings.canDrawOverlays(context)) return
        val now = System.currentTimeMillis()
        if (now >= nextEligibilityCheck) {
            nextEligibilityCheck = now + 60_000L
            eligible = LegalConsent.isAccepted(context) && runCatching {
                val session = SessionStore(context).load()
                session != null && !session.isExpired && session.accountId.startsWith("discord:")
            }.getOrDefault(false)
        }
        if (!eligible) return
        askedThisRun.add(carId)
        showPrompt(carId)
    }

    // ── Step 1: prompt ───────────────────────────────────────────────────────

    private fun showPrompt(carId: Int) {
        activeCarId = carId
        val card = card()
        card.addView(title("Car not in our catalog"))
        card.addView(
            body(
                "The car you're using (ID $carId) isn't in our catalog. To help us improve Mad+ by " +
                    "identifying it, allow us to take a screenshot?",
            ),
        )
        val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.END
            setPadding(0, dp(12), 0, 0)
        }
        row.addView(button("No", primary = false) {
            removePrompt()
            markHandled(carId)
        })
        row.addView(space())
        row.addView(button("Yes", primary = true) {
            removePrompt()
            beginCapture()
        })
        card.addView(row)
        promptView = card
        addOverlay(card, Gravity.TOP or Gravity.CENTER_HORIZONTAL, yOffset = dp(24))
        main.postDelayed(promptTimeout, PROMPT_MS)
    }

    private fun removePrompt() {
        main.removeCallbacks(promptTimeout)
        promptView?.let { runCatching { windowManager.removeView(it) } }
        promptView = null
    }

    // ── Step 2: capture ──────────────────────────────────────────────────────

    private fun beginCapture() {
        if (capturing) return
        capturing = true
        CarCaptureBridge.listener = { jpeg -> onCaptured(jpeg) }
        // Our own overlays are already removed, so they do not show up in the screenshot.
        main.postDelayed({
            if (CarCaptureService.running) {
                CarCaptureService.capture(context)
            } else {
                val intent = Intent(context, CarCaptureActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION)
                runCatching { context.startActivity(intent) }
                    .onFailure { onCaptured(null) }
            }
        }, 350L)
    }

    private fun onCaptured(jpeg: ByteArray?) {
        if (!capturing) return
        capturing = false
        if (jpeg == null) {
            toast("Screenshot cancelled")
            finish()
            return
        }
        screenshot = jpeg
        showReview(jpeg)
    }

    // ── Step 3: review ───────────────────────────────────────────────────────

    private fun showReview(jpeg: ByteArray) {
        val bitmap: Bitmap = BitmapFactory.decodeByteArray(jpeg, 0, jpeg.size) ?: run {
            toast("Screenshot failed")
            finish()
            return
        }
        val screenW = context.resources.displayMetrics.widthPixels
        val landscape = screenW > context.resources.displayMetrics.heightPixels

        val warning = body(
            "Be sure there is nothing personal information in the screenshot. If there is, you can " +
                "retake it. The screenshot never leaves your phone until you press Submit.",
        )
        val image = ImageView(context).apply {
            setImageBitmap(bitmap)
            adjustViewBounds = true
            scaleType = ImageView.ScaleType.FIT_CENTER
            setBackgroundColor(Color.BLACK)
        }
        val submit = button("Submit", primary = true) { submit() }
        val discard = button("Discard", primary = false) { discard(markHandled = true) }
        val retake = button("Retake", primary = false) { retake() }
        val buttons = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.END
            setPadding(0, dp(12), 0, 0)
            addView(discard)
            addView(space())
            addView(retake)
            addView(space())
            addView(submit)
        }

        val card = card()
        if (landscape) {
            val imageWidth = (screenW * 0.40f).toInt()
            val textWidth = (screenW * 0.34f).toInt()
            val wrap = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
            wrap.addView(image, LinearLayout.LayoutParams(imageWidth, LinearLayout.LayoutParams.WRAP_CONTENT))
            val column = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(14), 0, 0, 0)
            }
            column.addView(title("Check your screenshot"))
            warning.maxWidth = textWidth
            column.addView(warning)
            column.addView(buttons)
            wrap.addView(column, LinearLayout.LayoutParams(textWidth + dp(14), LinearLayout.LayoutParams.WRAP_CONTENT))
            card.addView(wrap)
        } else {
            val width = (screenW * 0.82f).toInt()
            card.addView(title("Check your screenshot"))
            warning.maxWidth = width
            card.addView(warning)
            card.addView(
                image,
                LinearLayout.LayoutParams(width, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                    topMargin = dp(10)
                },
            )
            card.addView(buttons)
        }
        reviewView = card
        addOverlay(card, Gravity.CENTER, yOffset = 0)
        main.postDelayed(reviewTimeout, REVIEW_MS)
    }

    private fun removeReview() {
        main.removeCallbacks(reviewTimeout)
        reviewView?.let { runCatching { windowManager.removeView(it) } }
        reviewView = null
    }

    private fun retake() {
        if (submitting) return
        removeReview()
        screenshot = null
        beginCapture()
    }

    private fun discard(markHandled: Boolean) {
        if (submitting) return
        val carId = activeCarId
        finish()
        if (markHandled && carId != null) markHandled(carId)
    }

    private fun submit() {
        val jpeg = screenshot ?: return
        val carId = activeCarId ?: return
        if (submitting) return
        submitting = true
        main.removeCallbacks(reviewTimeout)
        toast("Sending screenshot…")
        io.execute {
            val result = CarReportClient.submit(context, carId, jpeg)
            main.post {
                submitting = false
                if (result.isSuccess) {
                    markHandled(carId)
                    toast("Thanks! Screenshot sent.")
                } else {
                    toast(result.exceptionOrNull()?.message ?: "Could not send the screenshot")
                }
                finish()
            }
        }
    }

    /** Drops the screenshot from memory, closes every overlay and ends the capture session. */
    private fun finish() {
        capturing = false
        removePrompt()
        removeReview()
        screenshot = null
        CarCaptureBridge.listener = null
        CarCaptureService.stop(context)
    }

    // ── "already asked" bookkeeping ──────────────────────────────────────────

    private fun isHandled(carId: Int): Boolean = prefs.getStringSet(KEY_HANDLED, emptySet())?.contains(carId.toString()) == true

    private fun markHandled(carId: Int) {
        val updated = HashSet(prefs.getStringSet(KEY_HANDLED, emptySet()) ?: emptySet())
        updated.add(carId.toString())
        prefs.edit().putStringSet(KEY_HANDLED, updated).apply()
    }

    // ── small view helpers ───────────────────────────────────────────────────

    private fun addOverlay(view: View, gravity: Int, yOffset: Int) {
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
            PixelFormat.TRANSLUCENT,
        ).apply {
            this.gravity = gravity
            y = yOffset
        }
        runCatching { windowManager.addView(view, params) }.onFailure {
            if (view === promptView) promptView = null
            if (view === reviewView) reviewView = null
            finish()
        }
    }

    private fun card(): LinearLayout = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(16), dp(14), dp(16), dp(14))
        background = GradientDrawable().apply {
            setColor(Color.parseColor("#F2101018"))
            cornerRadius = dp(16).toFloat()
            setStroke(dp(1), Color.parseColor("#FF2A2A35"))
        }
    }

    private fun title(text: String) = TextView(context).apply {
        this.text = text
        setTextColor(Color.WHITE)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
        typeface = Typeface.DEFAULT_BOLD
        setPadding(0, 0, 0, dp(6))
    }

    private fun body(text: String) = TextView(context).apply {
        this.text = text
        setTextColor(Color.parseColor("#FFC8C8D2"))
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
        maxWidth = (context.resources.displayMetrics.widthPixels * 0.6f).toInt()
    }

    private fun button(label: String, primary: Boolean, onClick: () -> Unit) = Button(context).apply {
        text = label
        isAllCaps = false
        setTextColor(if (primary) Color.BLACK else Color.WHITE)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
        minHeight = 0
        minimumHeight = 0
        setPadding(dp(16), dp(8), dp(16), dp(8))
        background = GradientDrawable().apply {
            setColor(Color.parseColor(if (primary) "#FF2BD96B" else "#FF2A2A35"))
            cornerRadius = dp(10).toFloat()
        }
        setOnClickListener { onClick() }
    }

    private fun space() = View(context).apply { layoutParams = LinearLayout.LayoutParams(dp(8), 1) }

    private fun toast(message: String) {
        Toast.makeText(context, message, Toast.LENGTH_LONG).show()
    }

    private fun dp(value: Int): Int =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, value.toFloat(), context.resources.displayMetrics).toInt()

    companion object {
        private const val PREFS = "madplus_car_report"
        private const val KEY_HANDLED = "handled_car_ids"
        private const val POLL_MS = 4_000L
        private const val PROMPT_MS = 25_000L
        private const val REVIEW_MS = 3 * 60 * 1000L
    }
}
