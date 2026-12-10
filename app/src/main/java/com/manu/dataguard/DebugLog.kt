package com.manu.dataguard

import android.content.Context
import android.util.Log
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * A short, on-device log of what the app did (starting, stopping, errors), shown under
 * Menu › Diagnostics so problems can be reported without a computer. Never sent anywhere.
 * Holds no browsing data: only lifecycle steps and error messages.
 */
object DebugLog {
    private const val FILE = "diagnostics.log"
    private const val MAX_BYTES = 64 * 1024
    private val time = SimpleDateFormat("MM-dd HH:mm:ss.SSS", Locale.US)
    private var file: File? = null

    fun init(ctx: Context) {
        file = File(ctx.applicationContext.filesDir, FILE)
    }

    @Synchronized
    fun log(message: String, error: Throwable? = null) {
        Log.i("DataGuard", message, error)
        val f = file ?: return
        try {
            val line = "${time.format(Date())}  $message" + (error?.let { "\n    ${it.stackTraceToString().lines().take(8).joinToString("\n    ")}" } ?: "")
            if (f.length() > MAX_BYTES) f.writeText(f.readText().takeLast(MAX_BYTES / 2))
            f.appendText(line + "\n")
        } catch (_: Exception) {
        }
    }

    fun read(): String = try { file?.readText().orEmpty() } catch (_: Exception) { "" }

    @Synchronized
    fun clear() {
        file?.delete()
    }
}
