package io.github.antik21.arrivals.testing

import io.github.antik21.arrivals.scan.ScanStore

private const val LONG_VALUE = 64 * 1024
private const val MANY = 2_000

/**
 * Checks a [ScanStore] implementation against its contract. Call it from a test of the application, with an empty
 * store: it leaves entries behind. It cannot check that [ScanStore.write] is atomic; that data survives a restart
 * is checked by the overload that opens the store itself.
 *
 * @throws IllegalStateException naming the broken rule.
 */
public suspend fun checkScanStore(store: ScanStore) {
    check(store.read().isEmpty()) { "Needs an empty store" }
    val expected = mutableMapOf<String, String>()

    suspend fun write(
        rule: String,
        changes: Map<String, String?>,
    ) {
        store.write(changes)
        changes.forEach { (key, value) -> if (value == null) expected -= key else expected[key] = value }
        check(store.read() == expected) { "Broken rule: $rule" }
    }

    val key = "transfer:" + "5".repeat(88) + ":" + "k".repeat(100)
    val text = """{"v":1,"quote":"'","line":"a\nb","é":"€"}""" + "\n ;%_"
    write("keys and values are kept exactly", mapOf("a" to "1", "A" to "2", "a " to "3", key to text))
    val held = store.read()
    val copy = held.toMap()
    write("a later write is applied", mapOf("later" to "0"))
    check(held == copy) { "Broken rule: read returns a snapshot, which later writes do not change" }
    write("a long value is kept whole", mapOf("long" to "x".repeat(LONG_VALUE), "empty" to ""))
    write("a value replaces the entry of its key", mapOf("a" to "4"))
    write("null deletes that entry and no other", mapOf("a" to null))
    write("deleting what is not there changes nothing", mapOf("never written" to null))
    write("one call may write and delete", mapOf("A" to null, "b" to "5"))
    write("an empty call changes nothing", emptyMap())
    write("a large call is applied whole", (1..MANY).associate { "many:$it" to "$it" })
    write("a large call of deletions is applied whole", (1..MANY).associate { "many:$it" to null })
}

/**
 * [checkScanStore], and that what was written is there for a new instance. [open] returns a new [ScanStore] over the
 * same storage each time, as the application does after a restart; the storage must be empty at the start.
 *
 * @throws IllegalStateException naming the broken rule.
 */
public suspend fun checkScanStore(open: suspend () -> ScanStore) {
    val first = open()
    checkScanStore(first)
    val written = first.read().toMap()
    check(open().read() == written) { "Broken rule: what was written is there after a restart" }
}
