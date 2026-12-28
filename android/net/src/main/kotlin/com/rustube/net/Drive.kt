package com.rustube.net

import com.rustube.core.CloudDenied
import com.rustube.core.CloudFile
import com.rustube.core.CloudFiles
import com.rustube.core.CloudMissing
import java.io.IOException
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import okhttp3.OkHttpClient
import okhttp3.Request

/** L'accès à Google. */
interface TokenSource {
    /** Un jeton valable. Lève [CloudDenied] s'il faut se reconnecter, [IOException] sans réseau. */
    fun token(): String

    /** Google a refusé ce jeton : ne plus le donner. */
    fun invalidate(token: String)
}

/** Le dossier caché de l'appli dans Google Drive (API v3). N'efface jamais rien. */
class Drive(
    private val client: OkHttpClient,
    private val tokens: TokenSource,
    private val base: String = "https://www.googleapis.com",
) : CloudFiles {
    override fun list(): List<CloudFile> {
        val out = ArrayList<CloudFile>()
        var page: String? = null
        do {
            val query = mutableMapOf("spaces" to "appDataFolder", "pageSize" to "1000", "fields" to "nextPageToken,files(id,name,md5Checksum)")
            page?.let { query["pageToken"] = it }
            val reply = jsonObject(call(Request.Builder().url(address(base, *FILES, query = query))), "Google Drive")
            // sans `files`, on croirait le dossier vide
            val files = reply["files"] as? JsonArray ?: throw IOException("Réponse illisible de Google Drive.")
            files.mapNotNullTo(out) { f -> CloudFile(f["id"].str() ?: return@mapNotNullTo null, f["name"].str() ?: return@mapNotNullTo null, f["md5Checksum"].str().orEmpty()) }
            page = reply["nextPageToken"].str()?.ifEmpty { null }
        } while (page != null)
        return out
    }

    override fun read(id: String): String =
        call(Request.Builder().url(address(base, *FILES, id, query = mapOf("alt" to "media"))), onFile = true)

    /** En deux temps : si le second échoue, un fichier vide reste dans le Drive. */
    override fun create(name: String, body: String): String {
        val meta = buildJsonObject {
            put("name", name)
            putJsonArray("parents") { add("appDataFolder") }
        }
        val reply = call(Request.Builder().url(address(base, *FILES, query = mapOf("fields" to "id"))).post(jsonBody(meta.toString())))
        val id = jsonObject(reply, "Google Drive")["id"].str() ?: throw IOException("Réponse illisible de Google Drive.")
        update(id, body)
        return id
    }

    override fun update(id: String, body: String) {
        call(Request.Builder().url(address(base, "upload", *FILES, id, query = mapOf("uploadType" to "media"))).patch(jsonBody(body)), onFile = true)
    }

    /** `onFile` : la demande vise un fichier précis, qui peut avoir disparu. */
    private fun call(request: Request.Builder, onFile: Boolean = false): String {
        repeat(2) {
            val token = tokens.token()
            val reply = client.ask(request.header("Authorization", "Bearer $token").header("User-Agent", AGENT).build())
            when {
                reply.ok -> return reply.body
                reply.code == 401 -> tokens.invalidate(token)
                reply.code == 403 && denied(reply.body) -> throw CloudDenied()
                reply.code == 404 && onFile -> throw CloudMissing()
                else -> throw IOException("Google Drive ne répond pas (${reply.code}).")
            }
        }
        throw CloudDenied()
    }

    /** Un 403 veut aussi dire « trop de demandes » ou « Drive plein » : là, se reconnecter ne servirait à rien. */
    private fun denied(body: String): Boolean {
        val error = jsonObjectOrNull(body)["error"]
        return (error["errors"].items() + error["details"].items()).any { it["reason"].str() in DENIED }
    }

    private companion object {
        val FILES = arrayOf("drive", "v3", "files")
        val DENIED = setOf("authError", "insufficientPermissions", "ACCESS_TOKEN_SCOPE_INSUFFICIENT")
    }
}
