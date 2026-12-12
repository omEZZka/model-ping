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
    fun scheduleAuto(context: Context, intervalMinutes: Int?, auto: Boolean) {
        val wm = WorkManager.getInstance(context)
        wm.cancelUniqueWork(UNIQUE_AUTO)
        if (!auto || intervalMinutes == null) return
        val req = PeriodicWorkRequestBuilder<ProbeWorker>(intervalMinutes.toLong(), TimeUnit.MINUTES)
            .setConstraints(constraints)
            .build()
        wm.enqueueUniquePeriodicWork(UNIQUE_AUTO, ExistingPeriodicWorkPolicy.KEEP, req)
    }

    fun runNow(context: Context) {
        WorkManager.getInstance(context).enqueueUniqueWork(
            UNIQUE_PROBE,
            ExistingWorkPolicy.REPLACE,
            OneTimeWorkRequestBuilder<ProbeWorker>()
                .addTag(TAG_MANUAL)
                .setConstraints(constraints)
                .setInputData(workDataOf(KEY_MANUAL to true))
                .build()
        )
    }

    fun cancelManual(context: Context) {
        WorkManager.getInstance(context).cancelUniqueWork(UNIQUE_PROBE)
    }
}
