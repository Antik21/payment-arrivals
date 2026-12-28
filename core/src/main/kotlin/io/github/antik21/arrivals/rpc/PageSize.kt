package io.github.antik21.arrivals.rpc

internal val RpcException.isTooLarge: Boolean
    get() = this is RpcException.Malformed && message.orEmpty().contains(TOO_LARGE)

/** How many entries to ask for at once: halved while the answer is over a limit, and kept for the next page. */
internal class PageSize(
    private var limit: Int,
) {
    suspend fun <T> fetch(ask: suspend (limit: Int) -> T): T {
        while (true) {
            try {
                return ask(limit)
            } catch (e: RpcException.Malformed) {
                if (!e.isTooLarge || limit == 1) throw e
                limit /= 2
            }
        }
    }
}
