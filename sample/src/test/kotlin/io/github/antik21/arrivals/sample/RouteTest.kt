package io.github.antik21.arrivals.sample

import io.github.antik21.arrivals.sample.navigation.Route
import io.github.antik21.arrivals.sample.navigation.decodeRoute
import io.github.antik21.arrivals.sample.navigation.encode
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
}
