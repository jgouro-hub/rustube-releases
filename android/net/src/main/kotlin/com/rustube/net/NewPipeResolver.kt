package com.rustube.net

import com.rustube.core.AudioStream
import com.rustube.core.StreamFail
import com.rustube.core.StreamResolver
import com.rustube.core.StreamUnavailable
import com.rustube.core.ytm.Ytm
import java.io.IOException
import java.net.MalformedURLException
import okhttp3.OkHttpClient
import okhttp3.RequestBody.Companion.toRequestBody
import org.schabi.newpipe.extractor.NewPipe
import org.schabi.newpipe.extractor.ServiceList
import org.schabi.newpipe.extractor.downloader.Downloader
import org.schabi.newpipe.extractor.downloader.Request
import org.schabi.newpipe.extractor.downloader.Response
import org.schabi.newpipe.extractor.exceptions.AccountTerminatedException
import org.schabi.newpipe.extractor.exceptions.AgeRestrictedContentException
import org.schabi.newpipe.extractor.exceptions.ContentNotAvailableException
import org.schabi.newpipe.extractor.exceptions.ContentNotSupportedException
import org.schabi.newpipe.extractor.exceptions.GeographicRestrictionException
import org.schabi.newpipe.extractor.exceptions.PaidContentException
import org.schabi.newpipe.extractor.exceptions.PrivateContentException
import org.schabi.newpipe.extractor.exceptions.ReCaptchaException
import org.schabi.newpipe.extractor.exceptions.SignInConfirmNotBotException
import org.schabi.newpipe.extractor.exceptions.UnsupportedContentInCountryException
import org.schabi.newpipe.extractor.exceptions.YoutubeMusicPremiumContentException
import org.schabi.newpipe.extractor.stream.AudioTrackType
import org.schabi.newpipe.extractor.stream.DeliveryMethod
import org.schabi.newpipe.extractor.stream.StreamInfo
import org.schabi.newpipe.extractor.stream.AudioStream as PipeStream

/**
 * Trouve le son d'une vidéo avec NewPipeExtractor, réglages d'origine. Si YouTube refuse, on le dit, on ne contourne pas.
 * La bibliothèque est globale : le `client` du premier [NewPipeResolver] utilisé sert à tous les suivants.
 */
class NewPipeResolver(private val client: OkHttpClient) : StreamResolver {
    override fun resolve(videoId: String): AudioStream {
        if (!Ytm.validVideoId(videoId)) throw StreamUnavailable(StreamFail.GONE, "Ce titre n'existe pas sur YouTube.")
        val info = try {
            start(client)
            StreamInfo.getInfo(ServiceList.YouTube, "https://www.youtube.com/watch?v=$videoId")
        } catch (e: Exception) {
            throw explain(e)
        }
        return best(info.audioStreams.map(::candidate)) ?: throw noSound(info.errors)
    }

    private companion object {
        private var started = false

        /** Sans langue choisie : la bibliothèque reconnaît les refus de YouTube à leur texte anglais. */
        @Synchronized
        fun start(client: OkHttpClient) {
            if (started) return
            NewPipe.init(PipeDownloader(client))
            started = true
        }
    }
}

/** Ce qu'il faut savoir d'un son proposé pour choisir. `bitrate` en bits par seconde. */
internal data class Candidate(
    val url: String?,
    val mime: String?,
    val ext: String,
    val bitrate: Int,
    val progressive: Boolean = true,
    val track: AudioTrackType? = null,
)

internal fun candidate(s: PipeStream) = Candidate(
    url = s.content.takeIf { s.isUrl },
    mime = s.format?.mimeType,
    ext = s.format?.suffix.orEmpty(),
    // le débit moyen de la bibliothèque est en kbit/s, l'autre en bit/s
    bitrate = if (s.bitrate > 0) s.bitrate else s.averageBitrate.coerceAtLeast(0) * 1000,
    progressive = s.deliveryMethod == DeliveryMethod.PROGRESSIVE_HTTP,
    track = s.audioTrackType,
)

private val PLAYABLE = setOf("audio/mp4", "audio/webm", "audio/mpeg", "audio/ogg")

/** Le meilleur son qu'ExoPlayer lit d'une simple adresse : la voix d'origine d'abord, puis le plus haut débit. */
internal fun best(l: List<Candidate>): AudioStream? {
    val ok = l.filter { it.progressive && !it.url.isNullOrEmpty() && it.mime in PLAYABLE }
    val top = ok.maxWithOrNull(compareBy({ -rank(it.track) }, { it.bitrate })) ?: return null
    val light = ok.filter { rank(it.track) == rank(top.track) && it.bitrate > 0 }.minByOrNull { it.bitrate } ?: top
    return AudioStream(top.url!!, top.mime!!, top.bitrate, top.ext, light.url!!)
}

private fun rank(t: AudioTrackType?): Int = when (t) {
    null, AudioTrackType.ORIGINAL -> 0
    AudioTrackType.SECONDARY -> 1
    AudioTrackType.DUBBED -> 2
    AudioTrackType.DESCRIPTIVE -> 3
}

/** Aucun son utilisable : la bibliothèque range la vraie cause (une coupure par exemple) dans ses erreurs. */
internal fun noSound(errors: List<Throwable>): StreamUnavailable =
    errors.map(::explain).firstOrNull { it.why != StreamFail.FLAKY }
        ?: StreamUnavailable(StreamFail.FLAKY, "Aucun son lisible pour ce titre.")

/** Une erreur de la bibliothèque, en clair. */
internal fun explain(e: Throwable): StreamUnavailable {
    val chain = generateSequence(e) { it.cause }.take(10).toList()
    fun says(vararg words: String) = chain.any { c -> words.any { c.message.orEmpty().contains(it, ignoreCase = true) } }
    fun gone(why: String) = StreamUnavailable(StreamFail.GONE, why)
    for (c in chain) when (c) {
        is SignInConfirmNotBotException, is ReCaptchaException -> return blocked()
        is AgeRestrictedContentException -> return gone(ADULTS)
        is PrivateContentException -> return gone(PRIVATE)
        is YoutubeMusicPremiumContentException -> return gone("Ce titre est réservé aux abonnés YouTube Music Premium.")
        is PaidContentException -> return gone("Ce titre est payant.")
        is GeographicRestrictionException, is UnsupportedContentInCountryException -> return gone("Ce titre n'est pas disponible dans ton pays.")
        is AccountTerminatedException -> return gone("La chaîne de ce titre a été fermée.")
        is ContentNotSupportedException -> return gone("Ce titre n'est pas dans un format lisible.")
    }
    return when {
        chain.any { it is IOException && it !is MalformedURLException } -> StreamUnavailable(StreamFail.OFFLINE, "YouTube ne répond pas. Vérifie la connexion.")
        says("your age", "age-restricted", "inappropriate") -> gone(ADULTS)
        says("is private", "private video") -> gone(PRIVATE)
        says("not a bot", "LOGIN_REQUIRED", "captcha") -> blocked()
        // « The page needs to be reloaded » : le même essai passe souvent
        chain.any { it is ContentNotAvailableException } && !says("reloaded", "try again") -> gone("Ce titre n'est plus disponible sur YouTube.")
        else -> StreamUnavailable(StreamFail.FLAKY, "YouTube n'a pas envoyé ce titre.")
    }
}

private const val PRIVATE = "Ce titre est privé."
private const val ADULTS = "Ce titre est réservé aux adultes connectés."

private fun blocked() = StreamUnavailable(StreamFail.BLOCKED, "YouTube refuse cet appareil pour l'instant. Réessaie plus tard.")

/** Les demandes de la bibliothèque, faites par OkHttp avec les en-têtes qu'elle choisit. */
internal class PipeDownloader(private val client: OkHttpClient) : Downloader() {
    override fun execute(request: Request): Response {
        val data = request.dataToSend()
        val body = data?.toRequestBody() ?: ByteArray(0).toRequestBody().takeIf { request.httpMethod() == "POST" }
        val http = okhttp3.Request.Builder().url(request.url()).method(request.httpMethod(), body).header("User-Agent", AGENT)
        for ((name, values) in request.headers()) {
            http.removeHeader(name)
            values.forEach { http.addHeader(name, it) }
        }
        return client.newCall(http.build()).execute().use { r ->
            if (r.code == 429) throw ReCaptchaException("Trop de demandes", request.url())
            if (r.code >= 500) throw IOException("YouTube ne répond pas (${r.code}).")
            Response(r.code, r.message, r.headers.toMultimap(), r.body.string(), r.request.url.toString())
        }
    }
}
