package io.github.antik21.arrivals.localnet

import io.github.antik21.arrivals.Address
import io.github.antik21.arrivals.Token
import io.github.antik21.arrivals.associatedTokenAddress
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.add
import kotlinx.serialization.json.addJsonArray
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import org.junit.rules.ExternalResource
import java.util.Base64

internal const val SOL = 1_000_000_000L
internal const val UNIT = 1_000_000L

/** A node shared by the tests of one class, with a six-decimal test mint and a second, unwanted one. */
internal class LocalNetwork : ExternalResource() {
    lateinit var node: LocalNode
    lateinit var usdc: Token
    lateinit var other: Token
    private val authority = Keypair()

    override fun before() {
        node = LocalNode.start()
        try {
            runBlocking {
                node.setLamports(authority.address, 100 * SOL)
                usdc = createMint("TUSD")
                other = createMint("OTHER")
            }
        } catch (e: Throwable) {
            node.close()
            throw e
        }
    }

    override fun after() {
        node.close()
    }

    fun wallet(): Keypair = Keypair().also { node.setLamports(it.address, 10 * SOL) }

    private suspend fun createMint(symbol: String): Token {
        val mint = Keypair()
        val instructions = Ix.createMint(authority.address, mint.address, authority.address, rent(82), DECIMALS)
        send(instructions, authority, listOf(mint))
        return node.client().loadToken(mint.address, symbol)
    }

    /** Gives [owner] the token account, if missing, and [units] in it. */
    suspend fun fund(
        owner: Address,
        token: Token,
        units: Long,
    ) {
        val create = Ix.createTokenAccount(authority.address, owner, token.mint)
        val account = associatedTokenAddress(owner, token.mint)
        val mint = Ix.mintTo(token.mint, account, authority.address, units)
        send(listOfNotNull(create, mint.takeIf { units != 0L }), authority)
    }

    fun blockhash(): Address {
        val result = node.call("getLatestBlockhash") { addJsonObject { put("commitment", "confirmed") } }
        return Address(
            result.jsonObject
                .getValue("value")
                .jsonObject
                .getValue("blockhash")
                .jsonPrimitive.content,
        )
    }

    /** Sends an already signed transaction. */
    fun submit(
        signed: ByteArray,
        skipPreflight: Boolean = false,
    ): JsonObject =
        node.raw("sendTransaction") {
            add(Base64.getEncoder().encodeToString(signed))
            addJsonObject {
                put("encoding", "base64")
                put("skipPreflight", skipPreflight)
                put("preflightCommitment", "confirmed")
            }
        }

    /** Sends and waits until the node reports [commitment]; a failure on chain is returned, not thrown. */
    fun land(
        signed: ByteArray,
        skipPreflight: Boolean = false,
        commitment: String = "confirmed",
    ): String {
        val answer = submit(signed, skipPreflight)
        check("error" !in answer) { "sendTransaction: ${answer["error"]}" }
        val signature = answer.getValue("result").jsonPrimitive.content
        awaitStatus(signature, commitment)
        return signature
    }

    fun transaction(signature: String): JsonObject {
        val result =
            node.call("getTransaction") {
                add(signature)
                addJsonObject {
                    put("encoding", "jsonParsed")
                    put("maxSupportedTransactionVersion", 1)
                }
            }
        return result.jsonObject
    }

    fun status(signature: String): JsonObject? {
        val result =
            node.call("getSignatureStatuses") {
                addJsonArray { add(signature) }
                addJsonObject { put("searchTransactionHistory", true) }
            }
        return result.jsonObject
            .getValue("value")
            .jsonArray
            .single()
            .takeUnless { it is JsonNull }
            ?.jsonObject
    }

    fun awaitStatus(
        signature: String,
        commitment: String,
    ): JsonObject {
        val accepted = if (commitment == "confirmed") setOf("confirmed", "finalized") else setOf(commitment)
        return await("$signature to be $commitment") {
            status(signature)?.takeIf { it["confirmationStatus"]?.jsonPrimitive?.content in accepted }
        }
    }

    fun send(
        instructions: List<Instruction>,
        feePayer: Keypair,
        others: List<Keypair> = emptyList(),
    ): String {
        val signature = land(legacy(blockhash(), instructions, feePayer, others))
        val error = status(signature)?.get("err")
        check(error == JsonNull) { "Transaction $signature failed: $error" }
        return signature
    }

    fun rent(size: Int): Long =
        node
            .call("getMinimumBalanceForRentExemption") { add(size) }
            .jsonPrimitive.content
            .toLong()

    /** Base units in the associated token account, or null when there is none. Above `Long.MAX_VALUE` it wraps. */
    suspend fun balance(
        owner: Address,
        token: Token,
    ): Long? {
        val account = associatedTokenAddress(owner, token.mint)
        val answer = node.raw("getTokenAccountBalance") { add(account.base58) }
        val value = answer["result"]?.jsonObject?.getValue("value")?.jsonObject ?: return null
        return value
            .getValue("amount")
            .jsonPrimitive.content
            .toULong()
            .toLong()
    }

    private companion object {
        const val DECIMALS = 6
    }
}
