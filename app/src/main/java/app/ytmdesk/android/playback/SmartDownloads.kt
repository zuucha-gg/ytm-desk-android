package app.ytmdesk.android.playback

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import app.ytmdesk.android.DeskApplication
import app.ytmdesk.android.catalog.LibraryCategory
import app.ytmdesk.android.core.Diagnostics
import kotlinx.coroutines.*
import java.util.concurrent.TimeUnit

internal object SmartDownloads {
    const val MAX_TRACKS = 500
    private const val PERIODIC = 481
    private const val FIRST_RUN = 482

    fun apply(context: Context, enabled: Boolean, runOnce: Boolean = false) {
        val scheduler = context.getSystemService(JobScheduler::class.java) ?: return
        if (!enabled) {
            scheduler.cancel(PERIODIC)
            scheduler.cancel(FIRST_RUN)
            return
        }
        fun builder(id: Int) = JobInfo.Builder(id, ComponentName(context, SmartDownloadService::class.java))
            .setRequiredNetworkType(JobInfo.NETWORK_TYPE_UNMETERED)
        if (scheduler.getPendingJob(PERIODIC) == null) {
            scheduler.schedule(builder(PERIODIC).setPeriodic(TimeUnit.DAYS.toMillis(1)).build())
        }
        if (runOnce) scheduler.schedule(builder(FIRST_RUN).build())
    }
}

class SmartDownloadService : JobService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val jobs = mutableMapOf<Int, Job>()
    private val batch = kotlinx.coroutines.sync.Mutex()

    override fun onStartJob(params: JobParameters): Boolean {
        val desk = application as DeskApplication
        if (!desk.preferences.state.value.smartDownloads) return false
        jobs[params.jobId] = scope.launch(start = CoroutineStart.LAZY) {
            try {
                batch.lock()
                try { download(desk) } finally { batch.unlock() }
            } finally {
                if (isActive) {
                    jobs.remove(params.jobId)
                    jobFinished(params, false)
                }
            }
        }.also(Job::start)
        return true
    }

    private suspend fun download(desk: DeskApplication) {
        if (!allowed(desk)) return
        val local = desk.recents.read()
        val account = if (desk.gateway.signedIn && local.size < 16) try {
            desk.gateway.library(LibraryCategory.History, null).tracks
        } catch (cancelled: CancellationException) { throw cancelled }
        catch (error: Exception) {
            Diagnostics.record("offline.smart.history_failed", error)
            emptyList()
        } else emptyList()
        var saved = 0
        for (track in (local + account).distinctBy { it.id }.take(40)) {
            if (saved >= 8 || !allowed(desk)) break
            try {
                if (desk.offline.save(track, automatic = true)) saved++
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (error: Exception) { Diagnostics.record("offline.smart.download_failed", error) }
        }
    }

    private fun allowed(desk: DeskApplication): Boolean {
        val connectivity = getSystemService(ConnectivityManager::class.java) ?: return false
        val network = connectivity.getNetworkCapabilities(connectivity.activeNetwork) ?: return false
        return desk.preferences.state.value.smartDownloads && network.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) &&
            network.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
    }

    override fun onStopJob(params: JobParameters): Boolean {
        jobs.remove(params.jobId)?.cancel()
        return (application as DeskApplication).preferences.state.value.smartDownloads
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }
}
