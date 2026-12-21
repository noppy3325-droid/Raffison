package jp.noppy.lumamusic.data

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.os.Build
import android.util.Log
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.OutOfQuotaPolicy
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.await
import androidx.work.workDataOf
import jp.noppy.lumamusic.LumaApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import java.io.IOException
import java.time.Instant
import java.time.LocalTime
import java.time.ZonedDateTime
import java.util.UUID
import java.util.concurrent.TimeUnit

private const val LegacyDownloadTag = "navidrome-auto-download"
private const val DownloadTag = "navidrome-nightly"
private const val TransferTag = "navidrome-nightly-transfer"
private const val GenerationKey = "generation"
private const val ScheduledAtKey = "scheduled-at"

internal fun nextNavidromeDownload(now: ZonedDateTime, minuteOfDay: Int): ZonedDateTime {
    val time = LocalTime.of(minuteOfDay / 60, minuteOfDay % 60)
    val today = now.toLocalDate()
    val occurrence = today.atTime(time).atZone(now.zone)
    return if (occurrence.isAfter(now)) occurrence else today.plusDays(1).atTime(time).atZone(now.zone)
}

internal fun pendingNavidromeDownload(now: ZonedDateTime, minuteOfDay: Int, dueAtMillis: Long): Instant {
    if (dueAtMillis > 0) return Instant.ofEpochMilli(dueAtMillis)
    val previous = nextNavidromeDownload(now, minuteOfDay).toLocalDate().minusDays(1)
    return previous.atTime(minuteOfDay / 60, minuteOfDay % 60).atZone(now.zone).toInstant()
}

internal class NavidromeAutoDownload(private val context: Context, private val settings: SettingsRepository) {
    private val changes = Mutex()
    private val work get() = WorkManager.getInstance(context)
    private val alarms get() = context.getSystemService(AlarmManager::class.java)
    private val alarmIntent get() = PendingIntent.getBroadcast(
        context, 0, Intent(context, NavidromeDownloadAlarm::class.java), PendingIntent.FLAG_IMMUTABLE,
    )

    val running get() = work.getWorkInfosByTagFlow(TransferTag).map { jobs -> jobs.any { it.state == WorkInfo.State.RUNNING } }

    suspend fun restore() = changes.withLock {
        val saved = settings.navidromeDownloadSchedule.first()
        if (!saved.enabled) return@withLock
        val schedule = if (saved.dueAtMillis > 0) saved else saved.copy(
            generation = UUID.randomUUID().toString(),
            dueAtMillis = pendingNavidromeDownload(ZonedDateTime.now(), saved.minuteOfDay, 0).toEpochMilli(),
        ).also { settings.saveNavidromeDownloadSchedule(it) }
        scheduleWork(schedule)
        if (saved.dueAtMillis == 0L) work.cancelAllWorkByTag(LegacyDownloadTag).await()
    }

    suspend fun configure(enabled: Boolean? = null, minuteOfDay: Int? = null) = changes.withLock {
        val previous = settings.navidromeDownloadSchedule.first()
        val time = minuteOfDay ?: previous.minuteOfDay
        val schedule = previous.copy(
            enabled = enabled ?: previous.enabled,
            minuteOfDay = time,
            generation = UUID.randomUUID().toString(),
            dueAtMillis = nextNavidromeDownload(ZonedDateTime.now(), time).toInstant().toEpochMilli(),
            retrying = false,
        )
        settings.saveNavidromeDownloadSchedule(schedule)
        alarms.cancel(alarmIntent)
        work.cancelAllWorkByTag(DownloadTag).await()
        work.cancelAllWorkByTag(LegacyDownloadTag).await()
        if (schedule.enabled) scheduleWork(schedule)
    }

    suspend fun startNow() = changes.withLock {
        val previous = settings.navidromeDownloadSchedule.first()
        if (!previous.enabled) return@withLock
        val now = System.currentTimeMillis()
        val schedule = if (previous.dueAtMillis in 1..now) previous else previous.copy(dueAtMillis = now)
        if (schedule != previous) {
            settings.saveNavidromeDownloadSchedule(schedule)
            work.cancelUniqueWork(previous.workName("wake")).await()
        }
        val name = schedule.workName("transfer")
        if (work.getWorkInfosForUniqueWorkFlow(name).first().none { it.state == WorkInfo.State.RUNNING }) {
            enqueueTransfer(schedule, ExistingWorkPolicy.REPLACE)
        }
    }

    suspend fun finish(generation: String, scheduledAt: Long, complete: Boolean) = changes.withLock {
        val schedule = settings.navidromeDownloadSchedule.first()
        if (!schedule.matches(generation, scheduledAt)) return@withLock
        if (!complete) {
            if (!schedule.retrying) settings.saveNavidromeDownloadSchedule(schedule.copy(retrying = true))
            return@withLock
        }
        val now = ZonedDateTime.now()
        val reference = maxOf(now.toInstant(), Instant.ofEpochMilli(scheduledAt)).atZone(now.zone)
        val next = schedule.copy(
            dueAtMillis = nextNavidromeDownload(reference, schedule.minuteOfDay).toInstant().toEpochMilli(),
            lastCompletedMillis = now.toInstant().toEpochMilli(),
            retrying = false,
        )
        settings.saveNavidromeDownloadSchedule(next)
        scheduleWork(next)
    }

    private suspend fun scheduleWork(schedule: NavidromeDownloadSchedule) {
        val delay = schedule.dueAtMillis - System.currentTimeMillis()
        if (delay <= 0) {
            enqueueTransfer(schedule, ExistingWorkPolicy.KEEP)
            return
        }
        // WorkManager's delayed trigger also persists across reboots and can recover a missed alarm.
        val trigger = OneTimeWorkRequestBuilder<NavidromeDownloadTrigger>()
            .addTag(DownloadTag)
            .setInitialDelay(delay, TimeUnit.MILLISECONDS)
            .build()
        work.enqueueUniqueWork(schedule.workName("wake"), ExistingWorkPolicy.KEEP, trigger).await()
        alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, schedule.dueAtMillis, alarmIntent)
    }

    private suspend fun enqueueTransfer(schedule: NavidromeDownloadSchedule, policy: ExistingWorkPolicy) {
        val wifi = NetworkRequest.Builder().addTransportType(NetworkCapabilities.TRANSPORT_WIFI).build()
        val request = OneTimeWorkRequestBuilder<NavidromeDownloadWorker>()
            .addTag(DownloadTag)
            .addTag(TransferTag)
            .setConstraints(Constraints.Builder().setRequiredNetworkRequest(wifi, NetworkType.CONNECTED).build())
            .setBackoffCriteria(BackoffPolicy.LINEAR, 2, TimeUnit.MINUTES)
            .setInputData(workDataOf(GenerationKey to schedule.generation, ScheduledAtKey to schedule.dueAtMillis))
            .apply {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
                }
            }.build()
        work.enqueueUniqueWork(schedule.workName("transfer"), policy, request).await()
    }
}

private fun NavidromeDownloadSchedule.workName(step: String) = "$DownloadTag-$step-$generation-$dueAtMillis"
private fun NavidromeDownloadSchedule.matches(runGeneration: String, scheduledAt: Long) =
    enabled && generation == runGeneration && dueAtMillis == scheduledAt

internal class NavidromeDownloadTrigger(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        (applicationContext as LumaApp).navidromeAutoDownload.restore()
        return Result.success()
    }
}

class NavidromeDownloadAlarm : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                (context.applicationContext as LumaApp).navidromeAutoDownload.restore()
            } catch (failure: Exception) {
                Log.w("NavidromeDownload", "Could not restore the download schedule", failure)
            } finally {
                pending.finish()
            }
        }
    }
}

internal class NavidromeDownloadWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val app = applicationContext as LumaApp
        val generation = inputData.getString(GenerationKey) ?: return Result.failure()
        val scheduledAt = inputData.getLong(ScheduledAtKey, 0)
        val schedule = app.settings.navidromeDownloadSchedule.first()
        if (!schedule.matches(generation, scheduledAt)) {
            // The stored occurrence may have advanced just before a process stop.
            app.navidromeAutoDownload.restore()
            return Result.success()
        }
        val connections = app.getSystemService(ConnectivityManager::class.java)
        // Bind the request to Wi-Fi so a network switch cannot move a download onto mobile data.
        val wifi = sequenceOf(network, connections.activeNetwork).filterNotNull().firstOrNull { candidate ->
            val caps = connections.getNetworkCapabilities(candidate)
            caps?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true &&
                caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN)
        } ?: return Result.retry()

        val complete = try {
            withTimeoutOrNull(TimeUnit.MINUTES.toMillis(7)) { app.navidrome.saveMissingOffline(wifi) } == true
        } catch (_: IOException) {
            false
        }
        app.navidromeAutoDownload.finish(generation, scheduledAt, complete)
        return if (complete) Result.success() else Result.retry()
    }
}
