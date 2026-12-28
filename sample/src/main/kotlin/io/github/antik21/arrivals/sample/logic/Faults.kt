package io.github.antik21.arrivals.sample.logic

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.io.IOException

/** Where a failure nothing expected ends up. The app carries on, so it must not vanish silently. */
object Faults {
    @Volatile var sink: (Throwable) -> Unit = { it.printStackTrace() }

    fun report(error: Throwable) = sink(error)
}

// An Error is not survived: with its loops dead the app would only look alive, and what is stored is safe.
val faultHandler =
    CoroutineExceptionHandler { _, error ->
        if (error is Error) {
            val thread = Thread.currentThread()
            thread.uncaughtExceptionHandler?.uncaughtException(thread, error)
        } else {
            Faults.report(error)
        }
    }

/** A timeout from inside what was asked is its failure; only our own cancellation is thrown on. */
suspend fun rethrowOurCancellation(e: Exception) {
    if (e is CancellationException) currentCoroutineContext().ensureActive()
}

/** What [Faults] does in the app. A release log names the failure and the place, never a message. */
fun faultSink(
    debug: Boolean,
    log: (String, Throwable?) -> Unit,
): (Throwable) -> Unit =
    {
        if (debug) {
            log("Unexpected failure", it)
        } else {
            log("Unexpected ${it.javaClass.name}\n${it.stackTrace.joinToString("\n")}", null)
        }
    }

/**
 * Null when [ask] failed. An [IOException] is the network or the disk doing what they do; anything else is reported.
 * An [Error] is not caught.
 */
suspend fun <T : Any> answerOrNull(ask: suspend () -> T): T? =
    try {
        ask()
    } catch (_: IOException) {
        null
    } catch (e: Exception) {
        rethrowOurCancellation(e)
        Faults.report(e)
        null
    }

/** For what is computed on the way to the screen: a page that cannot be built says so. */
fun <T> orElse(
    failed: T,
    compute: () -> T,
): T =
    try {
        compute()
    } catch (e: Exception) {
        Faults.report(e)
        failed
    }
