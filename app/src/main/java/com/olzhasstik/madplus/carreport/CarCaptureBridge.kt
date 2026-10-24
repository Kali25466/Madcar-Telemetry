package com.olzhasstik.madplus.carreport

import android.os.Handler
import android.os.Looper

/**
 * Hands a captured screenshot (JPEG bytes, memory only) from the capture service to the
 * overlay controller. null means the capture was cancelled, denied or failed.
 */
object CarCaptureBridge {
    @Volatile
    var listener: ((ByteArray?) -> Unit)? = null

    private val main = Handler(Looper.getMainLooper())

    fun deliver(jpeg: ByteArray?) {
        main.post { listener?.invoke(jpeg) }
    }
}
