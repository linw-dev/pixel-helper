package cn.lin.wificalling

import android.app.job.JobInfo
import android.app.job.JobScheduler
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent

class BootConfigReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == Intent.ACTION_BOOT_COMPLETED || intent.action == Intent.ACTION_MY_PACKAGE_REPLACED) {
            schedule(context)
            WifiIpv6Service.resume(context)
            VpnFallbackService.resume(context, intent.action == Intent.ACTION_BOOT_COMPLETED)
        }
    }

    companion object {
        private const val JOB_ID = 20003

        fun schedule(context: Context) {
            val settings = GlobalSettings(context)
            if (!settings.needsScanReplay() || settings.attempts() >= 3) return
            val scheduler = context.getSystemService(JobScheduler::class.java)
            if (scheduler.getPendingJob(JOB_ID) != null) return
            scheduler.schedule(JobInfo.Builder(JOB_ID, ComponentName(context, BootConfigJobService::class.java))
                .setMinimumLatency(5000)
                .setBackoffCriteria(30000, JobInfo.BACKOFF_POLICY_EXPONENTIAL)
                .setPersisted(true).build())
        }

        fun cancel(context: Context) {
            context.getSystemService(JobScheduler::class.java).cancel(JOB_ID)
        }
    }
}
