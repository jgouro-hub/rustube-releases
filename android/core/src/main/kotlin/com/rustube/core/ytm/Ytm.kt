package com.rustube.core.ytm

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
    private const val DOT = " • "
    /** Bien au-delà d'une vraie réponse : évite de déborder la pile sur une réponse absurde. */
    private const val MAX_DEPTH = 200
    private val ID = Regex("[A-Za-z0-9_-]{11}")

    /** Corps de `POST /youtubei/v1/search`. */
    fun searchBody(query: String, lang: String = "fr"): String = body(lang) {
        put("query", query)
        put("params", SONGS)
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
        val about = column(1).split(DOT)
        Song(id, artist = about.first(), title = column(0), duration = about.last().takeIf(::isDuration).orEmpty())
    }.filter { it.title.isNotEmpty() }

    /** Les morceaux d'une radio, dans l'ordre, titre de départ compris ; liste vide si la réponse est illisible. */
    fun parseRadio(json: String): List<Song> = collect(json, "playlistPanelVideoRenderer").mapNotNull { item ->
        if (item["unplayableText"] != null) return@mapNotNull null
        val id = item["videoId"].str() ?: return@mapNotNull null
        // « A », « , », « B », « et », « C », « • », « album », « • », « 2013 »
        val artist = runs(item["longBylineText"]).takeWhile { it.trim() != "•" }.joinToString("").substringBefore(DOT)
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
