package io.hibira.waitingroom

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.longOrNull

internal object JsonValues {
    fun parse(text: String): Any? = try {
        fromElement(Json.parseToJsonElement(text))
    } catch (_: Exception) {
        null
    }

    fun fromElement(e: JsonElement): Any? = when (e) {
        is JsonNull -> null
        is JsonObject -> e.mapValues { fromElement(it.value) }
        is JsonArray -> e.map { fromElement(it) }
        is JsonPrimitive -> when {
            e.isString -> e.content
            e.booleanOrNull != null -> e.booleanOrNull
            e.longOrNull != null -> e.longOrNull
            else -> e.doubleOrNull
        }
    }

    fun stringify(v: Map<String, Any?>): String =
        JsonObject(v.mapValues { (_, x) -> if (x == null) JsonNull else if (x is Number) JsonPrimitive(x) else if (x is Boolean) JsonPrimitive(x) else JsonPrimitive(x.toString()) }).toString()
}

@Suppress("UNCHECKED_CAST")
internal fun Any?.asMap(): Map<String, Any?> = (this as? Map<String, Any?>) ?: emptyMap()

internal fun Map<String, Any?>.str(key: String): String? = this[key]?.let { if (it is String) it else it.toString() }

internal fun Map<String, Any?>.long(key: String): Long? = when (val v = this[key]) {
    is Number -> v.toLong()
    is String -> v.toLongOrNull()
    else -> null
}

internal fun Map<String, Any?>.double(key: String): Double? = when (val v = this[key]) {
    is Number -> v.toDouble()
    else -> null
}
