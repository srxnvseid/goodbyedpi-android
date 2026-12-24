package io.github.srxnvseid.goodbyedpi.update

import android.app.job.JobInfo
import android.app.job.JobScheduler
import android.content.ComponentName
import android.content.Context
import io.github.srxnvseid.goodbyedpi.Settings

/** Periodic background update check via JobScheduler (no extra libraries). */
object UpdateScheduler {

    const val JOB_ID = 1001

    /** Schedules (or cancels) the job to match the two switches it serves. */
    fun sync(context: Context) {
        if (needed(context)) schedule(context) else cancel(context)
    }

    fun needed(context: Context): Boolean =
        Settings(context).let { it.autoUpdateCheck || it.announcements }

    fun schedule(context: Context) {
        val js = context.getSystemService(JobScheduler::class.java) ?: return
        val pending = js.getPendingJob(JOB_ID)
        if (pending != null && pending.intervalMillis == UpdatePolicy.BACKGROUND_INTERVAL_MS) return
        // Older versions scheduled a 12-hour job; replace it with the faster one.
        val job = JobInfo.Builder(JOB_ID, ComponentName(context, UpdateCheckJobService::class.java))
            .setPeriodic(maxOf(UpdatePolicy.BACKGROUND_INTERVAL_MS, JobInfo.getMinPeriodMillis()))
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
