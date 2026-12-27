package io.github.antik21.arrivals.rpc

import io.github.antik21.arrivals.Address
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.longOrNull

internal fun malformed(what: String): Nothing = throw RpcException.Malformed("Unexpected RPC data: $what")

internal fun JsonElement?.asObject(what: String): JsonObject = this as? JsonObject ?: malformed(what)

internal fun JsonElement?.asString(what: String): String =
    (this as? JsonPrimitive)?.takeIf { it.isString }?.content ?: malformed(what)

internal fun JsonElement?.asNumber(what: String): JsonPrimitive =
    (this as? JsonPrimitive)?.takeIf { !it.isString && it !is JsonNull } ?: malformed(what)

internal fun JsonElement?.asAddress(what: String): Address {
    val text = asString(what)
    return runCatching { Address(text) }.getOrElse { malformed(what) }
}

internal fun JsonObject.objectAt(name: String): JsonObject = this[name].asObject(name)

internal fun JsonObject.arrayAt(name: String): JsonArray = this[name] as? JsonArray ?: malformed(name)

internal fun JsonObject.stringAt(name: String): String = this[name].asString(name)

internal fun JsonObject.longAt(name: String): Long = this[name].asNumber(name).longOrNull ?: malformed(name)

internal fun JsonObject.booleanAt(name: String): Boolean = this[name].asNumber(name).booleanOrNull ?: malformed(name)

internal fun JsonObject.optional(name: String): JsonElement? = this[name]?.takeUnless { it is JsonNull }
