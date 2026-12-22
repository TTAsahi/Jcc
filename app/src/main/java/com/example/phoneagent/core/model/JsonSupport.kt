package com.example.phoneagent.core.model

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull

internal val lenientJson = Json {
    ignoreUnknownKeys = true
    isLenient = true
}

internal fun parseJsonOrNull(text: String): JsonElement? =
    try {
        lenientJson.parseToJsonElement(text)
    } catch (e: IllegalArgumentException) {
        null
    }

internal fun JsonElement?.asStr(): String? =
    (this as? JsonPrimitive)?.takeIf { it !is JsonNull }?.content

internal fun JsonElement?.asInt(): Int? {
    val p = (this as? JsonPrimitive)?.takeIf { it !is JsonNull } ?: return null
    return p.intOrNull ?: p.doubleOrNull?.toInt()
}

internal fun JsonElement?.asDouble(): Double? =
    (this as? JsonPrimitive)?.takeIf { it !is JsonNull }?.doubleOrNull

internal fun JsonElement?.asObj(): JsonObject? = this as? JsonObject

internal fun JsonElement?.asArr(): JsonArray? = this as? JsonArray

internal fun JsonElement?.asBool(): Boolean? =
    (this as? JsonPrimitive)?.takeIf { it !is JsonNull }?.content?.toBooleanStrictOrNull()
