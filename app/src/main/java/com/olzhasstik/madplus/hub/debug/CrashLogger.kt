package com.olzhasstik.madplus.hub.debug

import android.content.Context
import android.util.Log
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale













object CrashLogger {
    private const val TAG = "CrashLogger"
    private const val FILE_NAME = "last_crash.txt"

    fun install(context: Context) {
        val appContext = context.applicationContext
        val previousHandler = Thread.getDefaultUncaughtExceptionHandler()

        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            try {
                writeCrashFile(appContext, thread, throwable)
            } catch (e: Exception) {
                Log.e(TAG, "Crash dosyasi yazilamadi: ${e.message}")
            }
            Log.e(TAG, "UNCAUGHT EXCEPTION on ${thread.name}", throwable)
            previousHandler?.uncaughtException(thread, throwable)
        }
    }

    private fun writeCrashFile(context: Context, thread: Thread, throwable: Throwable) {
        val dir = context.getExternalFilesDir(null) ?: context.filesDir
        val file = File(dir, FILE_NAME)

        val sw = StringWriter()
        throwable.printStackTrace(PrintWriter(sw))

        val timestamp = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date())
        val content = buildString {
            append("Zaman: ").append(timestamp).append('\n')
            append("Thread: ").append(thread.name).append('\n')
            append("Exception: ").append(throwable.javaClass.name).append('\n')
            append("Mesaj: ").append(throwable.message).append('\n')
            append('\n')
            append(sw.toString())
        }
        file.writeText(content)
    }

    
    fun readLastCrash(context: Context): String? {
        val dir = context.getExternalFilesDir(null) ?: context.filesDir
        val file = File(dir, FILE_NAME)
        return if (file.exists()) file.readText() else null
    }

    fun clear(context: Context) {
        val dir = context.getExternalFilesDir(null) ?: context.filesDir
        File(dir, FILE_NAME).delete()
    }

    




    fun logHandled(context: Context, tag: String, throwable: Throwable) {
        Log.e(TAG, "[HANDLED] $tag: ${throwable.message}", throwable)
        try {
            val dir = context.getExternalFilesDir(null) ?: context.filesDir
            val file = File(dir, FILE_NAME)
            val sw = StringWriter()
            throwable.printStackTrace(PrintWriter(sw))
            val timestamp = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date())
            val entry = "\n\n--- [HANDLED] $timestamp ($tag) ---\n${throwable.javaClass.name}: ${throwable.message}\n${sw}"
            file.appendText(entry)
        } catch (e: Exception) {
            Log.e(TAG, "Handled hata dosyaya eklenemedi: ${e.message}")
        }
    }
}
