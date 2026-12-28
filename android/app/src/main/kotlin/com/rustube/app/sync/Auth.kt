package com.rustube.app.sync

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import com.google.android.gms.auth.api.identity.AuthorizationRequest
import com.google.android.gms.auth.api.identity.AuthorizationResult
import com.google.android.gms.auth.api.identity.ClearTokenRequest
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.common.api.ApiException
import com.google.android.gms.common.api.CommonStatusCodes
import com.google.android.gms.common.api.Scope
import com.google.android.gms.tasks.Tasks
import com.rustube.core.CloudDenied
import com.rustube.net.TokenSource
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.io.IOException
import java.util.concurrent.ExecutionException
import java.util.concurrent.TimeUnit

/**
 * L'accord de l'utilisateur pour que l'appli range ses données dans SON Google Drive, dans le dossier caché de l'appli.
 * Seul accès demandé : `drive.appdata`. Aucun mot de passe ni jeton durable n'est gardé ici : Android s'en charge.
 */
class Auth(context: Context, private val prefs: SharedPreferences) : TokenSource {
    private val app = context.applicationContext
    private val client get() = Identity.getAuthorizationClient(app)
    private val request get() = AuthorizationRequest.builder().setRequestedScopes(listOf(Scope(SCOPE))).build()

    private val linked = MutableStateFlow(prefs.getBoolean("google", false))

    /** L'utilisateur a-t-il connecté son Google Drive ? */
    val connected: StateFlow<Boolean> = linked

    @Volatile private var cached: Pair<String, Long>? = null

    /** Ce que donne une demande d'accord. */
    sealed interface Step {
        /** C'est fait. */
        data object Done : Step
        /** Il faut montrer l'écran de Google. */
        class Ask(val intent: PendingIntent) : Step
        class Failed(val message: String) : Step
    }

    /** Demande l'accord. Bloquant : à appeler hors du fil de l'écran. */
    fun begin(): Step = try {
        val r = Tasks.await(client.authorize(request), 30, TimeUnit.SECONDS)
        val ask = r.pendingIntent
        if (r.hasResolution() && ask != null) Step.Ask(ask) else accept(r)
    } catch (e: Exception) {
        Step.Failed(explain(e))
    }

    /** La réponse de l'écran de Google. */
    fun finish(data: Intent?): Step = try {
        accept(client.getAuthorizationResultFromIntent(data))
    } catch (e: Exception) {
        Step.Failed(explain(e))
    }

    private fun accept(r: AuthorizationResult): Step {
        val token = r.accessToken
        if (token.isNullOrEmpty() || !r.grantedScopes.contains(SCOPE)) {
            return Step.Failed("Rustube a besoin de son dossier dans ton Drive : accepte l'accès à la prochaine connexion.")
        }
        cached = token to System.currentTimeMillis()
        set(true)
        return Step.Done
    }

    /** Oublie la connexion sur ce téléphone. L'accord n'est pas retiré chez Google : cela pourrait effacer le dossier de l'appli. */
    fun forget() {
        cached?.let { invalidate(it.first) }
        set(false)
    }

    private fun set(on: Boolean) {
        prefs.edit().putBoolean("google", on).apply()
        linked.value = on
    }

    /** Un jeton d'accès valable, sans rien montrer. Lève [CloudDenied] s'il faut repasser par l'écran de Google. */
    override fun token(): String {
        if (!linked.value) throw CloudDenied()
        cached?.let { (t, at) -> if (System.currentTimeMillis() - at < 5 * 60_000) return t }
        val r = try {
            Tasks.await(client.authorize(request), 30, TimeUnit.SECONDS)
        } catch (e: Exception) {
            val api = (e as? ExecutionException)?.cause as? ApiException
            if (api != null && api.statusCode in listOf(CommonStatusCodes.SIGN_IN_REQUIRED, CommonStatusCodes.INVALID_ACCOUNT, CommonStatusCodes.DEVELOPER_ERROR)) throw CloudDenied(explain(e))
            throw IOException(explain(e), e)
        }
        val token = r.accessToken
        if (r.hasResolution() || token.isNullOrEmpty()) throw CloudDenied()
        cached = token to System.currentTimeMillis()
        return token
    }

    override fun invalidate(token: String) {
        if (cached?.first == token) cached = null
        try {
            Tasks.await(client.clearToken(ClearTokenRequest.builder().setToken(token).build()), 10, TimeUnit.SECONDS)
        } catch (_: Exception) {
        }
    }

    private fun explain(e: Exception): String {
        val api = (e as? ApiException) ?: (e.cause as? ApiException)
        return when (api?.statusCode) {
            CommonStatusCodes.DEVELOPER_ERROR ->
                "Google ne reconnaît pas cette appli. Il manque le client OAuth « Android » (paquet com.rustube.app et empreinte SHA-1 de la clé) dans le projet Google Cloud."
            CommonStatusCodes.NETWORK_ERROR, CommonStatusCodes.TIMEOUT -> "Pas de réseau. Réessaie plus tard."
            CommonStatusCodes.CANCELED -> "Connexion annulée."
            CommonStatusCodes.SIGN_IN_REQUIRED, CommonStatusCodes.INVALID_ACCOUNT -> "Connexion à Google nécessaire."
            null -> "La connexion à Google a échoué. Réessaie."
            else -> "La connexion à Google a échoué (code ${api.statusCode})."
        }
    }

    companion object {
        const val SCOPE = "https://www.googleapis.com/auth/drive.appdata"
    }
}
