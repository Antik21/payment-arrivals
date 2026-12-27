package io.github.antik21.arrivals.sample

import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.RGBLuminanceSource
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeReader
import io.github.antik21.arrivals.sample.designsystem.QrMatrix
import io.github.antik21.arrivals.sample.designsystem.forEachDarkSquare
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull

private const val CAPACITY = 2331

class QrMatrixTest {
    private val uri =
        "solana:7xKXtg2CW87d97TXJSDpbD5jBkheTqA83TZRuJosgAsU?amount=12.5" +
            "&spl-token=4zMMC9srt5Ri5X14GAgXhaHii3GnPAEERYPJgZJDncDU" +
            "&reference=82ZJ7nbGpixjeDCmEhUcmwXYfvurzAgGdtSMuHnUgyny&label=Sample%20shop"

    @Test
    fun whatTheCardPaintsDecodesToTheSameText() {
        listOf(560, 737, 1080).forEach { side -> assertEquals(uri, decode(uri, side)) }
    }

    /** Nothing limits label, message and memo, so the longest URI is whatever still fits in a code. */
    @Test
    fun theLongestUriThatFitsDecodes() {
        val longest = uri + "&memo=" + "m".repeat(CAPACITY - uri.length - "&memo=".length)

        assertEquals(longest, decode(longest, 560))
        assertNull(QrMatrix.of(longest + "m"))
    }

    /** Paints as the card does: white, then the dark squares. */
    private fun decode(
        content: String,
        side: Int,
    ): String {
        val matrix = assertNotNull(QrMatrix.of(content))
        val pixels = IntArray(side * side) { 0xFFFFFFFF.toInt() }
        matrix.forEachDarkSquare(side) { left, top, cell ->
            for (y in top until top + cell) pixels.fill(0xFF000000.toInt(), y * side + left, y * side + left + cell)
        }
        val bitmap = BinaryBitmap(HybridBinarizer(RGBLuminanceSource(side, side, pixels)))
        return QRCodeReader().decode(bitmap, mapOf(DecodeHintType.PURE_BARCODE to true)).text
    }

    @Test
    fun quietZoneIsFourLightModules() {
        val matrix = assertNotNull(QrMatrix.of(uri))
        for (margin in 0 until 4) {
            for (i in 0 until matrix.size) {
                val far = matrix.size - 1 - margin
                assertFalse(matrix.isDark(i, margin) || matrix.isDark(i, far))
                assertFalse(matrix.isDark(margin, i) || matrix.isDark(far, i))
            }
        }
        assertEquals(true, matrix.isDark(4, 4))
    }

    @Test
    fun nothingToShowIsNull() {
        assertNull(QrMatrix.of(""))
        assertNull(QrMatrix.of("a".repeat(5000)))
    }
}
