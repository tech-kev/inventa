package de.techkev.inventa.ui

import kotlinx.serialization.Serializable

@Serializable object SearchRoute
@Serializable object InboxRoute
@Serializable object LocationsRoute
@Serializable data class CaptureRoute(val locationId: String? = null)
@Serializable data class LocationRoute(val id: String)
@Serializable data class ItemRoute(val id: String)
@Serializable data class MoveRoute(val kind: String, val id: String)
@Serializable object ScanRoute
@Serializable object SettingsRoute
