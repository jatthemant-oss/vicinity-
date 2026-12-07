package com.vicinity.app

import android.app.Application
import android.util.Log
import java.io.File

/**
 * Catches any uncaught exception, writes the stack trace to a file and then
 * hands control back to the system. The next launch shows a readable report
 * instead of a silent crash.
 */
class VicinityApp : Application() {

    override fun onCreate() {
        super.onCreate()
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            runCatching {
                File(filesDir, CRASH_FILE).writeText(
                    buildString {
                        append(error.toString()).append("\n\n")
                        append(Log.getStackTraceString(error))
                    }
                )
            }
            previous?.uncaughtException(thread, error)
        }
    }

    companion object {
        const val CRASH_FILE = "last_crash.txt"
    }
}
