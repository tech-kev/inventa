package de.techkev.inventa.data.repo

/** Something changed locally; schedule a sync soon. */
fun interface SyncTrigger {
    fun changed()
}
