package com.rustube.net

import com.rustube.core.Release
import com.rustube.core.Song
import com.rustube.core.ytm.Ytm
import java.io.IOException
import okhttp3.OkHttpClient
import okhttp3.Request

/** YouTube Music : la recherche de titres, la radio d'un titre et les sorties d'un artiste. Appels bloquants. */
class YtMusic(private val client: OkHttpClient, private val base: String = "https://music.youtube.com") {
    fun search(query: String): List<Song> = Ytm.parseSongs(post("search", Ytm.searchBody(query)))

    /** Ce qui s'écoute avec ce titre ; le titre lui-même est en général le premier. */
    fun radio(videoId: String): List<Song> = Ytm.parseRadio(post("next", Ytm.radioBody(videoId)))

    /** Les albums, singles et EP de l'artiste qui porte ce nom ; vide s'il n'est pas sur YouTube Music. */
    fun releases(artist: String): List<Release> {
        val id = Ytm.parseArtist(post("search", Ytm.artistBody(artist)), artist) ?: return emptyList()
        val (first, more) = Ytm.parseReleases(post("browse", Ytm.browseBody(id)))
        // un rayon qui ne répond pas laisse au moins ses premières sorties
        val rest = more.flatMap { m -> try { Ytm.parseCards(post("browse", Ytm.browseBody(m.id, m.params)), m.album) } catch (_: IOException) { emptyList() } }
        return (first + rest).distinctBy { it.id }
    }

    /** Tous les titres d'un artiste, une fois chacun ; vide s'il n'est pas sur YouTube Music. Plusieurs demandes. */
    fun all(artist: String): List<Song> {
        val id = Ytm.parseArtist(post("search", Ytm.artistBody(artist)), artist) ?: return emptyList()
        val page = post("browse", Ytm.browseBody(id))
        val list = Ytm.parseAllSongs(page)
        val out = ArrayList<Song>()
        if (list != null) {
            var text: String? = post("browse", Ytm.browseBody(list))
            var n = 0
            while (text != null && n++ < PAGES) {
                out.addAll(Ytm.parseSongs(text))
                text = Ytm.parseNext(text)?.let { post("browse", Ytm.nextBody(it)) }
            }
        } else {
            // peu de titres, donc pas de liste : ceux de la page, et ceux de ses sorties
            out.addAll(Ytm.parseTopSongs(page))
            for (r in Ytm.parseReleases(page).first) out.addAll(try { songs(r, artist) } catch (_: IOException) { emptyList() })
        }
        return out.map { if (it.artist.isBlank()) it.copy(artist = artist) else it }.distinctBy { it.key }
    }

    /** Les titres d'une sortie, dans l'ordre. `who` : son artiste, que la page ne répète pas toujours. */
    fun songs(release: Release, who: String): List<Song> =
        Ytm.parseSongs(post("browse", Ytm.browseBody(release.id))).map { if (it.artist.isBlank()) it.copy(artist = who) else it }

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
        /** Cent titres par page. */
        const val PAGES = 10
        /** Le même que Rustube sur PC. */
        const val BROWSER = "Mozilla/5.0 (Windows NT 10.0; Win64; x64; rv:88.0) Gecko/20100101 Firefox/88.0"
    }
}
