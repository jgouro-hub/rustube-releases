package com.rustube.net

import java.io.IOException
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody

internal const val AGENT = "rustube-android/1.0"

/** Code HTTP et texte d'une réponse. */
internal class Reply(val code: Int, val body: String) {
    val ok get() = code in 200..299
}

/** Envoie la demande et lit toute la réponse, toujours en UTF-8. */
internal fun OkHttpClient.ask(request: Request): Reply =
    newCall(request).execute().use { Reply(it.code, it.body.bytes().decodeToString()) }

/** Une adresse sous `base` ; chaque morceau de chemin et chaque valeur est échappé. */
internal fun address(base: String, vararg path: String, query: Map<String, String> = emptyMap()): HttpUrl =
    base.toHttpUrl().newBuilder().apply {
        path.forEach { addPathSegment(it) }
        query.forEach { (k, v) -> addQueryParameter(k, v) }
    }.build()

/** Un corps JSON ; en octets, pour qu'OkHttp n'ajoute pas de `charset` au type. */
internal fun jsonBody(text: String): RequestBody = text.encodeToByteArray().toRequestBody("application/json".toMediaType())

/** L'objet JSON d'une réponse ; une page web ou un texte coupé compte comme une panne. */
internal fun jsonObject(text: String, who: String): JsonObject =
    jsonObjectOrNull(text) ?: throw IOException("Réponse illisible de $who.")

internal fun jsonObjectOrNull(text: String): JsonObject? =
    try { Json.parseToJsonElement(text) as? JsonObject } catch (_: SerializationException) { null }

internal operator fun JsonElement?.get(key: String): JsonElement? = (this as? JsonObject)?.get(key)
internal fun JsonElement?.items(): List<JsonElement> = (this as? JsonArray).orEmpty()
internal fun JsonElement?.str(): String? = (this as? JsonPrimitive)?.takeIf { it.isString }?.content
