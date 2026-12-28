package de.techkev.inventa.ui.components

import android.app.Activity
import android.content.pm.ActivityInfo

/**
 * The only place that sets the screen orientation. Two reasons keep the app in portrait: the
 * user's setting (applied by MainActivity) and an open camera screen. Main thread only.
 * Large screens may ignore the request (Android 16+).
 */
object ScreenOrientation {
    private var landscapeAllowed = true

    // Counted: during a screen transition two camera previews can be composed at once.
    private var cameras = 0

    fun setLandscapeAllowed(activity: Activity, allowed: Boolean) {
        val wasAllowed = landscapeAllowed
        landscapeAllowed = allowed
        // Unlock only if the setting changed: this also runs when the activity is recreated by the
        // rotation of a camera screen, and unlocking then would rotate back and start a loop.
        if (!allowed) lock(activity) else if (!wasAllowed && cameras == 0) unlock(activity)
    }

    fun cameraOpened(activity: Activity) {
        if (cameras++ == 0) lock(activity)
    }

    fun cameraClosed(activity: Activity) {
        // Not while the activity is recreated by the rotation itself, see above.
        if (--cameras == 0 && landscapeAllowed && !activity.isChangingConfigurations) unlock(activity)
    }

    private fun lock(activity: Activity) {
        activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
    }

    private fun unlock(activity: Activity) {
        activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
    }
}
