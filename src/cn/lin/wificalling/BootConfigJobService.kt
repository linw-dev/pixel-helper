package cn.lin.wificalling

import android.app.job.JobParameters
import android.app.job.JobService
import android.util.Log

/** Runs after unlock. No modem NV writes or network restarts are performed at boot. */
class BootConfigJobService : JobService() {
    @Volatile private var stopped = false

    override fun onStartJob(params: JobParameters): Boolean {
        stopped = false
        Thread({
            var retry = false
            try {
                synchronized(GlobalSettings.operationLock) {
                    val settings = GlobalSettings(this)
                    if (!stopped && settings.needsScanReplay()) {
                        val result = settings.reapplyScans(RootRunner(this))
                        retry = result.getJSONArray("failures").length() > 0 && settings.attempts() < 3
                    }
                }
            } catch (failure: Exception) {
                Log.e("BootConfigJob", "Unable to finish scan configuration replay", failure)
            } finally {
                if (!stopped) jobFinished(params, retry)
            }
        }, "boot-scan-configuration").start()
        return true
    }

    override fun onStopJob(params: JobParameters): Boolean {
        stopped = true
        return GlobalSettings(this).enabled && GlobalSettings(this).attempts() < 3
    }
}
