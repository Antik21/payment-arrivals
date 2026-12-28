package io.github.antik21.arrivals.localnet

import io.github.antik21.arrivals.Address
import io.github.antik21.arrivals.Cluster
import io.github.antik21.arrivals.rpc.OkHttpRpcTransport
import io.github.antik21.arrivals.rpc.RpcClient
import io.github.antik21.arrivals.rpc.RpcTransport
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArrayBuilder
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.add
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import java.io.File
import java.net.InetAddress
import java.net.ServerSocket
import java.nio.file.Files
import java.security.SecureRandom
import java.util.concurrent.TimeUnit

/** One offline Surfpool process on free loopback ports, with throwaway files. */
internal class LocalNode private constructor(
    private val process: Process,
    private val directory: File,
    val url: String,
    private val genesis: Address,
) : AutoCloseable {
    private val transport = OkHttpRpcTransport(url)
    private val hook = Thread { process.destroyForcibly() }.also(Runtime.getRuntime()::addShutdownHook)

    fun client(wrap: (RpcTransport) -> RpcTransport = { it }): RpcClient =
        RpcClient(Cluster("local", url, genesis.base58), wrap(FromItsStart(transport)))

    /** The whole JSON-RPC answer, so that tests can see errors and the exact shape. */
    fun raw(
        method: String,
        params: JsonArrayBuilder.() -> Unit = {},
    ): JsonObject {
        val request =
            buildJsonObject {
                put("jsonrpc", "2.0")
                put("id", 1)
                put("method", method)
                putJsonArray("params", params)
            }
        val response = runBlocking { transport.post(request.toString()) }
        return Json.parseToJsonElement(response.body).jsonObject
    }

    fun call(
        method: String,
        params: JsonArrayBuilder.() -> Unit = {},
    ): JsonElement {
        val answer = raw(method, params)
        check("error" !in answer) { "$method: ${answer["error"]}" }
        return answer.getValue("result")
    }

    override fun close() {
        process.destroy()
        if (!process.waitFor(STOP_SECONDS, TimeUnit.SECONDS)) process.destroyForcibly().waitFor()
        Runtime.getRuntime().removeShutdownHook(hook)
        directory.deleteRecursively()
    }

    companion object {
        private const val STOP_SECONDS = 20L
        private const val SLOT_MILLIS = 200

        fun start(): LocalNode {
            val binary = File(requireNotNull(System.getProperty("surfpool")) { "Run the localNetworkTest task" })
            require(binary.canExecute()) { "Not an executable surfpool binary: $binary" }
            val directory = Files.createTempDirectory("surfpool").toFile()
            val genesis = Address.of(ByteArray(Address.SIZE).also(SecureRandom()::nextBytes))
            val (rpc, ws, studio) = freePorts(3)
            val builder =
                ProcessBuilder(
                    binary.absolutePath,
                    "start",
                    "--offline",
                    "--no-tui",
                    "--no-deploy",
                    "--no-studio",
                    "--host=127.0.0.1",
                    "--port=$rpc",
                    "--ws-port=$ws",
                    "--studio-port=$studio",
                    "--tpu-quic-port=0",
                    "--airdrop-amount=0",
                    "--slot-time=$SLOT_MILLIS",
                    "--genesis-hash=$genesis",
                    "--log-path=${File(directory, "logs")}",
                ).directory(directory)
                    .redirectErrorStream(true)
                    .redirectOutput(File(directory, "output.log"))
            // Nothing from the developer's machine: no datasource to fork from, no default keypair to read.
            builder.environment().keys.removeIf { it.startsWith("SURFPOOL_") }
            builder.environment()["HOME"] = directory.absolutePath
            val node = LocalNode(builder.start(), directory, "http://127.0.0.1:$rpc", genesis)
            try {
                node.awaitHealth()
            } catch (e: Throwable) {
                System.err.println(File(directory, "output.log").readText())
                node.close()
                throw e
            }
            return node
        }

        private fun freePorts(count: Int): List<Int> {
            val loopback = InetAddress.getByName("127.0.0.1")
            val sockets = List(count) { ServerSocket(0, 1, loopback) }
            return sockets.map { socket -> socket.use { it.localPort } }
        }
    }

    private fun awaitHealth() {
        await("surfpool to answer") {
            check(process.isAlive) { "Surfpool exited with ${process.exitValue()}" }
            val health = runCatching { raw("getHealth")["result"]?.jsonPrimitive?.content }
            health.getOrNull().takeIf { it == "ok" }
        }
        // Another process may have taken the port first: no test may write to a node it did not start.
        check(call("getGenesisHash").jsonPrimitive.content == genesis.base58) { "Not the node this test started" }
    }

    fun setLamports(
        account: Address,
        lamports: Long,
    ) {
        call("surfnet_setAccount") {
            add(account.base58)
            addJsonObject { put("lamports", lamports) }
        }
    }
}

/** Polls with a generous limit: the machine running this may be busy. */
internal fun <T : Any> await(
    what: String,
    seconds: Long = 120,
    attempt: () -> T?,
): T {
    val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(seconds)
    while (true) {
        attempt()?.let { return it }
        check(System.nanoTime() < deadline) { "Timed out waiting for $what" }
        Thread.sleep(POLL_MILLIS)
    }
}

private const val POLL_MILLIS = 100L
