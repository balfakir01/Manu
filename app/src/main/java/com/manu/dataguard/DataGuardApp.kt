package com.manu.dataguard

import android.app.Application
import android.content.Context
import android.os.Build
import java.io.File

/**
 * Saves the details of any crash to a file on the phone, so the next time the app opens it can
 * show them (and the user can copy them to report the problem). Nothing is sent anywhere.
 */
class DataGuardApp : Application() {

    companion object {
        private const val FILE = "last_crash.txt"

        fun lastCrash(ctx: Context): String? =
            File(ctx.filesDir, FILE).takeIf { it.exists() }?.readText()?.takeIf { it.isNotBlank() }

        fun clearCrash(ctx: Context) {
            File(ctx.filesDir, FILE).delete()
        }
    }

    override fun onCreate() {
        super.onCreate()
        DebugLog.init(this)
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            DebugLog.log("CRASH on thread ${thread.name}", error)
            try {
                val info = packageManager.getPackageInfo(packageName, 0)
                File(filesDir, FILE).writeText(
                    "Data Guard ${info.versionName} · Android ${Build.VERSION.RELEASE} (SDK ${Build.VERSION.SDK_INT}) · " +
                        "${Build.MANUFACTURER} ${Build.MODEL}\nThread: ${thread.name}\n\n${error.stackTraceToString()}"
                )
            } catch (_: Throwable) {
            }
            previous?.uncaughtException(thread, error)
        }
    }
}
