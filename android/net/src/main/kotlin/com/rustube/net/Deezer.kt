package com.rustube.net

import com.rustube.core.Keys
import com.rustube.core.Neighbor
import com.rustube.core.ytm.DeezerParse
import java.io.IOException
import kotlinx.serialization.json.JsonArray
import okhttp3.OkHttpClient
import okhttp3.Request

/** Les artistes proches, vus par Deezer. Appels bloquants. */
class Deezer(private val client: OkHttpClient, private val base: String = "https://api.deezer.com") {
    /** Fiche d'un artiste. Nom identique exigé : mieux vaut rien qu'un homonyme. */
    fun find(name: String): Neighbor? {
        val key = Keys.norm(name)
        return get("search", "artist", query = mapOf("q" to name, "limit" to "5")).find { Keys.norm(it.name) == key }
    }

    fun related(id: Long): List<Neighbor> = get("artist", id.toString(), "related", query = mapOf("limit" to "20"))

    private fun get(vararg path: String, query: Map<String, String>): List<Neighbor> {
        val reply = client.ask(Request.Builder().url(address(base, *path, query = query)).header("User-Agent", AGENT).build())
        if (!reply.ok) throw IOException("Deezer ne répond pas (${reply.code}).")
        // trop de demandes : Deezer répond 200 avec `error`. Ce n'est pas « aucun artiste », il ne faut pas le retenir.
        if (jsonObject(reply.body, "Deezer")["data"] !is JsonArray) throw IOException("Deezer ne répond pas pour l'instant.")
        return DeezerParse.artists(reply.body)
    }
}
