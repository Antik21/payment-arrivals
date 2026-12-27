package io.github.antik21.arrivals.nfc

/** Shared by the publications and the service, which the system creates itself. */
internal object PublishedRequest {
    @Volatile
    private var current: PaymentPublication? = null

    // Outlives a superseded publication: the platform holds one preference for the whole app.
    private var undoPreference: (() -> Unit)? = null

    val ndefFile: ByteArray get() = current?.ndefFile ?: NdefFile.EMPTY

    @Synchronized
    fun replace(publication: PaymentPublication) {
        current = publication
    }

    @Synchronized
    fun withdraw(publication: PaymentPublication) {
        if (current !== publication) return
        current = null
        undoPreference?.invoke()
        undoPreference = null
    }

    @Synchronized
    fun prefer(
        publication: PaymentPublication,
        set: () -> Boolean,
        undo: () -> Unit,
    ): Boolean {
        if (current !== publication || !set()) return false
        undoPreference = undo
        return true
    }
}
