package com.rustube.app.update

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.IntentCompat
import androidx.core.content.pm.PackageInfoCompat
import com.rustube.app.graph
import com.rustube.net.NewVersion
import com.rustube.net.Updates
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import java.io.File
import java.io.IOException

/** Où en est la mise à jour de l'appli. */
data class UpdateState(val found: NewVersion? = null, val checking: Boolean = false, val busy: Boolean = false, val part: Float = 0f, val note: String = "")

/**
 * Propose la dernière version et l'installe sur un appui. Android vérifie lui-même qu'elle est signée par la même clé,
 * et demande l'accord de l'utilisateur quand il le juge utile.
 */
class Updater(context: Context, http: OkHttpClient, private val scope: CoroutineScope) {
    private val app = context.applicationContext
    private val updates = Updates(http)
    private val info = app.packageManager.getPackageInfo(app.packageName, 0)
    private val here = PackageInfoCompat.getLongVersionCode(info)
    private val file = File(app.cacheDir, "maj.apk")
    private var last = 0L

    val version: String = info.versionName.orEmpty()
    private val now = MutableStateFlow(UpdateState())
    val state: StateFlow<UpdateState> = now

    /** Regarde s'il y a une nouvelle version ; au plus toutes les six heures, sauf si l'utilisateur le demande. */
    fun check(asked: Boolean = false) {
        val s = now.value
        if (s.busy || s.checking || (!asked && last > 0 && System.currentTimeMillis() - last < 6 * 3_600_000L)) return
        now.update { it.copy(checking = true) }
        scope.launch {
            try {
                val found = withContext(Dispatchers.IO) { updates.check(here) }
                last = System.currentTimeMillis()
                now.value = UpdateState(found, note = if (found == null) "À jour." else "")
            } catch (_: Exception) {
                now.update { it.copy(checking = false, note = if (asked) "GitHub ne répond pas. Réessaie plus tard." else it.note) }
            }
        }
    }

    /** Télécharge et installe. La première fois, Android veut que l'on autorise Rustube à installer. */
    fun install() {
        val v = now.value.found ?: return
        if (now.value.busy) return
        if (!app.packageManager.canRequestPackageInstalls()) {
            now.update { it.copy(note = "Autorise Rustube à installer ses mises à jour, reviens ici, puis appuie de nouveau.") }
            try {
                app.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${app.packageName}")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            } catch (_: Exception) {
                failed("Autorise Rustube à installer des applis dans les réglages d'Android.")
            }
            return
        }
        now.update { it.copy(busy = true, part = 0f, note = "") }
        scope.launch {
            try {
                withContext(Dispatchers.IO) {
                    updates.download(v, file) { p -> now.update { it.copy(part = p) } }
                    commit()
                }
            } catch (e: IOException) {
                failed(e.message?.takeIf { it.endsWith(".") } ?: "Le téléchargement s'est interrompu. Réessaie.")
            } catch (_: Exception) {
                failed("La mise à jour n'a pas marché. Réessaie.")
            }
        }
    }

    private fun commit() {
        val installer = app.packageManager.packageInstaller
        // une tentative abandonnée garde sa copie : on fait place nette
        installer.mySessions.forEach { try { installer.abandonSession(it.sessionId) } catch (_: Exception) { } }
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL)
        params.setAppPackageName(app.packageName)
        // Android 12 et plus : l'appli peut se mettre à jour sans redemander, si Android le veut bien
        if (Build.VERSION.SDK_INT >= 31) params.setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
        val id = installer.createSession(params)
        try {
            installer.openSession(id).use { s ->
                s.openWrite("rustube", 0, file.length()).use { out ->
                    file.inputStream().use { it.copyTo(out) }
                    s.fsync(out)
                }
                // Android complète cette intention avec sa réponse : elle doit rester modifiable
                val flags = PendingIntent.FLAG_UPDATE_CURRENT or (if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0)
                s.commit(PendingIntent.getBroadcast(app, id, Intent(app, InstallReceiver::class.java), flags).intentSender)
            }
        } catch (e: Exception) {
            installer.abandonSession(id)
            throw e
        } finally {
            file.delete()
        }
    }

    internal fun failed(note: String) = now.update { it.copy(busy = false, note = note) }
}

/** La réponse d'Android à une demande d'installation. */
class InstallReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val updater = context.graph.updater
        when (val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                val ask = IntentCompat.getParcelableExtra(intent, Intent.EXTRA_INTENT, Intent::class.java)
                try {
                    context.startActivity(ask!!.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                    // l'écran d'Android prend le relais ; s'il est fermé sans réponse, le bouton est de nouveau là
                    updater.failed("")
                } catch (_: Exception) {
                    updater.failed("Android n'a pas pu afficher sa demande. Réessaie.")
                }
            }
            // l'appli est remplacée, donc arrêtée : rien à dire
            PackageInstaller.STATUS_SUCCESS -> Unit
            PackageInstaller.STATUS_FAILURE_ABORTED -> updater.failed("Mise à jour annulée.")
            PackageInstaller.STATUS_FAILURE_STORAGE -> updater.failed("Il n'y a plus assez de place sur le téléphone.")
            else -> updater.failed("Android a refusé la mise à jour (code $status).")
        }
    }
}
