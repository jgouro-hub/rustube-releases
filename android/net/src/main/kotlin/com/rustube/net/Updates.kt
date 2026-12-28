package com.rustube.net

import java.io.File
import java.io.IOException
import java.security.MessageDigest
import kotlinx.serialization.json.JsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.Request

/** Une version de l'appli plus récente que celle qui tourne. */
data class NewVersion(val code: Long, val name: String, val url: String, val size: Long, val sha: String)

/** Les versions de l'appli, sur la branche « apk » du dépôt public. */
class Updates(private val http: OkHttpClient, private val base: String = "https://raw.githubusercontent.com/jgouro-hub/rustube-releases/") {

    /** La version publiée si elle dépasse `here`, sinon `null`. Lève [IOException] sans réponse valable. */
    fun check(here: Long): NewVersion? {
        val r = http.ask(Request.Builder().url(base + "apk/android.json").header("User-Agent", AGENT).build())
        if (!r.ok) throw IOException("GitHub ne répond pas.")
        val v = jsonObject(r.body, "GitHub")
        fun num(key: String) = (v[key] as? JsonPrimitive)?.content?.toLongOrNull()
        val code = num("code")
        val size = num("size")
        val name = v["name"].str()
        val url = v["url"].str()
        val sha = v["sha256"].str()?.lowercase()
        if (code == null || size == null || size !in 1..MAX || name == null || url?.startsWith(base) != true || sha?.length != 64) throw IOException("Réponse illisible de GitHub.")
        return if (code > here) NewVersion(code, name, url, size, sha) else null
    }

    /** Télécharge `v` dans `to` et vérifie son empreinte. `progress` reçoit une part de 0 à 1. */
    fun download(v: NewVersion, to: File, progress: (Float) -> Unit) {
        try {
            val sum = MessageDigest.getInstance("SHA-256")
            var got = 0L
            http.newCall(Request.Builder().url(v.url).header("User-Agent", AGENT).build()).execute().use { r ->
                if (!r.isSuccessful) throw IOException("GitHub ne répond pas.")
                to.outputStream().use { out ->
                    val input = r.body.byteStream()
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        val n = input.read(buffer)
                        if (n < 0) break
                        got += n
                        if (got > v.size) break
                        sum.update(buffer, 0, n)
                        out.write(buffer, 0, n)
                        progress(got.toFloat() / v.size)
                    }
                }
            }
            val sha = sum.digest().joinToString("") { "%02x".format(it.toInt() and 0xff) }
            if (got != v.size || sha != v.sha) throw IOException("Le fichier reçu est abîmé, rien n'a été changé.")
        } catch (e: Exception) {
            to.delete()
            throw e
        }
    }

    private companion object {
        const val MAX = 200L * 1024 * 1024
    }
}
