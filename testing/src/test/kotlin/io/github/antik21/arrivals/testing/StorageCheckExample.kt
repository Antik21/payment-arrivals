package io.github.antik21.arrivals.testing

import java.io.File

/** In a test of the application: the factory has to open the same storage anew, not return one instance again. */
internal suspend fun checkTheStore(directory: File) {
    val file = File(directory, "scan-store")
    checkScanStore { FileScanStore(file) }
}
