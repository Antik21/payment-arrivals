package io.github.antik21.arrivals.sample.ui.history

import io.github.antik21.arrivals.sample.model.CheckUi
import io.github.antik21.arrivals.sample.model.OrderRowUi
import io.github.antik21.arrivals.sample.model.OrderStatusUi

/** What the receiver has to do something about, as opposed to what will move on by itself. */
fun OrderRowUi.needsAttention(): Boolean =
    issueCount > 0 ||
        status is OrderStatusUi.PartiallyPaid ||
        (status == OrderStatusUi.Unknown && check != CheckUi.First && check != CheckUi.Rechecking)
