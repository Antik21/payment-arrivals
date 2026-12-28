package io.github.antik21.arrivals.sample.designsystem

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import io.github.antik21.arrivals.sample.R

/** How large a code may be here and still be seen whole. */
val LocalCodeLimit = compositionLocalOf { Dp.Infinity }

@Composable
fun QrCard(
    content: String,
    description: String,
    modifier: Modifier = Modifier,
) {
    val matrix = remember(content) { QrMatrix.of(content) }
    if (matrix == null) {
        IssueNotice(stringResource(R.string.qr_failed_title), stringResource(R.string.qr_failed_message), modifier)
        return
    }
    Canvas(
        modifier
            .widthIn(max = minOf(Arrivals.sizes.qrMax, LocalCodeLimit.current))
            .aspectRatio(1f)
            .background(QrBackground, MaterialTheme.shapes.medium)
            .semantics {
                contentDescription = description
                role = Role.Image
            },
    ) {
        matrix.forEachDarkSquare(size.minDimension.toInt()) { left, top, cell ->
            drawRect(QrModule, Offset(left.toFloat(), top.toFloat()), Size(cell.toFloat(), cell.toFloat()))
        }
    }
}
