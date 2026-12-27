package io.github.antik21.arrivals.sample

import android.app.Application

class ArrivalsApp : Application() {
    private var graph: Graph? = null

    /** One graph per process: the first endpoint asked for stays until the process ends. Main thread only. */
    fun graph(endpoint: Endpoint): Graph = graph ?: Graph(this, endpoint).also { graph = it }
}
