// Brings NotchLinkService back after the system kills it. Some vendors (Xiaomi, Oppo, Vivo…) kill foreground services
// when the user clears recents or memory runs low, and ignore START_STICKY, so the Mac loses the phone until someone
// opens the app. Three things revive it: this job, BootReceiver and NotificationForwarder.
package ar.talarico.notchlink

import android.app.AppOpsManager
import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Process
import android.util.Log

class KeepAlive : JobService() {
    override fun onStartJob(params: JobParameters?): Boolean {
        revive(this)
        return false
    }

    override fun onStopJob(params: JobParameters?) = false

    companion object {
        private const val JOB = 1
        private const val PERIOD_MS = 15 * 60 * 1000L  // the shortest period Android allows

        /** Checks every 15 minutes, with a network up, that the service is alive. Called when the service starts. */
        fun schedule(context: Context) {
            val scheduler = context.getSystemService(JobScheduler::class.java)
            // Scheduling again would restart the 15 minutes.
            if (scheduler.getPendingJob(JOB) != null) return
            val job = JobInfo.Builder(JOB, ComponentName(context, KeepAlive::class.java))
                .setPeriodic(PERIOD_MS)
                .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                .setPersisted(true)
                .build()
            scheduler.schedule(job)
        }

        /** Stops the periodic check. Called when the user turns NotchLink off. */
        fun cancel(context: Context) = context.getSystemService(JobScheduler::class.java).cancel(JOB)

        /** Starts the service, or makes it announce again if it is running. Does nothing if the user turned it off. */
        fun revive(context: Context) {
            NotchLink.init(context)
            if (NotchLink.turnedOff) return
            // Android 12+ only allows this from the background if the app is exempt from battery optimization.
            runCatching { NotchLinkService.start(context, NotchLinkService.ACTION_ANNOUNCE) }
                .onFailure { Log.w("NotchLink", "can't restart in the background", it) }
        }
    }
}

/** Xiaomi's "Autostart" permission: while it is off, HyperOS and MIUI don't let the service restart after killing it. */
object Autostart {
    // Xiaomi's own app-op for Autostart. It has no public name, hence the reflection.
    private const val OP_AUTO_START = 10008

    /** false only if this is a Xiaomi phone with Autostart off; true everywhere else, or if it can't be read. */
    fun allowed(context: Context): Boolean = runCatching {
        val int = Int::class.javaPrimitiveType
        val check = AppOpsManager::class.java.getMethod("checkOpNoThrow", int, int, String::class.java)
        val appOps = context.getSystemService(AppOpsManager::class.java)
        check.invoke(appOps, OP_AUTO_START, Process.myUid(), context.packageName) == AppOpsManager.MODE_ALLOWED
    }.getOrDefault(true)

    /** true on phones that have Xiaomi's Autostart screen. */
    fun exists(context: Context) = settings().resolveActivity(context.packageManager) != null

    /** Xiaomi's screen where Autostart is turned on. */
    fun settings(): Intent = Intent().setClassName(
        "com.miui.securitycenter", "com.miui.permcenter.autostart.AutoStartManagementActivity",
    )
}
