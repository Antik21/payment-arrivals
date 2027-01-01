package io.github.antik21.arrivals.scan

/**
 * Persistence owned by the application: a map of strings that the library alone understands. One store belongs to one
 * cluster. Keep keys and values exactly as given; their format is versioned and may change between releases.
 * `checkScanStore` of the `:testing` module tests an implementation.
 *
 * The scanner never calls [write] concurrently; [read] may run beside it. Implementations must be main-safe.
 */
public interface ScanStore {
    /** Every entry written and not deleted since. */
    public suspend fun read(): Map<String, String>

    /**
     * Applies [changes] atomically, all or none: progress saved without its transfers loses payments for good.
     * A value replaces the entry of its key, null deletes it; other entries stay.
     */
    public suspend fun write(changes: Map<String, String?>)
}
