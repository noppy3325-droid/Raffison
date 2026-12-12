package jp.noppy.lumamusic.ui

import android.app.Activity
import android.content.pm.ActivityInfo
import android.view.OrientationEventListener
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

class StandbyController(private val activity: Activity) {
    var armed by mutableStateOf(false); private set
    var active by mutableStateOf(false); private set
    private var resumed = false
    private var originalOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
    private var sensor: OrientationEventListener? = null

    private fun startListening() {
        if (!armed || !resumed || sensor != null) return
        // Android only reports changes from the listener's last angle, even across disable/enable.
        val listener = object : OrientationEventListener(activity) {
            override fun onOrientationChanged(angle: Int) {
                if (sensor !== this) return
                when (angle) {
                    in 65..115 -> enter(ActivityInfo.SCREEN_ORIENTATION_REVERSE_LANDSCAPE)
                    in 245..295 -> enter(ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE)
                    in 0..25, in 335..359, in 155..205 -> if (active) exit()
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
        if (armed) {
            exit()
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

    fun exit() {
        if (!armed) return
        stopListening()
        active = false
        armed = false
        if (activity.requestedOrientation != originalOrientation) activity.requestedOrientation = originalOrientation
    }

    fun close() = exit()
}
