package jp.noppy.lumamusic.ui

import android.app.Activity
import android.content.pm.ActivityInfo
import android.os.Bundle
import android.view.OrientationEventListener
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

class StandbyController(private val activity: Activity, restored: Bundle? = null) {
    var armed by mutableStateOf(false); private set
    var active by mutableStateOf(false); private set
    private var resumed = false
    private var originalOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
    private var sensor: OrientationEventListener? = null

    init {
        if (restored != null) {
            originalOrientation = restored.getInt("originalOrientation", ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED)
            armed = true
            enter(restored.getInt("landscapeOrientation", ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE))
        }
    }

    internal fun saveState(): Bundle? = if (active) Bundle().apply {
        putInt("originalOrientation", originalOrientation)
        putInt("landscapeOrientation", activity.requestedOrientation)
    } else null

    private fun startListening() {
        if (!armed || !resumed || sensor != null) return
        // Android only reports changes from the listener's last angle, even across disable/enable.
        val listener = object : OrientationEventListener(activity) {
            override fun onOrientationChanged(angle: Int) {
                if (sensor !== this) return
                when (angle) {
                    in 65..115 -> enter(ActivityInfo.SCREEN_ORIENTATION_REVERSE_LANDSCAPE)
                    in 245..295 -> enter(ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE)
                }
            }
        }
        if (listener.canDetectOrientation()) {
            sensor = listener
            listener.enable()
        }
    }

    private fun stopListening() {
        sensor?.disable()
        sensor = null
    }

    private fun enter(orientation: Int) {
        if (activity.requestedOrientation != orientation) activity.requestedOrientation = orientation
        active = true
    }

    fun arm() {
        if (active) return
        if (armed) {
            cancelPending()
            return
        }
        originalOrientation = activity.requestedOrientation
        armed = true
        startListening()
    }

    fun foreground(value: Boolean) {
        resumed = value
        if (resumed) startListening() else stopListening()
    }

    fun cancelPending() {
        if (!active) exit()
    }

    fun exit() {
        if (!armed) return
        stopListening()
        active = false
        armed = false
        if (activity.requestedOrientation != originalOrientation) activity.requestedOrientation = originalOrientation
    }

    fun close() = stopListening()
}
