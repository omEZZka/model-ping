package com.modelping.app.work

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import androidx.core.app.NotificationCompat
import androidx.work.CoroutineWorker
import androidx.work.ForegroundInfo
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import com.modelping.app.MainActivity
import com.modelping.app.R
import com.modelping.app.data.ProbeEngine
import com.modelping.app.data.Store
import com.modelping.app.widget.WidgetUpdater

class ProbeWorker(
    context: Context,
    params: WorkerParameters
) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result = LOCK.withLock {
        try {
            probe()
        } catch (e: Exception) {
            (applicationContext as? com.modelping.app.App)?.saveCrashLog("${java.util.Date()} [ProbeWorker]\n${e.stackTraceToString()}\n\n")
            Result.failure()
        }
    }

    private suspend fun probe(): Result {
        val store = Store(applicationContext)
        val engine = ProbeEngine()
        val settings = store.loadSettings()
        val providers = store.loadProviders()
        val favorites = store.loadFavorites()

        if (favorites.isEmpty()) {
            WidgetUpdater.update(applicationContext)
            return Result.success()
        }

        try {
            setForeground(foregroundInfo("Прозвон ${favorites.size} избранных моделей…"))
        } catch (_: Exception) { /* без foreground — всё равно работаем */ }

        val priorResults = store.loadResults().toMutableList()
        engine.probeAll(
            providers = providers,
            favorites = favorites,
            settings = settings,
            onResult = { result ->
                synchronized(priorResults) {
                    priorResults.removeAll { it.modelId == result.modelId && it.providerId == result.providerId }
                    priorResults.add(result)
                    store.saveResults(priorResults)
                }
                WidgetUpdater.update(applicationContext)
            },
            onProgress = { done, total, current ->
                setProgressAsync(
                    workDataOf("done" to done, "total" to total, "current" to (current ?: ""))
                )
            },
        )
        WidgetUpdater.update(applicationContext)
        return Result.success()
    }

    private fun foregroundInfo(text: String): ForegroundInfo {
        val nm = applicationContext.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, "Прозвон моделей", NotificationManager.IMPORTANCE_LOW)
        )
        val pi = PendingIntent.getActivity(
            applicationContext, 0,
            Intent(applicationContext, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notification = NotificationCompat.Builder(applicationContext, CHANNEL_ID)
            .setContentTitle("ModelPing")
            .setContentText(text)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentIntent(pi)
            .setOngoing(true)
            .setSilent(true)
            .build()
        return ForegroundInfo(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
    }

    private companion object {
        const val CHANNEL_ID = "modelping_probe"
        const val NOTIFICATION_ID = 1
        val LOCK = Mutex()
    }
}
