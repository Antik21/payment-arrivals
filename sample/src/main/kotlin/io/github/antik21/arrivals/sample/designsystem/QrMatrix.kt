package io.github.antik21.arrivals.sample.designsystem

import com.google.zxing.WriterException
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import com.google.zxing.qrcode.encoder.Encoder

private const val QUIET_ZONE = 4

/** A square of modules, the quiet zone included. */
class QrMatrix private constructor(
    val size: Int,
    private val dark: BooleanArray,
) {
    fun isDark(
        x: Int,
        y: Int,
    ): Boolean = dark[y * size + x]

    companion object {
        /** Null when [content] is empty or does not fit in a QR code. */
        fun of(content: String): QrMatrix? {
            if (content.isEmpty()) return null
            val modules =
                try {
                    Encoder.encode(content, ErrorCorrectionLevel.M).matrix
                } catch (_: WriterException) {
                    return null
                }
            val size = modules.width + 2 * QUIET_ZONE
            val dark = BooleanArray(size * size)
            for (y in 0 until modules.height) {
                for (x in 0 until modules.width) {
                    dark[(y + QUIET_ZONE) * size + x + QUIET_ZONE] = modules.get(x, y).toInt() == 1
                }
            }
            return QrMatrix(size, dark)
        }
    }
}

/**
 * The squares to paint black on a white square of [side] pixels: whole pixels per module, since
 * fractional ones leave seams that hurt scanning. The quiet zone is what stays white around them.
 */
inline fun QrMatrix.forEachDarkSquare(
    side: Int,
    paint: (left: Int, top: Int, cell: Int) -> Unit,
) {
    val cell = side / size
    val origin = (side - cell * size) / 2
    for (y in 0 until size) {
        for (x in 0 until size) {
            if (isDark(x, y)) paint(origin + x * cell, origin + y * cell, cell)
        }
    }
}
