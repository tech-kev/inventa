package de.techkev.inventa.data.repo

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import javax.inject.Inject
import javax.inject.Singleton

/**
 * "Gegenstände erfassen" / "Jetzt erfassen" from outside the capture tab: the
 * request waits here until the capture screen picks it up (camera, location set).
 */
@Singleton
class CaptureLauncher @Inject constructor() {
    private val _request = MutableStateFlow<String?>(null)
    val request: StateFlow<String?> = _request.asStateFlow()

    fun request(locationId: String) {
        _request.value = locationId
    }

    /** Returns the pending location once. */
    fun consume(): String? {
        val id = _request.value
        _request.value = null
        return id
    }
}
