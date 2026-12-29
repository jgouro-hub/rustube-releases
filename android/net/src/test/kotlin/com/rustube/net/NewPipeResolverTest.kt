package com.rustube.net

import com.rustube.core.AudioStream
import com.rustube.core.StreamFail
import com.rustube.core.StreamUnavailable
import java.io.IOException
import java.net.UnknownHostException
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Test
import org.schabi.newpipe.extractor.MediaFormat
import org.schabi.newpipe.extractor.downloader.Request
import org.schabi.newpipe.extractor.exceptions.AccountTerminatedException
import org.schabi.newpipe.extractor.exceptions.AgeRestrictedContentException
import org.schabi.newpipe.extractor.exceptions.ContentNotAvailableException
import org.schabi.newpipe.extractor.exceptions.ContentNotSupportedException
import org.schabi.newpipe.extractor.exceptions.ExtractionException
import org.schabi.newpipe.extractor.exceptions.GeographicRestrictionException
import org.schabi.newpipe.extractor.exceptions.PaidContentException
import org.schabi.newpipe.extractor.exceptions.ParsingException
import org.schabi.newpipe.extractor.exceptions.PrivateContentException
import org.schabi.newpipe.extractor.exceptions.ReCaptchaException
import org.schabi.newpipe.extractor.exceptions.SignInConfirmNotBotException
import org.schabi.newpipe.extractor.exceptions.YoutubeMusicPremiumContentException
import org.schabi.newpipe.extractor.stream.AudioTrackType
import org.schabi.newpipe.extractor.stream.DeliveryMethod
import org.schabi.newpipe.extractor.stream.AudioStream as PipeStream

/** Tout sauf YouTube lui-même : aucun essai ne sort de la machine. */
class NewPipeResolverTest : WebTest() {
    private val m4a = Candidate("https://x/140", "audio/mp4", "m4a", 130_000)
    private val opus = Candidate("https://x/251", "audio/webm", "webm", 150_000)

    @Test
    fun `prend le plus haut débit`() {
        assertEquals(AudioStream("https://x/251", "audio/webm", 150_000, "webm", "https://x/249"), best(listOf(m4a, opus, opus.copy(url = "https://x/249", bitrate = 50_000))))
    }

    @Test
    fun `écarte ce qu'ExoPlayer ne lit pas d'une adresse`() {
        val bad = listOf(opus.copy(progressive = false), opus.copy(url = null), opus.copy(url = ""), opus.copy(mime = null), opus.copy(mime = "audio/aiff"))
        assertEquals("https://x/140", best(bad + m4a)!!.url)
        assertNull(best(bad))
        assertNull(best(emptyList()))
    }

    @Test
    fun `préfère la voix d'origine à un doublage`() {
        val dub = opus.copy(track = AudioTrackType.DUBBED)
        assertEquals("https://x/140", best(listOf(dub, m4a.copy(track = AudioTrackType.ORIGINAL)))!!.url)
        assertEquals("https://x/251", best(listOf(dub, m4a.copy(track = AudioTrackType.DESCRIPTIVE)))!!.url)
    }

    @Test
    fun `lit les sons de la bibliothèque`() {
        fun son() = PipeStream.Builder().setId("251").setContent("https://x/251", true).setMediaFormat(MediaFormat.WEBMA_OPUS).setAverageBitrate(160)
        assertEquals(Candidate("https://x/251", "audio/webm", "webm", 160_000), candidate(son().build()))
        assertNull(best(listOf(candidate(son().setDeliveryMethod(DeliveryMethod.DASH).build()))))
        assertNull(best(listOf(candidate(son().setContent("<MPD/>", false).build()))))
    }

    private fun why(e: Throwable) = explain(e).why

    @Test
    fun `YouTube refuse cet appareil`() {
        val l = listOf(
            SignInConfirmNotBotException("x"),
            ReCaptchaException("x", "https://x"),
            ExtractionException("x", SignInConfirmNotBotException("x")),
            ContentNotAvailableException("Got error LOGIN_REQUIRED: \"Please sign in\""),
            ParsingException("Sign in to confirm you’re not a bot"),
        )
        for (e in l) {
            assertEquals(StreamFail.BLOCKED, why(e), e.toString())
            assertEquals("YouTube refuse cet appareil pour l'instant. Réessaie plus tard.", explain(e).message)
        }
    }

    @Test
    fun `ce titre n'est pas lisible`() {
        val l = mapOf(
            AgeRestrictedContentException("x") to "Ce titre est réservé aux adultes connectés.",
            ContentNotAvailableException("Got error LOGIN_REQUIRED: \"Sign in to confirm your age\"") to "Ce titre est réservé aux adultes connectés.",
            PrivateContentException("x") to "Ce titre est privé.",
            ContentNotAvailableException("Got error LOGIN_REQUIRED: \"This video is private\"") to "Ce titre est privé.",
            YoutubeMusicPremiumContentException() to "Ce titre est réservé aux abonnés YouTube Music Premium.",
            PaidContentException("x") to "Ce titre est payant.",
            GeographicRestrictionException("x") to "Ce titre n'est pas disponible dans ton pays.",
            ContentNotAvailableException("x", GeographicRestrictionException("x")) to "Ce titre n'est pas disponible dans ton pays.",
            AccountTerminatedException("x") to "La chaîne de ce titre a été fermée.",
            ContentNotSupportedException("x") to "Ce titre n'est pas dans un format lisible.",
            ContentNotAvailableException("Got error ERROR: \"Video unavailable\"") to "Ce titre n'est plus disponible sur YouTube.",
        )
        for ((e, message) in l) {
            assertEquals(StreamFail.GONE, why(e), e.toString())
            assertEquals(message, explain(e).message)
        }
    }

    @Test
    fun `une mauvaise réponse peut passer au prochain essai`() {
        for (e in listOf(ParsingException("x"), IllegalStateException(), ContentNotAvailableException("Got error UNPLAYABLE: \"The page needs to be reloaded.\""))) {
            assertEquals(StreamFail.FLAKY, why(e), e.toString())
        }
    }

    @Test
    fun `pas de réseau`() {
        assertEquals(StreamFail.OFFLINE, why(UnknownHostException("www.youtube.com")))
        assertEquals(StreamFail.OFFLINE, why(ExtractionException("x", IOException("coupé"))))
    }

    @Test
    fun `sans son, la vraie cause est cherchée dans les erreurs`() {
        assertEquals(StreamFail.OFFLINE, noSound(listOf(ParsingException("x"), ExtractionException("Couldn't get audio streams", IOException()))).why)
        val none = noSound(emptyList())
        assertEquals(StreamFail.FLAKY, none.why)
        assertEquals("Aucun son lisible pour ce titre.", none.message)
    }

    @Test
    fun `un identifiant invalide ne part pas sur le réseau`() {
        assertEquals(StreamFail.GONE, assertThrows(StreamUnavailable::class.java) { NewPipeResolver(client).resolve("../x") }.why)
    }

    @Test
    fun `une coupure traverse la vraie bibliothèque`() {
        var asked = 0
        val cut = client.newBuilder().addInterceptor { asked++; throw IOException("coupé") }.build()
        assertEquals(StreamFail.OFFLINE, assertThrows(StreamUnavailable::class.java) { NewPipeResolver(cut).resolve("wU26xVT_vBU") }.why)
        assertEquals(1, asked)
    }

    @Test
    fun `les demandes de la bibliothèque passent telles quelles`() {
        val pipe = PipeDownloader(client)
        answer(404, "é")
        val url = server.url("/a?b=c").toString()
        val r = pipe.execute(Request.newBuilder().post(url, "corps".toByteArray()).headers(mapOf("User-Agent" to listOf("le sien"), "X-A" to listOf("1", "2"))).build())
        assertEquals(404, r.responseCode())
        assertEquals("é", r.responseBody())
        assertEquals(url, r.latestUrl())
        val sent = server.takeRequest()
        assertEquals("corps", sent.body!!.utf8())
        assertEquals(listOf("le sien"), sent.headers.values("User-Agent"))
        assertEquals(listOf("1", "2"), sent.headers.values("X-A"))

        answer(200)
        pipe.get(url)
        assertEquals("rustube-android/1.0", server.takeRequest().headers["User-Agent"])
        answer(200)
        pipe.execute(Request.newBuilder().post(url, null).build())
        assertEquals("POST", server.takeRequest().method)
        answer(200)
        pipe.head(url)
        assertEquals("HEAD", server.takeRequest().method)

        answer(429)
        assertThrows(ReCaptchaException::class.java) { pipe.get(url) }
        answer(503)
        assertThrows(IOException::class.java) { pipe.get(url) }
    }
}
