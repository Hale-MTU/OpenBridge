package tech.mmarca.openvitals.bridge.satellites

import java.io.ByteArrayOutputStream
import kotlin.math.abs
import kotlin.math.round

/** An RTCM 3 message: its number and its fields' values, in their units. */
internal class RtcmMessage(val number: Int, val values: Map<String, Double>) {

    /** The message's payload: the number, then each field of [RtcmFields] in its width, padded to a byte. */
    fun encode(): ByteArray {
        val fields = RtcmFields.of(number) ?: error("unsupported RTCM message $number")
        val writer = BitWriter()
        writer.unsigned(12, number.toLong())
        for (field in fields) {
            val value = values[field.name] ?: error("missing RTCM field ${field.name}")
            val raw = roundHalfEven(value / field.scale + field.bias)
            require(raw.isFinite() && abs(raw) <= MAX_EXACT) { "invalid RTCM value for ${field.name}" }
            when (field.kind) {
                RtcmFields.Kind.U -> {
                    require(raw >= 0) { "negative unsigned RTCM field ${field.name}" }
                    writer.unsigned(field.width, raw.toLong())
                }
                RtcmFields.Kind.S -> writer.signed(field.width, raw.toLong())
                RtcmFields.Kind.M -> writer.signMagnitude(field.width, raw.toLong())
            }
        }
        return writer.finish()
    }

    companion object {
        private const val MAX_EXACT = 9_007_199_254_740_992.0

        fun decode(payload: ByteArray): RtcmMessage {
            val reader = BitReader(payload)
            val number = reader.unsigned(12).toInt()
            val fields = RtcmFields.of(number) ?: error("unsupported RTCM message $number")
            val values = LinkedHashMap<String, Double>()
            for (field in fields) {
                val raw = when (field.kind) {
                    RtcmFields.Kind.U -> reader.unsigned(field.width).toDouble()
                    RtcmFields.Kind.S -> reader.signed(field.width).toDouble()
                    RtcmFields.Kind.M -> reader.signMagnitude(field.width).toDouble()
                }
                values[field.name] = (raw - field.bias) * field.scale
            }
            require(reader.remaining < 8) { "extra RTCM payload bytes" }
            if (reader.remaining > 0) require(reader.unsigned(reader.remaining) == 0L) { "nonzero RTCM padding" }
            return RtcmMessage(number, values)
        }

        /** Rounds halves to even, as the reference encoder does. */
        private fun roundHalfEven(value: Double): Double = round(value)
    }
}

/** RTCM 3 framing: a preamble, the length, the payload and a CRC-24Q. */
internal object Rtcm {
    fun frame(payload: ByteArray): ByteArray {
        require(payload.isNotEmpty() && payload.size < 1024) { "invalid RTCM payload length" }
        val head = byteArrayOf(0xD3.toByte(), (payload.size shr 8).toByte(), payload.size.toByte()) + payload
        val crc = crc24q(head)
        return head + byteArrayOf((crc shr 16).toByte(), (crc shr 8).toByte(), crc.toByte())
    }

    /** Each frame's payload in [bytes]; throws on a frame that does not read or whose CRC is wrong. */
    fun payloads(bytes: ByteArray): List<ByteArray> {
        val payloads = ArrayList<ByteArray>()
        var offset = 0
        while (offset < bytes.size) {
            require(offset + 3 <= bytes.size) { "truncated RTCM header" }
            require(bytes[offset] == 0xD3.toByte() && bytes[offset + 1].toInt() and 0xFC == 0) { "invalid RTCM header at byte $offset" }
            val length = (bytes[offset + 1].toInt() and 0xFF) * 256 + (bytes[offset + 2].toInt() and 0xFF)
            require(length >= 2) { "empty RTCM payload" }
            require(offset + length + 6 <= bytes.size) { "truncated RTCM frame" }
            val crc = ((bytes[offset + length + 3].toInt() and 0xFF) shl 16) or
                ((bytes[offset + length + 4].toInt() and 0xFF) shl 8) or (bytes[offset + length + 5].toInt() and 0xFF)
            require(crc24q(bytes.copyOfRange(offset, offset + length + 3)) == crc) { "RTCM CRC mismatch at byte $offset" }
            payloads += bytes.copyOfRange(offset + 3, offset + 3 + length)
            offset += length + 6
        }
        require(payloads.isNotEmpty()) { "empty RTCM stream" }
        return payloads
    }

    fun crc24q(bytes: ByteArray): Int {
        var crc = 0
        for (byte in bytes) {
            crc = crc xor ((byte.toInt() and 0xFF) shl 16)
            repeat(8) {
                crc = crc shl 1
                if (crc and 0x100_0000 != 0) crc = crc xor 0x186_4CFB
            }
        }
        return crc and 0xFF_FFFF
    }
}

internal class BitWriter {
    private val bytes = ByteArrayOutputStream()
    private var current = 0
    private var bits = 0

    fun unsigned(width: Int, value: Long) {
        require(width in 1..63) { "invalid bit width $width" }
        require(value >= 0 && value < (1L shl width)) { "unsigned value $value exceeds $width bits" }
        for (shift in width - 1 downTo 0) bit(((value shr shift) and 1L).toInt())
    }

    fun signed(width: Int, value: Long) {
        require(width in 1..63) { "invalid bit width $width" }
        val limit = 1L shl (width - 1)
        require(value >= -limit && value < limit) { "signed value $value exceeds $width bits" }
        unsigned(width, if (value < 0) value + (1L shl width) else value)
    }

    fun signMagnitude(width: Int, value: Long) {
        require(width in 2..63) { "invalid signed magnitude width" }
        val magnitude = abs(value)
        require(magnitude < (1L shl (width - 1))) { "sign-magnitude value $value exceeds $width bits" }
        unsigned(1, if (value < 0) 1 else 0)
        unsigned(width - 1, magnitude)
    }

    private fun bit(bit: Int) {
        current = (current shl 1) or bit
        bits++
        if (bits == 8) {
            bytes.write(current)
            current = 0
            bits = 0
        }
    }

    fun finish(): ByteArray {
        if (bits > 0) {
            bytes.write(current shl (8 - bits))
            current = 0
            bits = 0
        }
        return bytes.toByteArray()
    }
}

internal class BitReader(private val bytes: ByteArray) {
    private var position = 0
    val remaining: Int get() = bytes.size * 8 - position

    fun unsigned(width: Int): Long {
        require(width in 1..63) { "invalid bit width $width" }
        require(remaining >= width) { "short bit field at bit $position" }
        var value = 0L
        repeat(width) {
            value = (value shl 1) or ((bytes[position / 8].toInt() shr (7 - position % 8)) and 1).toLong()
            position++
        }
        return value
    }

    fun signed(width: Int): Long {
        val value = unsigned(width)
        return if (value and (1L shl (width - 1)) != 0L) value - (1L shl width) else value
    }

    fun signMagnitude(width: Int): Long {
        require(width in 2..63) { "invalid signed magnitude width" }
        val negative = unsigned(1) != 0L
        val magnitude = unsigned(width - 1)
        return if (negative) -magnitude else magnitude
    }
}
