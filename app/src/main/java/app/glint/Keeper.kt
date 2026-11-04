package app.glint

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent

/**
 * Keeps Glint's notification reader connected. Some phones cut it in the background to save
 * battery and never reconnect it, so notifications stop glowing until Glint is opened again.
 * Every way back in (this job, the phone starting, Glint being updated, the screen turning on)
 * asks Android to reconnect it, and the reader then catches up with whatever is in the tray.
 */
object Keeper {
    private const val JOB_ID = 7302
    private const val RETRY_JOB_ID = 7303
    private const val RETRY_ATTEMPT = "keeper_retry_attempt"

    /** Checks the connection about every 15 minutes (Android's shortest repeat), also after a restart. */
    fun schedule(c: Context) {
        val js = c.getSystemService(JobScheduler::class.java) ?: return
        if (js.getPendingJob(JOB_ID) != null) return
        val job = JobInfo.Builder(JOB_ID, ComponentName(c, KeeperJob::class.java))
            .setPeriodic(15 * 60 * 1000L)
            .setPersisted(true)
            .build()
        runCatching { js.schedule(job) }
    }

    /** Reconnects the reader if it dropped; if it's connected, picks up anything it may have missed. */
    fun check(c: Context) {
        Store.init(c)
        GlowController.init(c)
        if (!GlowController.hasNotificationAccess()) {
            cancelRetry(c)
            return
        }
        if (EdgeListener.connected()) {
            cancelRetry(c)
            EdgeListener.rescan()
        } else {
            EdgeListener.ensureBound(c)
            retry(c)
        }
    }

    /**
     * A dropped reader normally reconnects immediately. If it doesn't, Android's 15-minute job is too
     * slow, so this adds a short persisted one-shot retry with backoff. It stops as soon as the reader
     * reconnects; if notification access is gone, there is nothing to retry.
     */
    fun retry(c: Context) {
        if (!GlowController.hasNotificationAccess()) { cancelRetry(c); return }
        val js = c.getSystemService(JobScheduler::class.java) ?: return
        if (js.getPendingJob(RETRY_JOB_ID) != null) return
        Prefs.init(c)
        val attempt = Prefs.raw().getInt(RETRY_ATTEMPT, 0)
        val delay = when (attempt) {
            0 -> 30_000L
            1 -> 2 * 60_000L
            2 -> 5 * 60_000L
            else -> 15 * 60_000L
        }
        val job = JobInfo.Builder(RETRY_JOB_ID, ComponentName(c, KeeperJob::class.java))
            .setMinimumLatency(delay)
            .setOverrideDeadline(delay + 60_000L)
            .setPersisted(true)
            .build()
        runCatching {
            js.cancel(RETRY_JOB_ID)
            js.schedule(job)
            Prefs.raw().edit().putInt(RETRY_ATTEMPT, attempt + 1).apply()
        }
    }

    /** The reader is back, or notification access was removed: stop the retry ladder. */
    fun cancelRetry(c: Context) {
        val js = c.getSystemService(JobScheduler::class.java) ?: return
        runCatching { js.cancel(RETRY_JOB_ID) }
        Prefs.init(c)
        Prefs.raw().edit().putInt(RETRY_ATTEMPT, 0).apply()
    }
}

class KeeperJob : JobService() {
    override fun onStartJob(params: JobParameters?): Boolean {
        Keeper.check(this)
        return false
    }

    override fun onStopJob(params: JobParameters?): Boolean = true
}

/** The phone finished starting, or Glint was just updated: reconnect and keep checking. */
class KeeperBoot : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        if (i.action != Intent.ACTION_BOOT_COMPLETED && i.action != Intent.ACTION_MY_PACKAGE_REPLACED) return
        Keeper.schedule(c)
        Keeper.check(c)
    }
}
