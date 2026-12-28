package com.rustube.app.sync

import android.content.Context
import android.content.SharedPreferences
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.rustube.app.data.Repo
import com.rustube.app.graph
import com.rustube.app.play.Waves
import com.rustube.core.CloudDenied
import com.rustube.core.CloudFile
import com.rustube.core.SyncEngine
import com.rustube.core.SyncState
import com.rustube.net.Drive
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import java.io.IOException
import java.util.concurrent.TimeUnit

/** Où en est la synchronisation, pour l'écran. */
data class SyncStatus(
    val running: Boolean = false,
    /** Dernière synchronisation réussie, en millisecondes ; 0 : jamais. */
    val last: Long = 0,
    /** Phrase à montrer quand la dernière tentative a échoué. */
    val error: String = "",
    /** L'accès à Google n'est plus valable : il faut se reconnecter. */
    val denied: Boolean = false,
)

enum class SyncResult { OK, RETRY, DENIED, OFF }

/** Tient le Drive à jour : au lancement, toutes les six heures, et peu après chaque modification. */
class Syncer(
    private val context: Context,
    private val repo: Repo,
    private val auth: Auth,
    private val waves: Waves,
    http: OkHttpClient,
    private val prefs: SharedPreferences,
    private val scope: CoroutineScope,
) {
    private val drive = Drive(http, auth)
    private val lock = Mutex()
    private val state = MutableStateFlow(SyncStatus(last = prefs.getLong("sync.last", 0)))
    val status: StateFlow<SyncStatus> = state

    /** Au lancement de l'appli. */
    fun start() {
        if (!auth.connected.value) return
        schedule()
        scope.launch { run(pull = true) }
    }

    /** Une synchronisation. `pull` faux : envoyer seulement. */
    suspend fun run(pull: Boolean): SyncResult {
        if (!auth.connected.value) return SyncResult.OFF
        repo.ready()
        return lock.withLock {
            state.value = state.value.copy(running = true)
            val result = try {
                val before = SyncState(prefs.getString("sync.file", "") ?: "", prefs.getString("sync.sent", "") ?: "")
                val out = withContext(Dispatchers.IO) { SyncEngine(drive, repo.device).run(repo.known.value, before, pull) }
                repo.absorb(out.news)
                val now = System.currentTimeMillis()
                prefs.edit().putString("sync.file", out.state.fileId).putString("sync.sent", out.state.sent).putLong("sync.last", now).apply()
                state.value = SyncStatus(last = now)
                drawings(out.waves)
                SyncResult.OK
            } catch (e: CloudDenied) {
                state.value = state.value.copy(running = false, denied = true, error = e.message ?: "Connexion à Google nécessaire.")
                SyncResult.DENIED
            } catch (e: IOException) {
                state.value = state.value.copy(running = false, error = e.message?.takeIf { it.length < 160 } ?: "Pas de réseau. La synchronisation reprendra plus tard.")
                SyncResult.RETRY
            } catch (e: Exception) {
                state.value = state.value.copy(running = false, error = "La synchronisation a échoué. Elle reprendra plus tard.")
                SyncResult.RETRY
            }
            result
        }
    }

    /** Les ondes calculées par les PC, seulement si elles ont changé. Un échec ici ne gêne pas le reste. */
    private suspend fun drawings(files: List<CloudFile>) {
        for (f in files) {
            if (f.print.isEmpty() || prefs.getString("ondes.${f.name}", "") == f.print) continue
            try {
                waves.receive(f.name, withContext(Dispatchers.IO) { drive.read(f.id) })
                prefs.edit().putString("ondes.${f.name}", f.print).apply()
            } catch (_: IOException) { } catch (_: CloudDenied) { }
        }
    }

    /** Après une connexion réussie : tout de suite, puis régulièrement. */
    fun connected() {
        state.value = state.value.copy(denied = false, error = "")
        schedule()
        scope.launch { run(pull = true) }
    }

    /** Déconnexion : plus rien ne part ; les données restent sur le téléphone et dans le Drive. */
    fun disconnected() {
        WorkManager.getInstance(context).cancelUniqueWork(PERIODIC)
        WorkManager.getInstance(context).cancelUniqueWork(PUSH)
        state.value = SyncStatus(last = state.value.last)
    }

    private val online = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()

    private fun schedule() {
        val work = PeriodicWorkRequestBuilder<SyncWorker>(6, TimeUnit.HOURS).setConstraints(online).build()
        WorkManager.getInstance(context).enqueueUniquePeriodicWork(PERIODIC, ExistingPeriodicWorkPolicy.KEEP, work)
    }

    /** Une modification vient d'être faite : on l'envoie dans une vingtaine de secondes, le temps d'en grouper plusieurs. */
    fun pushSoon() {
        if (!auth.connected.value) return
        val work = OneTimeWorkRequestBuilder<SyncWorker>()
            .setConstraints(online)
            .setInitialDelay(20, TimeUnit.SECONDS)
            .setInputData(workDataOf(SyncWorker.PULL to false))
            .build()
        WorkManager.getInstance(context).enqueueUniqueWork(PUSH, ExistingWorkPolicy.REPLACE, work)
    }

    companion object {
        const val PERIODIC = "rustube-sync"
        const val PUSH = "rustube-push"
    }
}

/** La synchronisation en tâche de fond : Android la lance quand il y a du réseau, même appli fermée. */
class SyncWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val pull = inputData.getBoolean(PULL, true)
        return when (applicationContext.graph.syncer.run(pull)) {
            SyncResult.RETRY -> if (runAttemptCount < 5) Result.retry() else Result.failure()
            // jamais d'écran depuis une tâche de fond : l'appli demandera de se reconnecter à sa prochaine ouverture
            else -> Result.success()
        }
    }

    companion object {
        const val PULL = "pull"
    }
}
