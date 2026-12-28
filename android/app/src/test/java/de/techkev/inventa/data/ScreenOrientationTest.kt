package de.techkev.inventa.data

import android.app.Activity
import android.content.Context
import android.content.pm.ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
import android.content.pm.ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
import androidx.test.core.app.ApplicationProvider
import de.techkev.inventa.data.prefs.AppPrefs
import de.techkev.inventa.ui.components.ScreenOrientation
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class ScreenOrientationTest {
    private val activity = Robolectric.buildActivity(Activity::class.java).setup().get()

    @Test
    fun settingLocksAndUnlocks() {
        ScreenOrientation.setLandscapeAllowed(activity, false)
        assertEquals(SCREEN_ORIENTATION_PORTRAIT, activity.requestedOrientation)
        ScreenOrientation.setLandscapeAllowed(activity, true)
        assertEquals(SCREEN_ORIENTATION_UNSPECIFIED, activity.requestedOrientation)
    }

    @Test
    fun closingTheCameraKeepsTheSetting() {
        ScreenOrientation.setLandscapeAllowed(activity, false)
        ScreenOrientation.cameraOpened(activity)
        ScreenOrientation.cameraClosed(activity)
        assertEquals(SCREEN_ORIENTATION_PORTRAIT, activity.requestedOrientation)
        ScreenOrientation.setLandscapeAllowed(activity, true)
    }

    @Test
    fun cameraStaysInPortraitWhenLandscapeIsAllowed() {
        ScreenOrientation.cameraOpened(activity)
        ScreenOrientation.setLandscapeAllowed(activity, true) // activity recreated by the rotation
        assertEquals(SCREEN_ORIENTATION_PORTRAIT, activity.requestedOrientation)
        ScreenOrientation.cameraClosed(activity)
        assertEquals(SCREEN_ORIENTATION_UNSPECIFIED, activity.requestedOrientation)
    }

    @Test
    fun settingIsReadBeforeTheFirstScreen() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val prefs = AppPrefs(context)
        prefs.setAllowLandscape(false)
        withTimeout(5_000) { prefs.settings.first { !it.allowLandscape } }
        // A new start has the stored value at once, without a moment in landscape.
        assertFalse(AppPrefs(context).settings.value.allowLandscape)
        prefs.setAllowLandscape(true)
    }
}
