package io.github.srxnvseid.goodbyedpi.update

import android.app.job.JobInfo
import android.app.job.JobScheduler
import android.content.ComponentName
import android.content.Context
import io.github.srxnvseid.goodbyedpi.Settings

/** Periodic background update check via JobScheduler (no extra libraries). */
object UpdateScheduler {

    const val JOB_ID = 1001

    /** Schedules (or cancels) the job to match the "check automatically" switch. */
    fun sync(context: Context) {
        if (Settings(context).autoUpdateCheck) schedule(context) else cancel(context)
    }

    fun schedule(context: Context) {
        val js = context.getSystemService(JobScheduler::class.java) ?: return
        if (js.getPendingJob(JOB_ID) != null) return
        val job = JobInfo.Builder(JOB_ID, ComponentName(context, UpdateCheckJobService::class.java))
            .setPeriodic(UpdatePolicy.BACKGROUND_INTERVAL_MS)
            .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
            .setPersisted(true)
            .build()
        try {
            js.schedule(job)
        } catch (_: Exception) {
        }
    }

    fun cancel(context: Context) {
        context.getSystemService(JobScheduler::class.java)?.cancel(JOB_ID)
    }
}
