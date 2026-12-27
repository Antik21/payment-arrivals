package io.github.antik21.arrivals.sample

import android.content.Intent

/** Release builds know devnet only. */
@Suppress("UNUSED_PARAMETER")
internal fun endpointFrom(intent: Intent): Endpoint = Endpoint.DEVNET
