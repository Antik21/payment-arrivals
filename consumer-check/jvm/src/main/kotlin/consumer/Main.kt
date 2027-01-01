package consumer

import com.sun.net.httpserver.HttpServer
import io.github.antik21.arrivals.Address
import io.github.antik21.arrivals.rpc.OkHttpRpcTransport
import io.github.antik21.arrivals.testing.checkScanStore
import kotlinx.coroutines.runBlocking
import java.net.InetAddress
import java.net.InetSocketAddress
import kotlin.system.exitProcess

/** With `serve <port>`: the fake node over HTTP, for the Android application on an emulator. */
fun main(args: Array<String>) {
    if (args.firstOrNull() == "serve") {
        val server = startNode(args[1].toInt())
        println("Fake node on http://127.0.0.1:${server.address.port}, until interrupted")
        Thread.currentThread().join()
    }
    runBlocking {
        checkScanStore(MemoryStore())
        println("in memory: ${runScenario()}")
        // Again through the library's own HTTP transport, against a server on this computer.
        val server = startNode(0)
        try {
            val url = "http://127.0.0.1:${server.address.port}"
            println("over HTTP: ${runScenario { OkHttpRpcTransport("$url/?${it.query}") }}")
        } finally {
            server.stop(0)
        }
    }
    // OkHttp's threads would keep the process alive for a minute.
    exitProcess(0)
}

private fun startNode(port: Int): HttpServer {
    val server = HttpServer.create(InetSocketAddress(InetAddress.getByName("127.0.0.1"), port), 0)
    server.createContext("/") { exchange ->
        val query =
            exchange.requestURI.query
                .split('&')
                .associate { it.substringBefore('=') to it.substringAfter('=') }
        val request = exchange.requestBody.readBytes().decodeToString()
        val answer =
            runBlocking {
                fakeNode(
                    Address(query.getValue("reference")),
                    query.getValue("units").toLong(),
                    query.getValue("blockTime").toLong(),
                ).post(request)
            }
        val bytes = answer.body.encodeToByteArray()
        exchange.sendResponseHeaders(answer.status, bytes.size.toLong())
        exchange.responseBody.use { it.write(bytes) }
    }
    server.start()
    return server
}
