package com.modelping.app.work

import android.content.Context
import androidx.work.*
import java.util.concurrent.TimeUnit

object Scheduler {
    const val UNIQUE_PROBE = "probe"
    const val UNIQUE_AUTO = "auto-probe"
    const val KEY_MANUAL = "manual"
    const val TAG_MANUAL = "manual-probe"

    private val constraints = Constraints.Builder()
        .setRequiredNetworkType(NetworkType.CONNECTED)
        .build()

    /** Планирует периодический автопрозвон. intervalMinutes == null или auto=false -> только вручную. */
    fun scheduleAuto(context: Context, intervalMinutes: Int?, auto: Boolean, reset: Boolean = false) {
        val wm = WorkManager.getInstance(context)
        if (!auto || intervalMinutes == null) {
            wm.cancelUniqueWork(UNIQUE_AUTO)
            return
        }
        val req = PeriodicWorkRequestBuilder<ProbeWorker>(intervalMinutes.toLong(), TimeUnit.MINUTES)
            .setConstraints(constraints)
            .build()
        if (reset) {
            // Ручной запуск сбрасывает таймер: пересоздаём периодическую задачу
            wm.cancelUniqueWork(UNIQUE_AUTO)
            wm.enqueueUniquePeriodicWork(UNIQUE_AUTO, ExistingPeriodicWorkPolicy.KEEP, req)
        } else {
            wm.enqueueUniquePeriodicWork(UNIQUE_AUTO, ExistingPeriodicWorkPolicy.KEEP, req)
        }
    }

    fun cancelAll(context: Context) {
        WorkManager.getInstance(context).cancelUniqueWork(UNIQUE_PROBE)
        WorkManager.getInstance(context).cancelUniqueWork(UNIQUE_AUTO)
    }

    fun runNow(context: Context, intervalMinutes: Int?, auto: Boolean) {
        WorkManager.getInstance(context).enqueueUniqueWork(
            UNIQUE_PROBE,
            ExistingWorkPolicy.REPLACE,
            OneTimeWorkRequestBuilder<ProbeWorker>()
                .addTag(TAG_MANUAL)
                .setConstraints(constraints)
                .setInputData(workDataOf(KEY_MANUAL to true))
                .build()
        )
        scheduleAuto(context, intervalMinutes, auto, reset = true)
    }

    fun cancelManual(context: Context) {
        WorkManager.getInstance(context).cancelUniqueWork(UNIQUE_PROBE)
    }
}
