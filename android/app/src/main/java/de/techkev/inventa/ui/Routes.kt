package de.techkev.inventa.ui

import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavHostController
import de.techkev.inventa.data.repo.CaptureLauncher
import kotlinx.serialization.Serializable

/** Tab "Home": top level, location levels and item details. */
@Serializable object HomeRoute
@Serializable data class LocationRoute(val id: String)
@Serializable data class ItemRoute(val id: String)
@Serializable data class MoveRoute(val kind: String, val id: String)
@Serializable object SettingsRoute
@Serializable object InboxRoute
/** "unplaced" (Ohne Ort) or "checked_out" (Entnommen). */
@Serializable data class ItemListRoute(val mode: String)
@Serializable data class PhotoViewerRoute(val itemId: String, val index: Int = 0)
@Serializable data class AddPhotosRoute(val itemId: String)
/** Administration (admins): one section per screen, "" = overview. */
@Serializable data class AdminRoute(val section: String = "")

/** Tab "Erfassen". */
@Serializable object CaptureRoute

/** Bottom navigation: every tab keeps its own back stack. */
fun NavHostController.switchTab(route: Any) = navigate(route) {
    popUpTo(graph.findStartDestination().id) { saveState = true }
    launchSingleTop = true
    restoreState = true
}

/** Capture tab with the camera open in `locationId`. */
fun NavHostController.openCapture(launcher: CaptureLauncher, locationId: String) {
    launcher.request(locationId)
    switchTab(CaptureRoute)
}

/** Home tab, location level of `locationId`. */
fun NavHostController.openLocationInHome(locationId: String) {
    switchTab(HomeRoute)
    navigate(LocationRoute(locationId)) { launchSingleTop = true }
}
