package com.rustube.core.ytm

import com.rustube.core.Keys
import com.rustube.core.Release
import com.rustube.core.Song
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject

/** Les demandes à YouTube Music et la lecture de ses réponses, comme Rustube sur PC (`discover.rs`). Sans réseau. */
object Ytm {
    /** Filtre « Titres » de la recherche. */
    private const val SONGS = "EgWKAQIIAWoMEA4QChADEAQQCRAF"
    /** Filtre « Artistes ». */
    private const val ARTISTS = "EgWKAQIgAWoMEA4QChADEAQQCRAF"
    private const val DOT = " • "
    /** Bien au-delà d'une vraie réponse : évite de déborder la pile sur une réponse absurde. */
    private const val MAX_DEPTH = 200
    private val ID = Regex("[A-Za-z0-9_-]{11}")

    /** Corps de `POST /youtubei/v1/search`. */
    fun searchBody(query: String, lang: String = "fr"): String = body(lang) {
        put("query", query)
        put("params", SONGS)
    }

    fun artistBody(name: String, lang: String = "fr"): String = body(lang) {
        put("query", name)
        put("params", ARTISTS)
    }

    /** Corps de `POST /youtubei/v1/browse` : la page d'un artiste, d'un album, ou la suite d'un rayon. */
    fun browseBody(id: String, params: String = "", lang: String = "fr"): String = body(lang) {
        put("browseId", id)
        if (params.isNotEmpty()) put("params", params)
    }

    /** Corps de `POST /youtubei/v1/next` : la radio d'un titre. */
    fun radioBody(videoId: String, lang: String = "fr"): String = body(lang) {
        put("videoId", videoId)
        put("playlistId", "RDAMVM$videoId")
        put("isAudioOnly", true)
    }

    fun validVideoId(id: String): Boolean = ID.matches(id)

    /** Les morceaux d'une recherche ; liste vide si la réponse est illisible. */
    fun parseSongs(json: String): List<Song> = collect(json, "musicResponsiveListItemRenderer").mapNotNull { item ->
        val id = item["playlistItemData"]["videoId"].str() ?: return@mapNotNull null
        val columns = (item["flexColumns"] as? JsonArray) ?: return@mapNotNull null
        fun column(i: Int) = runs(columns.getOrNull(i)["musicResponsiveListItemFlexColumnRenderer"]["text"]).joinToString("")
        // « artiste • album • 3:28 »
        val about = names(runs(columns.getOrNull(1)["musicResponsiveListItemFlexColumnRenderer"]["text"])).joinToString("").split(DOT)
        // la page d'un album met la durée dans une colonne à part
        val side = runs((item["fixedColumns"] as? JsonArray)?.firstOrNull()["musicResponsiveListItemFixedColumnRenderer"]["text"]).joinToString("")
        Song(id, artist = about.first(), title = column(0), duration = (about.last().takeIf(::isDuration) ?: side.takeIf(::isDuration)).orEmpty())
    }.filter { it.title.isNotEmpty() }

    /** La page de l'artiste qui porte exactement ce nom ; `null` s'il n'y en a pas. */
    fun parseArtist(json: String, name: String): String? = collect(json, "musicResponsiveListItemRenderer").firstNotNullOfOrNull { item ->
        val id = item["navigationEndpoint"]["browseEndpoint"]["browseId"].str()?.takeIf { it.startsWith("UC") } ?: return@firstNotNullOfOrNull null
        val title = runs((item["flexColumns"] as? JsonArray)?.firstOrNull()["musicResponsiveListItemFlexColumnRenderer"]["text"]).joinToString("")
        id.takeIf { Keys.norm(title) == Keys.norm(name) }
    }

    /** Dans la page d'un artiste, la liste de tous ses titres ; `null` s'il en a trop peu pour qu'il y en ait une. */
    fun parseAllSongs(json: String): String? = collect(json, "musicShelfRenderer").firstNotNullOfOrNull { s ->
        s["bottomEndpoint"]["browseEndpoint"]["browseId"].str()?.takeIf { it.startsWith("VL") }
    }

    /** Les quelques titres que la page d'un artiste montre d'elle-même. */
    fun parseTopSongs(json: String): List<Song> = collect(json, "musicShelfRenderer").flatMap { parseSongs(it.toString()) }

    /** Ce qui donne la page suivante d'une longue liste ; `null` à la dernière. */
    fun parseNext(json: String): String? = collect(json, "continuationItemRenderer").firstNotNullOfOrNull { it["continuationEndpoint"]["continuationCommand"]["token"].str() }

    fun nextBody(token: String, lang: String = "fr"): String = body(lang) { put("continuation", token) }

    /** La suite d'un rayon de sorties. */
    data class More(val id: String, val params: String, val album: Boolean)

    /** Les sorties de la page d'un artiste, et les rayons à suivre pour les avoir toutes. */
    fun parseReleases(json: String): Pair<List<Release>, List<More>> {
        val out = ArrayList<Release>()
        val more = ArrayList<More>()
        for (shelf in collect(json, "musicCarouselShelfRenderer")) {
            val head = shelf["header"]["musicCarouselShelfBasicHeaderRenderer"]
            val album = runs(head["title"]).joinToString("").lowercase().startsWith("album")
            val l = parseCards(shelf.toString(), album)
            // les autres rayons : clips, artistes proches
            if (l.isEmpty()) continue
            out.addAll(l)
            val next = head["moreContentButton"]["buttonRenderer"]["navigationEndpoint"]["browseEndpoint"]
            val (id, params) = (next["browseId"].str() ?: continue) to (next["params"].str() ?: continue)
            more.add(More(id, params, album))
        }
        return out.distinctBy { it.id } to more
    }

    /** Les sorties d'un rayon. */
    fun parseCards(json: String, album: Boolean): List<Release> = collect(json, "musicTwoRowItemRenderer").mapNotNull { c ->
        val id = c["navigationEndpoint"]["browseEndpoint"]["browseId"].str()?.takeIf { it.startsWith("MPREb_") } ?: return@mapNotNull null
        val cover = (c["thumbnailRenderer"]["musicThumbnailRenderer"]["thumbnail"]["thumbnails"] as? JsonArray)?.lastOrNull()["url"].str().orEmpty()
        Release(id, runs(c["title"]).joinToString(""), runs(c["subtitle"]).joinToString("").replace(DOT, ", "), cover.takeIf { it.startsWith("https://") }.orEmpty(), album)
    }.filter { it.title.isNotEmpty() }

    /** Les morceaux d'une radio, dans l'ordre, titre de départ compris ; liste vide si la réponse est illisible. */
    fun parseRadio(json: String): List<Song> = collect(json, "playlistPanelVideoRenderer").mapNotNull { item ->
        if (item["unplayableText"] != null) return@mapNotNull null
        val id = item["videoId"].str() ?: return@mapNotNull null
        // « A », « , », « B », « et », « C », « • », « album », « • », « 2013 »
        val artist = names(runs(item["longBylineText"]).takeWhile { it.trim() != "•" }).joinToString("").substringBefore(DOT)
        Song(id, artist, title = runs(item["title"]).joinToString(""), duration = runs(item["lengthText"]).joinToString(""))
    }.filter { it.title.isNotEmpty() }

    private fun body(lang: String, fields: JsonObjectBuilder.() -> Unit): String = buildJsonObject {
        putJsonObject("context") {
            putJsonObject("client") {
                put("clientName", "WEB_REMIX")
                put("clientVersion", "1.20240101.01.00")
                put("hl", lang)
            }
        }
        fields()
    }.toString()

    private fun runs(text: JsonElement?): List<String> = text["runs"].items().mapNotNull { it["text"].str() }

    /** « A », « et », « B » : deux artistes, écrits « A, B » comme dans les fichiers du PC. Un nom de groupe tient en un seul morceau. */
    private fun names(l: List<String>) = l.map { if (it == " et " || it == " & " || it == " and ") ", " else it }

    private fun isDuration(s: String) = ':' in s && s.all { it in '0'..'9' || it == ':' }

    /** Tous les objets rangés sous `key`, dans l'ordre, sans chercher à l'intérieur de ceux trouvés. */
    private fun collect(json: String, key: String): List<JsonElement> {
        val out = ArrayList<JsonElement>()
        fun walk(v: JsonElement, depth: Int) {
            if (depth > MAX_DEPTH) return
            when (v) {
                is JsonObject -> for ((k, x) in v) when (k) {
                    key -> out.add(x)
                    // le même morceau en version clip, à côté de sa version son : on ne le compte pas deux fois
                    "counterpart" -> Unit
                    else -> walk(x, depth + 1)
                }
                is JsonArray -> v.forEach { walk(it, depth + 1) }
                else -> Unit
            }
        }
        parseOrNull(json)?.let { walk(it, 0) }
        return out
    }
}
