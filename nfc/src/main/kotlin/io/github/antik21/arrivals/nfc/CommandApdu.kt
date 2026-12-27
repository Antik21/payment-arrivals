package io.github.antik21.arrivals.nfc

/** A short-form ISO 7816-4 command. [expected] is Le, where the byte 0 stands for 256. */
internal class CommandApdu private constructor(
    val cla: Int,
    val ins: Int,
    val p1: Int,
    val p2: Int,
    val data: ByteArray,
    val expected: Int?,
) {
    companion object {
        private const val HEADER = 4

        /** Null for a truncated, inconsistent or extended-length command. */
        fun parse(bytes: ByteArray): CommandApdu? {
            if (bytes.size < HEADER) return null
            var data = ByteArray(0)
            var le: Int? = null
            if (bytes.size == HEADER + 1) {
                le = bytes.unsigned(HEADER)
            } else if (bytes.size > HEADER + 1) {
                val lc = bytes.unsigned(HEADER)
                val end = HEADER + 1 + lc
                if (lc == 0 || bytes.size !in end..end + 1) return null
                data = bytes.copyOfRange(HEADER + 1, end)
                if (bytes.size > end) le = bytes.unsigned(end)
            }
            return CommandApdu(
                cla = bytes.unsigned(0),
                ins = bytes.unsigned(1),
                p1 = bytes.unsigned(2),
                p2 = bytes.unsigned(3),
                data = data,
                expected = le?.let { if (it == 0) 256 else it },
            )
        }

        private fun ByteArray.unsigned(index: Int): Int = this[index].toInt() and 0xFF
    }
}
