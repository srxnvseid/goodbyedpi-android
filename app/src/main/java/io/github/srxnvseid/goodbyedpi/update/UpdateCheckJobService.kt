package io.github.srxnvseid.goodbyedpi.update

import android.app.job.JobParameters
import android.app.job.JobService
import io.github.srxnvseid.goodbyedpi.Settings

class UpdateCheckJobService : JobService() {

    @Volatile
    private var worker: Thread? = null

    override fun onStartJob(params: JobParameters): Boolean {
        if (!Settings(this).autoUpdateCheck) {
            UpdateScheduler.cancel(this)
            return false
        }
        val t = Thread({
            try {
                UpdateChecker.probe(applicationContext, notify = true)
            } catch (_: Exception) {
            } finally {
                jobFinished(params, false)
            }
        }, "gdpi-update-job")
        worker = t
        t.start()
        return true
    }

    override fun onStopJob(params: JobParameters): Boolean {
        worker?.interrupt()
        worker = null
        return true
    }
}
