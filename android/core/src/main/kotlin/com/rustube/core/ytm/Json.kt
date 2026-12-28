package com.rustube.core.ytm

import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

// Lecture prudente : un champ absent ou d'un autre type donne `null`, jamais une exception.

internal fun parseOrNull(text: String): JsonElement? =
    try { Json.parseToJsonElement(text) } catch (_: SerializationException) { null } catch (_: IllegalArgumentException) { null }

internal operator fun JsonElement?.get(key: String): JsonElement? = (this as? JsonObject)?.get(key)

internal fun JsonElement?.items(): List<JsonElement> = (this as? JsonArray).orEmpty()

internal fun JsonElement?.str(): String? = (this as? JsonPrimitive)?.takeIf { it.isString }?.content

internal fun JsonElement?.num(): Long? = (this as? JsonPrimitive)?.takeIf { !it.isString }?.content?.let { it.toLongOrNull() ?: it.toDoubleOrNull()?.toLong() }
