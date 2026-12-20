package jp.noppy.lumamusic.data

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.await
import androidx.work.workDataOf
import jp.noppy.lumamusic.LumaApp
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import java.time.Duration
import java.time.Instant
import java.time.LocalTime
import java.time.ZonedDateTime
import java.util.UUID
import java.util.concurrent.TimeUnit

private const val DownloadTag = "navidrome-auto-download"
private const val GenerationKey = "generation"
private const val ScheduledAtKey = "scheduled-at"

internal fun nextNavidromeDownload(now: ZonedDateTime, minuteOfDay: Int): ZonedDateTime {
    val time = LocalTime.of(minuteOfDay / 60, minuteOfDay % 60)
    val today = now.toLocalDate()
    val occurrence = today.atTime(time).atZone(now.zone)
    return if (occurrence.isAfter(now)) occurrence else today.plusDays(1).atTime(time).atZone(now.zone)
}

internal class NavidromeAutoDownload(private val context: Context, private val settings: SettingsRepository) {
    private val changes = Mutex()
    private val work get() = WorkManager.getInstance(context)

    suspend fun restore() = changes.withLock {
        val schedule = settings.navidromeDownloadSchedule.first()
        if (schedule.enabled && work.getWorkInfosByTagFlow(schedule.generation).first().none { !it.state.isFinished }) {
            enqueue(schedule)
        }
    }

    suspend fun configure(enabled: Boolean? = null, minuteOfDay: Int? = null) = changes.withLock {
        val previous = settings.navidromeDownloadSchedule.first()
        val schedule = previous.copy(
            enabled = enabled ?: previous.enabled,
            minuteOfDay = minuteOfDay ?: previous.minuteOfDay,
            generation = UUID.randomUUID().toString(),
        )
        settings.saveNavidromeDownloadSchedule(schedule)
        work.cancelAllWorkByTag(DownloadTag).await()
        if (schedule.enabled) enqueue(schedule)
    }

    suspend fun complete(generation: String, scheduledAt: Instant) = changes.withLock {
        val schedule = settings.navidromeDownloadSchedule.first()
        if (schedule.enabled && schedule.generation == generation) enqueue(schedule, scheduledAt)
    }

    private suspend fun enqueue(schedule: NavidromeDownloadSchedule, after: Instant = Instant.MIN) {
        val now = ZonedDateTime.now()
        val reference = if (after.isAfter(now.toInstant())) after.atZone(now.zone) else now
        val due = nextNavidromeDownload(reference, schedule.minuteOfDay).toInstant()
        val wifi = NetworkRequest.Builder().addTransportType(NetworkCapabilities.TRANSPORT_WIFI).build()
        val request = OneTimeWorkRequestBuilder<NavidromeDownloadWorker>()
            .addTag(DownloadTag)
            .addTag(schedule.generation)
            .setInitialDelay(Duration.between(now.toInstant(), due).toMillis(), TimeUnit.MILLISECONDS)
            .setConstraints(Constraints.Builder().setRequiredNetworkRequest(wifi, NetworkType.CONNECTED).build())
            .setBackoffCriteria(BackoffPolicy.LINEAR, 30, TimeUnit.SECONDS)
            .setInputData(workDataOf(GenerationKey to schedule.generation, ScheduledAtKey to due.toEpochMilli()))
            .build()
        work.enqueueUniqueWork("$DownloadTag-${schedule.generation}-$due", ExistingWorkPolicy.KEEP, request).await()
    }
}

internal class NavidromeDownloadWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val app = applicationContext as LumaApp
        val generation = inputData.getString(GenerationKey) ?: return Result.failure()
        val scheduledAt = Instant.ofEpochMilli(inputData.getLong(ScheduledAtKey, 0))
        val schedule = app.settings.navidromeDownloadSchedule.first()
        if (!schedule.enabled || schedule.generation != generation) return Result.success()
        val connections = app.getSystemService(ConnectivityManager::class.java)
        // Open every connection on the Wi-Fi network, so a network switch cannot move a download to mobile data.
        val wifi = sequenceOf(network, connections.activeNetwork).filterNotNull().firstOrNull { candidate ->
            val caps = connections.getNetworkCapabilities(candidate)
            caps?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true &&
                caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN)
        } ?: return Result.retry()

        val complete = withTimeoutOrNull(TimeUnit.MINUTES.toMillis(7)) { app.navidrome.saveMissingOffline(wifi) }
        if (complete == null || (!complete && runAttemptCount < 2)) return Result.retry()
        app.navidromeAutoDownload.complete(generation, scheduledAt)
        return Result.success()
    }
}
