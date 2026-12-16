package de.techkev.inventa.data.sync

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import androidx.hilt.work.HiltWorker
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import dagger.Binds
import dagger.Module
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import de.techkev.inventa.data.api.UnauthorizedException
import de.techkev.inventa.data.prefs.AppPrefs
import de.techkev.inventa.data.repo.SyncTrigger
import kotlinx.coroutines.CancellationException
import java.io.IOException
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

@HiltWorker
class SyncWorker @AssistedInject constructor(
    @Assisted context: Context,
    @Assisted params: WorkerParameters,
    private val engine: SyncEngine,
    private val status: SyncStatus,
    private val prefs: AppPrefs,
    private val scheduler: SyncScheduler,
) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        if (!prefs.session.value.loggedIn) return Result.success()
        status.update { it.copy(phase = SyncPhase.Running) }
        return try {
            // Changes made while this round runs are not lost: the scheduler keeps the running
            // work instead of replacing it, so another round picks them up here.
            val notices = ArrayList<String>()
            var rounds = 0
            do {
                notices += engine.sync().notices
                rounds++
            } while (rounds < 5 && engine.hasPendingWork())
            status.update {
                it.copy(phase = SyncPhase.Idle, lastError = null, lastSyncAt = System.currentTimeMillis(),
                    notices = notices.distinct())
            }
            scheduler.downloadOriginals()
            Result.success()
        } catch (e: CancellationException) {
            // Replaced by "Jetzt synchronisieren" or stopped at logout: not an error.
            status.update { it.copy(phase = SyncPhase.Idle) }
            throw e
        } catch (e: UnauthorizedException) {
            status.update { it.copy(phase = SyncPhase.Error, lastError = "Das Gerät wurde abgemeldet. Bitte neu anmelden.") }
            prefs.clearLogin()
            Result.failure()
        } catch (e: IOException) {
            status.update { it.copy(phase = SyncPhase.Error, lastError = "Server nicht erreichbar.") }
            Result.retry()
        } catch (e: Exception) {
            status.update { it.copy(phase = SyncPhase.Error, lastError = e.message ?: e.javaClass.simpleName) }
            if (runAttemptCount < 8) Result.retry() else Result.failure()
        }
    }
}

@HiltWorker
class PhotoDownloadWorker @AssistedInject constructor(
    @Assisted context: Context,
    @Assisted params: WorkerParameters,
    private val engine: SyncEngine,
) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result = try {
        engine.downloadOriginals()
        Result.success()
    } catch (e: CancellationException) {
        throw e
    } catch (e: UnauthorizedException) {
        Result.failure()
    } catch (e: Exception) {
        Result.retry()
    }
}

@Singleton
class SyncScheduler @Inject constructor(
    @ApplicationContext private val context: Context,
    private val prefs: AppPrefs,
    private val status: SyncStatus,
) : SyncTrigger {
    private val wm get() = WorkManager.getInstance(context)
    private val online = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()

    /**
     * Local change: sync a few seconds later, so a capture burst becomes one round.
     * A sync that is already waiting or running is kept (a running one would otherwise be
     * cancelled mid-upload on every new photo); the worker repeats while work is pending.
     */
    override fun changed() = enqueue(delaySeconds = 3, ExistingWorkPolicy.KEEP)

    /** Explicit request (button, network back): replaces a waiting retry with its long backoff. */
    fun syncNow() = enqueue(delaySeconds = 0, ExistingWorkPolicy.REPLACE)

    private fun enqueue(delaySeconds: Long, policy: ExistingWorkPolicy) {
        val req = OneTimeWorkRequestBuilder<SyncWorker>()
            .setConstraints(online)
            .setInitialDelay(delaySeconds, TimeUnit.SECONDS)
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 15, TimeUnit.SECONDS)
            .build()
        wm.enqueueUniqueWork("sync", policy, req)
    }

    fun schedulePeriodic() {
        val req = PeriodicWorkRequestBuilder<SyncWorker>(30, TimeUnit.MINUTES)
            .setConstraints(online)
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 1, TimeUnit.MINUTES)
            .build()
        wm.enqueueUniquePeriodicWork("sync-periodic", ExistingPeriodicWorkPolicy.KEEP, req)
    }

    fun downloadOriginals() {
        val network = if (prefs.settings.value.photosWifiOnly) NetworkType.UNMETERED else NetworkType.CONNECTED
        val req = OneTimeWorkRequestBuilder<PhotoDownloadWorker>()
            .setConstraints(Constraints.Builder().setRequiredNetworkType(network).build())
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 1, TimeUnit.MINUTES)
            .build()
        wm.enqueueUniqueWork("photos", ExistingWorkPolicy.REPLACE, req)
    }

    fun cancelAll() = wm.cancelAllWork()

    /** Online/offline for the indicator; a returning network triggers a sync. */
    fun watchConnectivity() {
        val cm = context.getSystemService(ConnectivityManager::class.java)
        val update = { status.update { s -> s.copy(online = isOnline(cm)) } }
        update()
        cm.registerDefaultNetworkCallback(object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                update()
                if (prefs.session.value.loggedIn) syncNow()
            }

            override fun onLost(network: Network) {
                status.update { it.copy(online = false) }
            }

            override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) {
                update()
            }
        })
    }

    private fun isOnline(cm: ConnectivityManager): Boolean {
        val caps = cm.getNetworkCapabilities(cm.activeNetwork) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }
}

@Module
@InstallIn(SingletonComponent::class)
abstract class SyncModule {
    @Binds
    abstract fun trigger(impl: SyncScheduler): SyncTrigger
}
