package io.github.antik21.arrivals.sample.data

/**
 * One store belongs to one cluster, so each cluster has its own file. Debug builds made before the schema was
 * settled used `arrivals-*.db`, also as version 1: Room refuses to open those, so their names are left alone.
 */
fun databaseName(genesisHash: String): String = "payments-${genesisHash.take(8)}.db"
