package io.github.antik21.arrivals.sample.navigation

sealed interface Route {
    data object Setup : Route

    data object NewRequest : Route

    data class Request(
        val orderId: String,
    ) : Route

    data object History : Route

    data class Details(
        val orderId: String,
    ) : Route

    data object About : Route
}

/** The back stack survives process death as these strings. */
fun Route.encode(): String =
    when (this) {
        Route.Setup -> "setup"
        Route.NewRequest -> "new"
        is Route.Request -> "request:$orderId"
        Route.History -> "history"
        is Route.Details -> "details:$orderId"
        Route.About -> "about"
    }

/** Null for a string this version does not know, for example one saved before an update. */
fun decodeRoute(text: String): Route? {
    val id = text.substringAfter(':', "")
    return when (text.substringBefore(':')) {
        "setup" -> Route.Setup
        "new" -> Route.NewRequest
        "request" -> id.takeIf { it.isNotEmpty() }?.let { Route.Request(it) }
        "history" -> Route.History
        "details" -> id.takeIf { it.isNotEmpty() }?.let { Route.Details(it) }
        "about" -> Route.About
        else -> null
    }
}
