package jp.noppy.lumamusic.ui

import android.Manifest
import android.app.TimePickerDialog
import android.content.pm.PackageManager
import android.os.Build
import android.text.format.DateFormat
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Cloud
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import jp.noppy.lumamusic.R
import jp.noppy.lumamusic.data.NavidromeSaveProgress
import jp.noppy.lumamusic.data.navidromeIsLocal
import kotlinx.coroutines.launch
import java.util.Calendar
import java.util.Date

internal data class NavidromeStatus(
    val busy: Boolean = false,
    val message: String? = null,
    val failed: Boolean = false,
    val saving: Boolean = false,
    val progress: NavidromeSaveProgress? = null,
)

@Composable
internal fun NavidromeSettings(vm: LumaViewModel) {
    val account by vm.navidromeAccount.collectAsStateWithLifecycle()
    val status by vm.navidromeStatus.collectAsStateWithLifecycle()
    var open by remember { mutableStateOf(false) }
    CraftedGroup(stringResource(R.string.navidrome_source)) {
        CraftedRow("Navidrome", subtitle = account?.address, icon = Icons.Rounded.Cloud, onClick = { open = true })
    }
    if (!open) return

    var address by remember(account) { mutableStateOf(account?.address.orEmpty()) }
    var username by remember(account) { mutableStateOf(account?.username.orEmpty()) }
    var password by remember { mutableStateOf("") }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var checkingPermission by remember { mutableStateOf(false) }
    var permissionDenied by remember { mutableStateOf(false) }
    var pendingAction by remember { mutableStateOf<(() -> Unit)?>(null) }
    val permission = Manifest.permission.ACCESS_LOCAL_NETWORK
    val supportsPermission = remember(context) {
        Build.VERSION.SDK_INT >= 37 && runCatching {
            context.packageManager.getPermissionInfo(permission, 0)
        }.isSuccess
    }
    val requestPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        val action = pendingAction
        pendingAction = null
        checkingPermission = false
        permissionDenied = !granted
        if (granted) action?.invoke()
    }
    fun withNetworkPermission(server: String, action: () -> Unit) {
        permissionDenied = false
        if (!supportsPermission || context.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED) {
            action()
            return
        }
        checkingPermission = true
        scope.launch {
            if (navidromeIsLocal(server)) {
                pendingAction = action
                requestPermission.launch(permission)
            } else {
                checkingPermission = false
                action()
            }
        }
    }
    val enabled = !status.busy && !checkingPermission
    LaunchedEffect(status) {
        if (!status.busy && !status.failed && status.message != null) password = ""
    }
    CraftedSheet("Navidrome", onDismiss = { open = false }) {
        account?.let { connected ->
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                connected.address?.let { server ->
                    CraftedButton(stringResource(R.string.navidrome_refresh), {
                        withNetworkPermission(server) { vm.refreshNavidrome(connected.source) }
                    }, enabled = enabled)
                }
                CraftedButton(stringResource(R.string.navidrome_disconnect), vm::disconnectNavidrome,
                    enabled = enabled, destructive = true)
            }
        }
        val server = account?.address
        NavidromeDownloadSettings(
            vm, enabled, connected = server != null,
            onStart = { server?.let { withNetworkPermission(it, vm::startNavidromeDownload) } },
            onEnable = { server?.let { withNetworkPermission(it) { vm.configureNavidromeDownload(enabled = true) } } },
        )
        when {
            status.saving -> {
                val progress = status.progress
                Text(if (progress == null) stringResource(R.string.navidrome_download_running) else
                    stringResource(R.string.navidrome_download_progress, progress.processed, progress.total))
            }
            status.busy || checkingPermission -> Text(stringResource(R.string.navidrome_syncing))
        }
        if (permissionDenied) {
            Text(stringResource(R.string.navidrome_local_permission), color = MaterialTheme.colorScheme.error)
        }
        status.message?.let { message ->
            Text(message, color = if (status.failed) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface)
        }
        CraftedInput(address, { address = it }, stringResource(R.string.navidrome_address), Modifier.fillMaxWidth(),
            enabled = enabled, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri))
        CraftedInput(username, { username = it }, stringResource(R.string.navidrome_username), Modifier.fillMaxWidth(),
            enabled = enabled)
        CraftedInput(password, { password = it }, stringResource(R.string.navidrome_password), Modifier.fillMaxWidth(),
            enabled = enabled, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
            visualTransformation = PasswordVisualTransformation())
        CraftedButton(
            stringResource(R.string.navidrome_connect), {
                withNetworkPermission(address) { vm.connectNavidrome(address, username, password) }
            },
            primary = true, enabled = enabled && address.isNotBlank() && username.isNotBlank() && password.isNotEmpty(),
        )
        if (address.trimStart().startsWith("http://", ignoreCase = true)) {
            CraftedNote(stringResource(R.string.navidrome_http_note))
        }
    }
}

@Composable
private fun NavidromeDownloadSettings(
    vm: LumaViewModel, enabled: Boolean, connected: Boolean, onStart: () -> Unit, onEnable: () -> Unit,
) {
    val schedule by vm.navidromeDownloadSchedule.collectAsStateWithLifecycle()
    val running by vm.navidromeDownloadRunning.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val hour = schedule.minuteOfDay / 60
    val minute = schedule.minuteOfDay % 60
    val time = DateFormat.getTimeFormat(context).format(Calendar.getInstance().apply {
        set(Calendar.HOUR_OF_DAY, hour)
        set(Calendar.MINUTE, minute)
    }.time)
    if (connected) {
        CraftedButton(stringResource(R.string.navidrome_download_now), onStart, enabled = enabled && !running)
        CraftedNote(stringResource(R.string.navidrome_download_now_note))
    }
    CraftedSwitchRow(
        stringResource(R.string.navidrome_auto_download), schedule.enabled,
        enabled = enabled && (connected || schedule.enabled),
    ) {
        if (it) onEnable() else vm.configureNavidromeDownload(enabled = false)
    }
    if (schedule.enabled) {
        CraftedRow(
            stringResource(R.string.navidrome_download_time), subtitle = time, icon = Icons.Rounded.Schedule,
            onClick = {
                TimePickerDialog(
                    context, { _, selectedHour, selectedMinute ->
                        vm.configureNavidromeDownload(minuteOfDay = selectedHour * 60 + selectedMinute)
                    },
                    hour, minute, DateFormat.is24HourFormat(context),
                ).show()
            },
        )
        val state = when {
            running -> R.string.navidrome_download_running
            schedule.retrying -> R.string.navidrome_download_retrying
            connected && schedule.dueAtMillis in 1..System.currentTimeMillis() -> R.string.navidrome_download_waiting
            else -> null
        }
        state?.let { CraftedNote(stringResource(it)) }
        CraftedNote(stringResource(R.string.navidrome_auto_download_note))
    }
    if (schedule.lastCompletedMillis > 0) {
        val completed = Date(schedule.lastCompletedMillis)
        val day = DateFormat.getDateFormat(context).format(completed)
        val clock = DateFormat.getTimeFormat(context).format(completed)
        CraftedNote(stringResource(R.string.navidrome_download_last_complete, day, clock))
    }
}
