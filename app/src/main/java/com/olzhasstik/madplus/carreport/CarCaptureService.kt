package com.olzhasstik.madplus.carreport

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.util.DisplayMetrics
import android.view.WindowManager
import androidx.core.content.ContextCompat
import java.io.ByteArrayOutputStream
import java.util.concurrent.Executors
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Keeps one screen-capture session alive while the user reviews the screenshot, so Retake does
 * not need a new consent dialog. Frames are only read when [ACTION_CAPTURE] arrives; nothing is
 * written to disk. The session closes on [ACTION_STOP], when the user stops sharing, or after
 * [IDLE_MS] of inactivity.
 */
class CarCaptureService : Service() {

    private var projection: MediaProjection? = null
    private var reader: ImageReader? = null
    private var display: VirtualDisplay? = null
    private var readerWidth = 0
    private var readerHeight = 0
    private var closing = false
    private val handler = Handler(Looper.getMainLooper())
    private val worker = Executors.newSingleThreadExecutor()
    private val idleStop = Runnable { shutdown(notifyListener = true) }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START -> start(intent)
            ACTION_CAPTURE -> capture()
            else -> shutdown(notifyListener = false)
        }
        return START_NOT_STICKY
    }

    @Suppress("DEPRECATION")
    private fun start(intent: Intent) {
        val notification = buildNotification()
        try {
            if (Build.VERSION.SDK_INT >= 29) {
                startForeground(NOTIF_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION)
            } else {
                startForeground(NOTIF_ID, notification)
            }
        } catch (e: Exception) {
            shutdown(notifyListener = true)
            return
        }
        val code = intent.getIntExtra(EXTRA_CODE, 0)
        val data: Intent? = if (Build.VERSION.SDK_INT >= 33) {
            intent.getParcelableExtra(EXTRA_DATA, Intent::class.java)
        } else {
            intent.getParcelableExtra(EXTRA_DATA)
        }
        val manager = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as? MediaProjectionManager
        val granted = if (data != null) {
            try {
                manager?.getMediaProjection(code, data)
            } catch (e: Exception) {
                null
            }
        } else null
        if (granted == null) {
            shutdown(notifyListener = true)
            return
        }
        granted.registerCallback(
            object : MediaProjection.Callback() {
                override fun onStop() {
                    handler.post { shutdown(notifyListener = true) }
                }
            },
            handler,
        )
        projection = granted
        running = true
        handler.removeCallbacks(idleStop)
        handler.postDelayed(idleStop, IDLE_MS)
        // Let the consent dialog finish closing before the first frame is taken.
        handler.postDelayed({ capture() }, 450L)
    }

    private fun capture() {
        val active = projection
        if (active == null || closing) {
            CarCaptureBridge.deliver(null)
            return
        }
        handler.removeCallbacks(idleStop)
        handler.postDelayed(idleStop, IDLE_MS)
        val size = screenSize()
        try {
            val current = display
            if (current == null) {
                val newReader = ImageReader.newInstance(size.first, size.second, PixelFormat.RGBA_8888, 2)
                reader = newReader
                readerWidth = size.first
                readerHeight = size.second
                display = active.createVirtualDisplay(
                    "madplus-car",
                    size.first, size.second, size.third,
                    DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
                    newReader.surface, null, handler,
                )
            } else if (size.first != readerWidth || size.second != readerHeight) {
                reader?.close()
                val newReader = ImageReader.newInstance(size.first, size.second, PixelFormat.RGBA_8888, 2)
                reader = newReader
                readerWidth = size.first
                readerHeight = size.second
                current.resize(size.first, size.second, size.third)
                current.surface = newReader.surface
            } else {
                // Drop any queued frame: it may be seconds old on a retake.
                reader?.acquireLatestImage()?.close()
            }
        } catch (e: Exception) {
            shutdown(notifyListener = true)
            return
        }
        handler.postDelayed({ pollFrame(0) }, 250L)
    }

    private fun pollFrame(attempt: Int) {
        if (closing) return
        val image = try {
            reader?.acquireLatestImage()
        } catch (e: Exception) {
            null
        }
        if (image == null) {
            if (attempt >= MAX_FRAME_ATTEMPTS) {
                CarCaptureBridge.deliver(null)
            } else {
                handler.postDelayed({ pollFrame(attempt + 1) }, 100L)
            }
            return
        }
        worker.execute {
            val jpeg = try {
                val plane = image.planes[0]
                val pixelStride = plane.pixelStride
                val rowPadding = plane.rowStride - pixelStride * image.width
                val padded = Bitmap.createBitmap(
                    image.width + rowPadding / pixelStride, image.height, Bitmap.Config.ARGB_8888,
                )
                padded.copyPixelsFromBuffer(plane.buffer)
                val cropped = Bitmap.createBitmap(padded, 0, 0, image.width, image.height)
                if (cropped !== padded) padded.recycle()
                encode(cropped)
            } catch (e: Exception) {
                null
            } finally {
                image.close()
            }
            CarCaptureBridge.deliver(jpeg)
        }
    }

    /** Scales to at most 1280 px on the long side and keeps the JPEG under ~600 KB. */
    private fun encode(source: Bitmap): ByteArray? {
        val scale = min(1f, 1280f / max(source.width, source.height))
        val bitmap = if (scale < 1f) {
            Bitmap.createScaledBitmap(
                source,
                (source.width * scale).roundToInt().coerceAtLeast(1),
                (source.height * scale).roundToInt().coerceAtLeast(1),
                true,
            ).also { if (it !== source) source.recycle() }
        } else source
        var quality = 80
        while (quality >= 40) {
            val out = ByteArrayOutputStream()
            bitmap.compress(Bitmap.CompressFormat.JPEG, quality, out)
            if (out.size() <= MAX_JPEG_BYTES || quality == 40) {
                bitmap.recycle()
                return out.toByteArray()
            }
            quality -= 10
        }
        bitmap.recycle()
        return null
    }

    private fun screenSize(): Triple<Int, Int, Int> {
        val wm = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        val dpi = resources.displayMetrics.densityDpi
        return if (Build.VERSION.SDK_INT >= 30) {
            val bounds = wm.currentWindowMetrics.bounds
            Triple(bounds.width(), bounds.height(), dpi)
        } else {
            val metrics = DisplayMetrics()
            @Suppress("DEPRECATION")
            wm.defaultDisplay.getRealMetrics(metrics)
            Triple(metrics.widthPixels, metrics.heightPixels, dpi)
        }
    }

    private fun shutdown(notifyListener: Boolean) {
        if (closing) return
        closing = true
        running = false
        handler.removeCallbacksAndMessages(null)
        runCatching { display?.release() }
        display = null
        runCatching { reader?.close() }
        reader = null
        runCatching { projection?.stop() }
        projection = null
        worker.shutdown()
        if (notifyListener) CarCaptureBridge.deliver(null)
        stopForeground(true)
        stopSelf()
    }

    override fun onDestroy() {
        running = false
        super.onDestroy()
    }

    private fun buildNotification(): Notification {
        val manager = getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            manager.createNotificationChannel(
                NotificationChannel(CHANNEL, "Mad+ car screenshot", NotificationManager.IMPORTANCE_LOW),
            )
        }
        return Notification.Builder(this, CHANNEL)
            .setContentTitle("Mad+ screenshot")
            .setContentText("Waiting for you to submit or discard the screenshot")
            .setSmallIcon(android.R.drawable.ic_menu_camera)
            .build()
    }

    companion object {
        private const val ACTION_START = "com.olzhasstik.madplus.carreport.START"
        private const val ACTION_CAPTURE = "com.olzhasstik.madplus.carreport.CAPTURE"
        private const val ACTION_STOP = "com.olzhasstik.madplus.carreport.STOP"
        private const val EXTRA_CODE = "code"
        private const val EXTRA_DATA = "data"
        private const val CHANNEL = "madplus_car_capture"
        private const val NOTIF_ID = 4107
        private const val IDLE_MS = 3 * 60 * 1000L
        private const val MAX_FRAME_ATTEMPTS = 30
        private const val MAX_JPEG_BYTES = 600_000

        /** True while a capture session is alive (Retake can skip the consent dialog). */
        @Volatile
        var running = false
            private set

        fun start(context: Context, resultCode: Int, data: Intent) {
            val intent = Intent(context, CarCaptureService::class.java)
                .setAction(ACTION_START)
                .putExtra(EXTRA_CODE, resultCode)
                .putExtra(EXTRA_DATA, data)
            ContextCompat.startForegroundService(context, intent)
        }

        fun capture(context: Context) {
            context.startService(Intent(context, CarCaptureService::class.java).setAction(ACTION_CAPTURE))
        }

        fun stop(context: Context) {
            if (!running) return
            context.startService(Intent(context, CarCaptureService::class.java).setAction(ACTION_STOP))
        }
    }
}
