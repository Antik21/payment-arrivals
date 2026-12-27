package io.github.antik21.arrivals.sample

import com.solana.publickey.SolanaPublicKey
import io.github.antik21.arrivals.Address
import io.github.antik21.arrivals.TokenAmount
import io.github.antik21.arrivals.associatedTokenAddress
import io.github.antik21.arrivals.request.TransferRequest
import io.github.antik21.arrivals.rpc.transactionSignature
import kotlinx.coroutines.runBlocking
import org.junit.Assume.assumeTrue
import java.net.HttpURLConnection
import java.net.URI
import java.security.KeyPairGenerator
import java.security.Signature
import java.util.Base64
import kotlin.test.Test

private const val GENESIS = "cGfHiC6Kgg3FpFZvgwGcswsCRtp4aBP2fzuXRQPizuN"
private const val MINT = "US517G5965aydkZ46HS38QLi7UQiSojurfbQfKCELFx"
private const val SOL = 1_000_000_000L
private val SYSTEM = Address("11111111111111111111111111111111")
private val TOKEN = Address("TokenkegQfeZyiNwAJbNbGKPFXCWuBvf9Ss623VQ5DA")
private val ASSOCIATED_TOKEN = Address("ATokenGPvbdGVxr1b2hvZbsiqW5xWH25efTNsLJA8knL")

/**
 * Not a test: plays the payer on a local node for a manual run. Skipped unless `-PlocalPay` is given.
 * `-PlocalPay=setup` creates the test mint; `-PlocalPay='solana:…'` pays that request.
 */
class LocalPayer {
    private val node = System.getProperty("localNode").orEmpty()

    @Test
    fun pay() =
        runBlocking<Unit> {
            val command = System.getProperty("localPay").orEmpty()
            assumeTrue(command.isNotEmpty())
            require(node.startsWith("http://127.0.0.1:")) { "A local node only: $node" }
            check("\"$GENESIS\"" in call("getGenesisHash", "[]")) { "Start the node with --genesis-hash=$GENESIS" }
            createMint()
            if (command == "setup") return@runBlocking
            send(TransferRequest.parse(command))
        }

    private fun createMint() {
        // Mint layout: no authorities, supply 0, then decimals at 44 and "initialized" at 45.
        val mint = ByteArray(82)
        mint[44] = 6
        mint[45] = 1
        val hex = mint.joinToString("") { "%02x".format(it) }
        call(
            "surfnet_setAccount",
            """["$MINT",{"lamports":$SOL,"owner":"${TOKEN.base58}","data":"$hex"}]""",
        )
    }

    private suspend fun send(request: TransferRequest) {
        val keys = KeyPairGenerator.getInstance("Ed25519").generateKeyPair()
        val payer =
            Address(
                SolanaPublicKey(
                    keys.public.encoded
                        .takeLast(32)
                        .toByteArray(),
                ).base58(),
            )
        val recipient = request.recipient
        val mint = Address(MINT)
        require(request.splToken == mint) { "The request asks another token than the local one" }
        val amount = TokenAmount.parse(requireNotNull(request.amount), 6).baseUnits.toLong()
        call("surfnet_setAccount", """["${payer.base58}",{"lamports":$SOL}]""")
        // The receiver pays fees and account rent when it refunds.
        call("surfnet_setAccount", """["${recipient.base58}",{"lamports":$SOL}]""")
        call("surfnet_setTokenAccount", """["${payer.base58}","$MINT",{"amount":$amount}]""")

        // Signer first, then writable accounts, then read-only ones.
        val source = associatedTokenAddress(payer, mint)
        val target = associatedTokenAddress(recipient, mint)
        val accounts =
            listOf(payer, source, target, recipient, mint) +
                listOf(SYSTEM, TOKEN, ASSOCIATED_TOKEN) + request.references

        fun index(address: Address) = accounts.indexOf(address).toByte()

        fun instruction(
            program: Address,
            uses: List<Address>,
            data: ByteArray,
        ) = byteArrayOf(index(program), uses.size.toByte()) + uses.map(::index).toByteArray() +
            byteArrayOf(data.size.toByte()) + data

        val blockhash = """"blockhash":"(\w+)"""".toRegex().find(call("getLatestBlockhash", "[]"))!!.groupValues[1]
        val create =
            instruction(
                ASSOCIATED_TOKEN,
                listOf(payer, target, recipient, mint, SYSTEM, TOKEN),
                byteArrayOf(1),
            )
        val transfer =
            instruction(
                TOKEN,
                listOf(source, mint, target, payer) + request.references,
                byteArrayOf(12) + ByteArray(8) { (amount ushr (8 * it)).toByte() } + byteArrayOf(6),
            )
        val readOnly = accounts.size - 3
        val message =
            byteArrayOf(1, 0, readOnly.toByte(), accounts.size.toByte()) +
                accounts.fold(ByteArray(0)) { all, account -> all + bytes(account) } +
                bytes(Address(blockhash)) + byteArrayOf(2) + create + transfer
        val signature =
            Signature.getInstance("Ed25519").run {
                initSign(keys.private)
                update(message)
                sign()
            }
        val transaction = byteArrayOf(1) + signature + message
        call(
            "sendTransaction",
            """["${Base64.getEncoder().encodeToString(transaction)}",{"encoding":"base64"}]""",
        )
        println("Paid ${request.amount}: ${transactionSignature(transaction)} from ${payer.base58}")
    }

    private fun bytes(address: Address) = SolanaPublicKey.from(address.base58).bytes

    private fun call(
        method: String,
        params: String,
    ): String {
        val connection = URI(node).toURL().openConnection() as HttpURLConnection
        connection.requestMethod = "POST"
        connection.doOutput = true
        connection.setRequestProperty("Content-Type", "application/json")
        val body = """{"jsonrpc":"2.0","id":1,"method":"$method","params":$params}"""
        connection.outputStream.use { it.write(body.encodeToByteArray()) }
        val answer = connection.inputStream.use { it.readBytes().decodeToString() }
        check("\"error\"" !in answer) { "$method: $answer" }
        return answer
    }
}
