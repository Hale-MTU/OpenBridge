package tech.mmarca.openvitals.bridge.satellites

import java.io.ByteArrayOutputStream

/**
 * Reads a file written by Unix `compress` (`.Z`): LZW with codes of 9 bits growing to the header's
 * most, read least significant bit first. The writer packs codes in groups of eight, so when the
 * code width grows, or the table is cleared, the rest of the current group is padding.
 */
internal object UnixCompress {
    private const val MAGIC_0 = 0x1F
    private const val MAGIC_1 = 0x9D
    private const val BLOCK_MODE = 0x80
    private const val CLEAR = 256
    private const val INIT_BITS = 9
    private const val GROUP = 8

    fun isCompressed(bytes: ByteArray): Boolean =
        bytes.size >= 3 && (bytes[0].toInt() and 0xFF) == MAGIC_0 && (bytes[1].toInt() and 0xFF) == MAGIC_1

    fun decompress(bytes: ByteArray, maxSize: Int = Int.MAX_VALUE): ByteArray {
        require(isCompressed(bytes)) { "not a compress file" }
        val flags = bytes[2].toInt() and 0xFF
        val maxBits = flags and 0x1F
        require(maxBits in INIT_BITS..16) { "unsupported code width $maxBits" }
        val block = flags and BLOCK_MODE != 0
        val tableSize = 1 shl maxBits
        val prefix = IntArray(tableSize)
        val suffix = ByteArray(tableSize).also { for (i in 0 until 256) it[i] = i.toByte() }
        val stack = ByteArray(tableSize)
        val out = ByteArrayOutputStream(bytes.size * 4)

        val totalBits = (bytes.size - 3).toLong() * 8
        var bitPos = 0L
        var nBits = INIT_BITS
        var maxCode = (1 shl nBits) - 1
        var freeEnt = if (block) CLEAR + 1 else CLEAR
        var codesInGroup = 0
        var oldCode = -1
        var finChar = 0

        fun skipToGroupEnd() {
            val rest = codesInGroup % GROUP
            if (rest != 0) bitPos += (GROUP - rest).toLong() * nBits
            codesInGroup = 0
        }

        fun read(): Int? {
            if (bitPos + nBits > totalBits) return null
            var code = 0
            for (i in 0 until nBits) {
                val at = bitPos + i
                val bit = (bytes[3 + (at / 8).toInt()].toInt() shr (at % 8).toInt()) and 1
                code = code or (bit shl i)
            }
            bitPos += nBits
            codesInGroup++
            return code
        }

        while (true) {
            if (freeEnt > maxCode && nBits < maxBits) {
                skipToGroupEnd()
                nBits++
                maxCode = (1 shl nBits) - 1
            }
            val code = read() ?: break
            if (oldCode == -1) {
                require(code < 256) { "a first code that is not a byte" }
                finChar = code
                out.write(code)
                oldCode = code
                continue
            }
            if (block && code == CLEAR) {
                skipToGroupEnd()
                nBits = INIT_BITS
                maxCode = (1 shl nBits) - 1
                freeEnt = CLEAR + 1
                oldCode = -1
                continue
            }
            var current = code
            var top = 0
            if (current >= freeEnt) {
                require(current == freeEnt) { "a code beyond the table" }
                stack[top++] = finChar.toByte()
                current = oldCode
            }
            while (current >= 256) {
                stack[top++] = suffix[current]
                current = prefix[current]
            }
            finChar = current
            stack[top++] = current.toByte()
            while (top > 0) out.write(stack[--top].toInt())
            require(out.size() <= maxSize) { "decompressed beyond the limit" }
            if (freeEnt < tableSize) {
                prefix[freeEnt] = oldCode
                suffix[freeEnt] = finChar.toByte()
                freeEnt++
            }
            oldCode = code
        }
        return out.toByteArray()
    }
}
