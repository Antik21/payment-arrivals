package io.github.antik21.arrivals.rpc

import io.github.antik21.arrivals.Address
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject

// Stands for data that was not read but is there.
private val UNREAD_DATA = JsonArray(listOf(JsonPrimitive("unread"), JsonPrimitive("base64")))

internal suspend fun RpcClient.accountInfo(address: Address): JsonObject? =
    try {
        account(address, sliced = false)
    } catch (e: RpcException.Malformed) {
        if (!e.isTooLarge) throw e
        // Nothing that can receive money or be a mint is this large: its owner says enough.
        account(address, sliced = true)?.let { JsonObject(it + ("data" to UNREAD_DATA)) }
    }

private suspend fun RpcClient.account(
    address: Address,
    sliced: Boolean,
): JsonObject? =
    route.ask { node ->
        val result =
            node
                .call("getAccountInfo") {
                    add(address.base58)
                    addJsonObject {
                        put("encoding", if (sliced) "base64" else "jsonParsed")
                        put("commitment", RpcClient.COMMITMENT)
                        if (sliced) {
                            putJsonObject("dataSlice") {
                                put("offset", 0)
                                put("length", 0)
                            }
                        }
                    }
                }.asObject("account info result")
        result.optional("value")?.asObject("account")
    }
