package io.github.antik21.arrivals.sample

import io.github.antik21.arrivals.sample.navigation.Route
import io.github.antik21.arrivals.sample.navigation.decodeRoute
import io.github.antik21.arrivals.sample.navigation.encode
import io.github.antik21.arrivals.sample.navigation.open
import io.github.antik21.arrivals.sample.navigation.pop
import io.github.antik21.arrivals.sample.navigation.push
import io.github.antik21.arrivals.sample.navigation.resetTo
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class RouteTest {
    @Test
    fun routesSurviveSaving() {
        val routes =
            listOf(
                Route.Setup,
                Route.NewRequest,
                Route.Request("a:b"),
                Route.History,
                Route.Details("42"),
                Route.About,
            )
        assertEquals(routes, routes.map { decodeRoute(it.encode()) })
        assertNull(decodeRoute("request:"))
        assertNull(decodeRoute("gone"))
    }

    @Test
    fun backStack() {
        val stack = mutableListOf<Route>(Route.NewRequest)
        stack.pop()
        stack.push(Route.History)
        stack.push(Route.History)
        assertEquals(listOf(Route.NewRequest, Route.History), stack)
        stack.resetTo(Route.NewRequest)
        assertEquals(listOf<Route>(Route.NewRequest), stack)
    }

    @Test
    fun showingTheCodeAgainReturnsToItsScreenInsteadOfPilingUp() {
        val request = Route.Request("o1")
        val details = Route.Details("o1")
        val stack = mutableListOf(Route.NewRequest, request, details)

        stack.open(request)
        assertEquals(listOf(Route.NewRequest, request), stack)

        stack.resetTo(Route.History)
        stack.push(details)
        stack.open(request)
        stack.open(details)
        assertEquals(listOf(Route.History, details), stack)
    }
}
