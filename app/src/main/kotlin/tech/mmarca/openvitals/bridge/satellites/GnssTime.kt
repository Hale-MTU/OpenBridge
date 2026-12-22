package tech.mmarca.openvitals.bridge.satellites

import java.time.Instant

/** GPS time (seconds since 1980-01-06, without leap seconds) from and to UTC, and the satellite systems. */
internal object GnssTime {
    const val GPS_EPOCH_UNIX = 315_964_800L
    const val WEEK = 604_800L

    /** When each leap second since the GPS epoch took effect, Unix seconds. */
    private val LEAPS = longArrayOf(
        362_793_600, 394_329_600, 425_865_600, 489_024_000, 567_993_600, 631_152_000, 662_688_000,
        709_948_800, 741_484_800, 773_020_800, 820_454_400, 867_715_200, 915_148_800, 1_136_073_600,
        1_230_768_000, 1_341_100_800, 1_435_708_800, 1_483_228_800,
    )

    fun gps(unix: Long): Long = unix - GPS_EPOCH_UNIX + LEAPS.count { unix >= it }

    fun gps(at: Instant): Long = gps(at.epochSecond)

    fun unix(gps: Long): Long {
        var unix = gps + GPS_EPOCH_UNIX
        repeat(4) { unix = gps + GPS_EPOCH_UNIX - LEAPS.count { unix >= it } }
        return unix
    }
}

/** The satellite systems a RINEX navigation file names by their letter. */
internal enum class GnssSystem(val code: Char) {
    GPS('G'), GLONASS('R'), GALILEO('E'), BEIDOU('C'), QZSS('J');

    companion object {
        fun of(code: Char): GnssSystem? = entries.firstOrNull { it.code == code }
    }
}
