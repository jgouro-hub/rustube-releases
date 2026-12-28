package com.rustube.app.play

import android.net.Uri
import com.rustube.app.data.Repo
import com.rustube.core.AudioStream
import com.rustube.core.Item
import com.rustube.core.Match
import com.rustube.core.StreamFail
import com.rustube.core.StreamResolver
import com.rustube.core.StreamUnavailable
import com.rustube.net.YtMusic
import kotlinx.coroutines.runBlocking
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap

/** Un morceau qui ne peut pas être lu, avec la phrase à montrer. */
class PlayFailed(val why: StreamFail, message: String) : IOException(message)

/**
 * Trouve le son d'un morceau au moment de l'écouter : sa vidéo YouTube s'il ne la connaît pas, puis l'adresse du son.
 * Rien n'est enregistré sur le téléphone : l'adresse ne sert que le temps de l'écoute.
 */
class Locator(private val repo: Repo, private val music: YtMusic, private val resolver: StreamResolver) {
    private class Found(val stream: AudioStream?, val fail: PlayFailed?, val at: Long)

    private val streams = ConcurrentHashMap<String, Found>()

    /** L'adresse interne d'un morceau, que le lecteur traduit au dernier moment. */
    fun uri(item: Item): Uri = Uri.Builder().scheme(SCHEME).authority("play")
        .appendQueryParameter("v", item.video).appendQueryParameter("a", item.artist).appendQueryParameter("t", item.title).build()

    fun item(uri: Uri): Item = Item(uri.getQueryParameter("a") ?: "", uri.getQueryParameter("t") ?: "", uri.getQueryParameter("v") ?: "")

    /** L'identifiant YouTube d'un morceau : connu, déjà trouvé, ou cherché sur YouTube Music. Bloquant. */
    fun video(item: Item): String {
        if (item.video.isNotEmpty()) return item.video
        val known = repo.videoOf(item.key)
        if (known.isNotEmpty()) return known
        val hits = try {
            music.search(Match.query(item.artist, item.title))
        } catch (e: IOException) {
            throw PlayFailed(StreamFail.OFFLINE, "Pas de réseau : impossible de trouver ce morceau.")
        }
        val hit = Match.best(item.artist, item.title, hits) ?: throw PlayFailed(StreamFail.GONE, "Ce morceau est introuvable sur YouTube Music.")
        runBlocking { repo.remember(item.key, hit.id) }
        return hit.id
    }

    /** L'adresse du son. Bloquant. Lève [PlayFailed]. */
    fun stream(item: Item): Uri = Uri.parse(found(item).url)

    /** La version la plus légère du même son. Bloquant. Lève [PlayFailed]. */
    fun light(item: Item): String = found(item).light

    /** L'identifiant YouTube déjà connu, sans rien chercher. */
    fun known(item: Item): String = item.video.ifEmpty { repo.videoOf(item.key) }

    private fun found(item: Item): AudioStream {
        val video = video(item)
        val now = System.currentTimeMillis()
        streams[video]?.let { f ->
            // une adresse sert quelques heures ; un refus n'est pas redemandé dans la minute
            if (f.stream != null && now - f.at < 2 * 3_600_000) return f.stream
            if (f.fail != null && now - f.at < 60_000) throw f.fail
        }
        try {
            val s = resolver.resolve(video)
            streams[video] = Found(s, null, now)
            return s
        } catch (e: StreamUnavailable) {
            val fail = PlayFailed(e.why, e.message ?: "Ce morceau ne peut pas être lu.")
            if (e.why != StreamFail.OFFLINE) streams[video] = Found(null, fail, now)
            throw fail
        } catch (e: IOException) {
            throw PlayFailed(StreamFail.OFFLINE, "Pas de réseau.")
        } catch (e: Exception) {
            val fail = PlayFailed(StreamFail.GONE, "Ce morceau ne peut pas être lu.")
            streams[video] = Found(null, fail, now)
            throw fail
        }
    }

    /** L'adresse ne marche plus (elle a expiré) : on la redemandera. */
    fun forget(video: String) {
        streams.remove(video)
    }

    companion object {
        const val SCHEME = "rustube"
    }
}
