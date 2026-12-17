package jp.noppy.lumamusic.ui

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import jp.noppy.lumamusic.R
import jp.noppy.lumamusic.data.Track

@Composable
internal fun NavidromeOfflineMenu(track: Track, vm: LumaViewModel, close: () -> Unit) {
    val savedTracks by vm.navidromeOfflineTracks.collectAsStateWithLifecycle()
    val operations by vm.navidromeOfflineOperations.collectAsStateWithLifecycle()
    val saved = track.uri in savedTracks
    val working = track.uri in operations
    val label = when {
        working -> R.string.navidrome_offline_working
        saved -> R.string.navidrome_offline_remove
        else -> R.string.navidrome_offline_save
    }
    DropdownMenuItem(
        text = { Text(stringResource(label)) },
        leadingIcon = { Icon(if (saved) Icons.Rounded.DeleteOutline else Icons.Rounded.Download, null) },
        enabled = !working,
        onClick = { close(); vm.changeNavidromeOffline(track, save = !saved) },
    )
}
