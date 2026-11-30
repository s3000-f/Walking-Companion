package com.soroushfathi.walkingcompanion.session

import android.content.Context
import android.os.SystemClock
import java.io.File

/**
 * Plain-text diagnostic log in the app's external files dir (Android/data/<pkg>/files/diag/diag.log), readable
 * with `adb pull` even on release builds. Lines start with wall-clock ms and elapsedRealtime ms.
 * shortcut: debug aid for verifying steps per walk on real devices; remove once confirmed (HANDOFF next steps).
 */
object DiagLog {
    private var file: File? = null

    fun init(context: Context) {
        if (file == null) file = context.getExternalFilesDir("diag")?.let { File(it, "diag.log") }
    }

    @Synchronized
    fun log(line: String) {
        val f = file ?: return
        runCatching { // a diagnostics failure must never break the timer
            if (f.length() > 5_000_000) f.renameTo(File(f.path + ".old")) // keep at most ~10 MB
            f.appendText("${System.currentTimeMillis()} ${SystemClock.elapsedRealtime()} $line\n")
        }
    }
}
