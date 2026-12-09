package de.techkev.inventa.data.sync

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import javax.inject.Inject
import javax.inject.Singleton

enum class SyncPhase { Idle, Running, Error }

data class SyncState(
    val phase: SyncPhase = SyncPhase.Idle,
    val online: Boolean = true,
    val lastError: String? = null,
    val lastSyncAt: Long? = null,
    /** Messages about rejected changes or lost conflicts from the last run. */
    val notices: List<String> = emptyList(),
)

@Singleton
class SyncStatus @Inject constructor() {
    private val _state = MutableStateFlow(SyncState())
    val state: StateFlow<SyncState> = _state.asStateFlow()

    fun update(block: (SyncState) -> SyncState) = _state.update(block)
}
