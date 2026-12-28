package com.rustube.net

import com.rustube.core.Song
import com.rustube.core.ytm.Ytm
import java.io.IOException
import okhttp3.OkHttpClient
import okhttp3.Request

/** YouTube Music : la recherche de titres et la radio d'un titre. Appels bloquants. */
class YtMusic(private val client: OkHttpClient, private val base: String = "https://music.youtube.com") {
    fun search(query: String): List<Song> = Ytm.parseSongs(post("search", Ytm.searchBody(query)))

    /** Ce qui s'écoute avec ce titre ; le titre lui-même est en général le premier. */
    fun radio(videoId: String): List<Song> = Ytm.parseRadio(post("next", Ytm.radioBody(videoId)))

    private fun post(endpoint: String, body: String): String {
        val request = Request.Builder()
            .url(address(base, "youtubei", "v1", endpoint, query = mapOf("alt" to "json")))
            .header("Origin", "https://music.youtube.com")
            .header("User-Agent", BROWSER)
            .post(jsonBody(body))
            .build()
        val reply = client.ask(request)
        if (!reply.ok) throw IOException("YouTube Music ne répond pas (${reply.code}).")
        jsonObject(reply.body, "YouTube Music")
        return reply.body
    }

    private companion object {
        /** Le même que Rustube sur PC. */
        const val BROWSER = "Mozilla/5.0 (Windows NT 10.0; Win64; x64; rv:88.0) Gecko/20100101 Firefox/88.0"
    }
}
