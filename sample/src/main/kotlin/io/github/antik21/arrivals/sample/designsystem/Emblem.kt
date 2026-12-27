@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package io.github.antik21.arrivals.sample.designsystem

import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.CircularWavyProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.toPath
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Matrix
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.Dp
import androidx.graphics.shapes.CornerRounding
import androidx.graphics.shapes.Morph
import androidx.graphics.shapes.RoundedPolygon

private const val MARK_SHARE = 0.68f
private const val MAX_OVERSHOOT = 1.08f
private const val ICON_SHARE = 0.44f
private const val INNER_ICON_SHARE = 0.36f

/** A thick check mark as a polygon in the unit square, so that a Material shape can morph into it. */
private val CheckMark =
    RoundedPolygon(
        vertices =
            floatArrayOf(
                0.04f,
                0.52f,
                0.20f,
                0.36f,
                0.38f,
                0.54f,
                0.80f,
                0.12f,
                0.96f,
                0.28f,
                0.38f,
                0.86f,
            ),
        rounding = CornerRounding(0.06f),
        centerX = 0.5f,
        centerY = 0.5f,
    )

/** A cookie that becomes a check mark as [arrival] advances. */
@Composable
internal fun ArrivalEmblem(
    arrival: Arrival,
    size: Dp,
    container: Color,
    mark: Color,
) {
    val morph = remember { Morph(MaterialShapes.Cookie9Sided, CheckMark) }
    Box(
        Modifier
            .size(size)
            .background(container, CircleShape)
            .drawWithCache {
                val path = Path()
                val side = this.size.minDimension * MARK_SHARE
                val inset = (this.size.minDimension - side) / 2
                onDrawBehind {
                    path.rewind()
                    morph.toPath(progress = arrival.progress().coerceIn(0f, MAX_OVERSHOOT), path = path)
                    path.transform(Matrix().apply { scale(side, side) })
                    translate(inset, inset) { drawPath(path, mark) }
                }
            },
    )
}

/** Waiting for someone else: shapes that keep turning into one another, with the state's icon on top. */
@Composable
internal fun WaitingEmblem(
    @DrawableRes icon: Int,
    size: Dp,
    shape: Color,
    content: Color,
) {
    Box(Modifier.size(size), contentAlignment = Alignment.Center) {
        LoadingIndicator(Modifier.fillMaxSize(), color = shape)
        Icon(painterResource(icon), null, Modifier.size(size * INNER_ICON_SHARE), tint = content)
    }
}

/** Arrived but not settled: a wave runs around the mark until the network is done. */
@Composable
internal fun SettlingEmblem(
    @DrawableRes icon: Int,
    size: Dp,
    content: Color,
    track: Color,
) {
    Box(Modifier.size(size), contentAlignment = Alignment.Center) {
        CircularWavyProgressIndicator(Modifier.fillMaxSize(), color = content, trackColor = track)
        Icon(painterResource(icon), null, Modifier.size(size * ICON_SHARE), tint = content)
    }
}

/** A state that is not moving. A dashed ring marks what could not be verified. */
@Composable
internal fun StillEmblem(
    @DrawableRes icon: Int,
    size: Dp,
    container: Color,
    content: Color,
    dashed: Boolean,
) {
    val stroke = Arrivals.sizes.stroke
    val dash = Arrivals.spacing.s
    Box(
        Modifier
            .size(size)
            .background(container, CircleShape)
            .drawBehind {
                if (dashed) {
                    val effect = PathEffect.dashPathEffect(floatArrayOf(dash.toPx(), dash.toPx()))
                    drawCircle(content, style = Stroke(stroke.toPx() * 3, pathEffect = effect))
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        Icon(painterResource(icon), null, Modifier.size(size * ICON_SHARE), tint = content)
    }
}
