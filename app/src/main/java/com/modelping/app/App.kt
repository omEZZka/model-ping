package com.modelping.app

import android.app.Application
import android.content.ContentValues
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import com.modelping.app.data.ProbeEngine

class App : Application() {
    val engine: ProbeEngine by lazy { ProbeEngine() }

    override fun onCreate() {
        super.onCreate()
        val prev = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, e ->
            saveCrashLog("${java.util.Date()} [${thread.name}]\n${e.stackTraceToString()}\n\n")
            if (prev != null) prev.uncaughtException(thread, e)
            else android.os.Process.killProcess(android.os.Process.myPid())
        }
    }

    /** Пишем краш в общедоступные Загрузки: файл виден пользователю и инструментам. */
    fun saveCrashLog(text: String) {
        runCatching {
            if (Build.VERSION.SDK_INT >= 29) {
                val values = ContentValues().apply {
                    put(MediaStore.MediaColumns.DISPLAY_NAME, "modelping-crash.txt")
                    put(MediaStore.MediaColumns.MIME_TYPE, "text/plain")
                    put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
                }
                val uri = contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                if (uri != null) contentResolver.openOutputStream(uri)?.use { it.write(text.toByteArray()) }
            } else {
                val dir = getExternalFilesDir(null) ?: filesDir
                java.io.File(dir, "crash.txt").appendText(text)
            }
        }
    }
}
