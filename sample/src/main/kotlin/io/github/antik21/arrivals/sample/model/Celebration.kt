package io.github.antik21.arrivals.sample.model

/**
 * Whether an arrival is worth celebrating: only when the order turns final after the user has watched it
 * wait, and only once. It is kept only while
 * the screen is, so a result already seen elsewhere is never celebrated afterwards.
 */
data class Celebration(
    val sawPending: Boolean = false,
    val played: Boolean = false,
) {
    fun after(status: OrderStatusUi): Step =
        when {
            status == OrderStatusUi.Paid(finalized = true) -> {
                val play = sawPending && !played
                Step(copy(played = played || play), play)
            }

            status.isWaiting() -> {
                Step(copy(sawPending = true), play = false)
            }

            // Unknown is no evidence: a reopened order reads so before its final state loads.
            else -> {
                Step(this, play = false)
            }
        }

    data class Step(
        val memory: Celebration,
        val play: Boolean,
    )
}
