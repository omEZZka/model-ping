package com.modelping.app

import android.app.Application
import com.modelping.app.data.ProbeEngine

class App : Application() {
    val engine: ProbeEngine by lazy { ProbeEngine() }

    override fun onCreate() {
        super.onCreate()
        val prev = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, e ->
            runCatching {
                val dir = getExternalFilesDir(null) ?: filesDir
                java.io.File(dir, "crash.txt").appendText("${java.util.Date()} [${thread.name}]\n${e.stackTraceToString()}\n\n")
            }
            if (prev != null) prev.uncaughtException(thread, e)
            else android.os.Process.killProcess(android.os.Process.myPid())
        }
    }
}
