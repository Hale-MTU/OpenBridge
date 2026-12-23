package tech.mmarca.openvitals.bridge.satellites

import java.io.ByteArrayOutputStream
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.temporal.ChronoUnit
import kotlin.math.abs
import kotlin.math.floor

/**
 * A watch's assistance data from public broadcast ephemerides: for GPS, GLONASS, BeiDou and
 * Galileo, each healthy satellite's ephemeris nearest now as an RTCM 3 message (1019, 1020, 1042,
 * 1046), and the GPS ionosphere (4056) where the files give it. The file a Huawei watch asks for as
 * HW_AGNSS_RTCM_33. Ported from weinav-forge's public-data path (AGPL-3.0), which matches the files
 * Huawei Health makes; checked for freshness ([validateFresh]) and, satellite by satellite, against
 * the broadcasts before ([CurrentOrbitsCheck]) before it is used.
 */
internal object Agnss {
    private const val WEEK = 604_800.0
    private const val HALF_WEEK = 302_400.0
    private const val DAY = 86_400.0
    private const val MOSCOW_HOURS = 3L

    private val SLOTS = linkedMapOf(GnssSystem.GPS to 32, GnssSystem.GLONASS to 24, GnssSystem.BEIDOU to 63, GnssSystem.GALILEO to 36)

    /** The oldest an ephemeris may be, by message: GLONASS's are broadcast each half hour, BeiDou's each hour. */
    private fun ageLimit(number: Int): Double = when (number) {
        1020 -> 1_800.0
        1042 -> 5_400.0
        1046 -> 14_400.0
        else -> 7_200.0
    }

    /** A system whose stale ephemerides are left out rather than failing the build. */
    private fun omits(system: GnssSystem): Boolean = system == GnssSystem.GLONASS || system == GnssSystem.BEIDOU

    /**
     * The assistance file for [now], and a note per system left short; throws where a system has no
     * fresh healthy ephemeris, or where too many satellites do not agree with their broadcast before.
     */
    fun build(broadcast: Broadcast, now: Instant): Pair<ByteArray, List<String>> {
        val out = ByteArrayOutputStream()
        val notes = ArrayList<String>()
        val gpsNow = GnssTime.gps(now).toDouble()
        var outOfPlace = 0
        for ((system, slots) in SLOTS) {
            var kept = 0
            var stale = 0
            var alone = 0
            var moved = 0
            for (svid in 1..slots) {
                val navigation = broadcast.nearestToe(system, svid, gpsNow)?.takeIf { it.healthy } ?: continue
                val age = gpsNow - navigation.toe()
                if (omits(system) && abs(age) > ageLimit(number(system))) {
                    stale++
                    continue
                }
                when (CurrentOrbitsCheck.standing(broadcast, navigation)) {
                    CurrentOrbitsCheck.Standing.AGREES -> {
                        out.write(Rtcm.frame(fromNavigation(navigation).encode()))
                        kept++
                    }
                    CurrentOrbitsCheck.Standing.NONE_BEFORE -> alone++
                    CurrentOrbitsCheck.Standing.OUT_OF_PLACE -> moved++
                }
            }
            if (stale > 0) notes += "${system.name}: $stale stale ephemerides left out"
            if (alone > 0) notes += "${system.name}: $alone left out with no broadcast before to be checked against"
            if (moved > 0) notes += "${system.name}: $moved left out, not where the broadcast before puts it"
            outOfPlace += moved
            // A system whose satellites were all left out is skipped; one with no ephemeris at all fails the build.
            if (kept == 0 && stale + alone + moved > 0) continue
            require(kept > 0) { "no fresh healthy ${system.name} broadcast ephemerides" }
        }
        require(outOfPlace <= CurrentOrbitsCheck.MAX_OUT_OF_PLACE) { "$outOfPlace satellites are not where their broadcasts before put them" }
        val klobuchar = broadcast.klobuchar
        if (klobuchar != null) out.write(Rtcm.frame(ionosphere(klobuchar).encode())) else notes += "GPS ionosphere absent"
        return out.toByteArray() to notes
    }

    private fun number(system: GnssSystem): Int = when (system) {
        GnssSystem.GPS -> 1019
        GnssSystem.GLONASS -> 1020
        GnssSystem.BEIDOU -> 1042
        GnssSystem.GALILEO -> 1046
        GnssSystem.QZSS -> error("QZSS RTCM is not part of this format")
    }

    fun fromNavigation(navigation: Navigation): RtcmMessage {
        val v = navigation.semicircleFields()
        val number = number(navigation.system)
        v["prn"] = navigation.svid.toDouble()
        v["toc"] = navigation.systemEpoch.mod(WEEK)
        when (navigation.system) {
            GnssSystem.GPS -> {
                v["week"] = floor(navigation.toe() / WEEK).mod(1024.0)
                v["code_l2"] = 1.0
                v["ura"] = 0.0
                v["health"] = navigation.get("sv_health")
                v["fit"] = if ((navigation.values["fit_interval"] ?: 0.0) > 4.0) 1.0 else 0.0
            }
            GnssSystem.GALILEO -> {
                val health = navigation.get("sv_health").toInt()
                v["week"] = (floor(navigation.toe() / WEEK) - 1024.0).mod(4096.0)
                v["sisa"] = sisa(navigation.get("sisa"))
                v["bgd_e5b"] = 0.0
                v["e5b_health"] = ((health shr 7) and 3).toDouble()
                v["e5b_valid"] = ((health shr 6) and 1).toDouble()
                v["e1b_health"] = ((health shr 1) and 3).toDouble()
                v["e1b_valid"] = (health and 1).toDouble()
            }
            GnssSystem.BEIDOU -> {
                v["week"] = floor((navigation.toe() - 14.0) / WEEK) - 1356.0
                v["urai"] = ura(navigation.get("sv_accuracy"))
                v["aode"] = navigation.get("aode").mod(32.0)
                v["aodc"] = navigation.get("aodc").mod(32.0)
                v["tgd2"] = 0.0
                v["health"] = navigation.get("sath1")
            }
            GnssSystem.GLONASS -> {
                val moscow = Instant.ofEpochSecond(GnssTime.unix(navigation.epoch.toLong())).plus(MOSCOW_HOURS, ChronoUnit.HOURS).atZone(ZoneOffset.UTC)
                val baseYear = 1996 + Math.floorDiv(moscow.year - 1996, 4) * 4
                val nt = ChronoUnit.DAYS.between(LocalDate.of(baseYear, 1, 1), moscow.toLocalDate()) + 1
                val health = navigation.get("health")
                v["slot"] = navigation.svid.toDouble()
                v["alm_health"] = 0.0
                v["alm_health_avail"] = 0.0
                v["p1"] = 1.0
                v["tk"] = 0.0
                v["bn_msb"] = health
                v["p2"] = 1.0
                v["tb"] = moscow.toLocalTime().toSecondOfDay().toDouble()
                v["p3"] = 1.0
                v["p"] = 0.0
                v["ln3"] = health
                v["tau_n"] = -navigation.get("minus_tau_n")
                v["dtau_n"] = navigation.values["dtau_n"] ?: 0.0
                v["en"] = navigation.get("age")
                v["p4"] = 0.0
                v["ft"] = navigation.values["urai"] ?: 0.0
                v["nt"] = nt.toDouble()
                v["m"] = 1.0
                v["add_avail"] = 1.0
                v["na"] = maxOf(nt - 1, 1).toDouble()
                v["tau_c"] = 0.0
                v["n4"] = ((baseYear - 1996) / 4 + 1).toDouble()
                v["tau_gps"] = 0.0
                v["ln5"] = health
            }
            GnssSystem.QZSS -> error("QZSS RTCM is not part of this format")
        }
        return RtcmMessage(number, v)
    }

    fun ionosphere(klobuchar: Klobuchar): RtcmMessage {
        val values = HashMap<String, Double>()
        values["tag"] = 6.0
        klobuchar.alpha.forEachIndexed { i, value -> values["alpha$i"] = value }
        klobuchar.beta.forEachIndexed { i, value -> values["beta$i"] = value }
        return RtcmMessage(4056, values)
    }

    /**
     * Checks [bytes] are fresh at [now]: each frame reads, each GPS, BeiDou and Galileo ephemeris is
     * within its age of now and carries the right week, each GLONASS one within half an hour and of
     * today's Moscow date, and there is at least one GPS ephemeris. Throws on the first that is not.
     */
    fun validateFresh(bytes: ByteArray, now: Instant) {
        val gpsNow = GnssTime.gps(now).toDouble()
        val moscow = now.plus(MOSCOW_HOURS, ChronoUnit.HOURS).atZone(ZoneOffset.UTC)
        var gps = 0
        for (payload in Rtcm.payloads(bytes)) {
            val m = RtcmMessage.decode(payload)
            val limit = ageLimit(m.number)
            when (m.number) {
                1019, 1042, 1046 -> {
                    val (offset, modulus, lag) = when (m.number) {
                        1019 -> Triple(0.0, 1024.0, 0.0)
                        1046 -> Triple(1024.0, 4096.0, 0.0)
                        else -> Triple(1356.0, 8192.0, 14.0)
                    }
                    val systemNow = gpsNow - lag
                    val toe = m.values.getValue("toe")
                    val dt = (toe - systemNow.mod(WEEK) + HALF_WEEK).mod(WEEK) - HALF_WEEK
                    require(abs(dt) <= limit) { "stale AGNSS message ${m.number}" }
                    val week = floor((systemNow + dt) / WEEK) - offset
                    val difference = (m.values.getValue("week") - week + modulus / 2).mod(modulus) - modulus / 2
                    require(difference == 0.0) { "stale AGNSS week in message ${m.number}" }
                    if (m.number == 1019) gps++
                }
                1020 -> {
                    val tb = m.values.getValue("tb")
                    require(tb <= 95.0 * 900.0) { "GLONASS t_b beyond slot 95" }
                    val dt = (tb - moscow.toLocalTime().toSecondOfDay() + DAY / 2).mod(DAY) - DAY / 2
                    require(abs(dt) <= limit) { "stale AGNSS message 1020" }
                    val date = moscow.plusSeconds(dt.toLong()).toLocalDate()
                    val base = LocalDate.of(1996 + 4 * (m.values.getValue("n4").toInt() - 1), 1, 1)
                    require(base.plusDays(m.values.getValue("nt").toLong() - 1) == date) { "stale GLONASS RTCM day" }
                }
            }
        }
        require(gps > 0) { "no GPS ephemeris (1019) in AGNSS" }
    }

    /** RTCM's URA index for a GPS-style accuracy in metres (BeiDou's), 15 for none. */
    private fun ura(value: Double): Double {
        val nominal = doubleArrayOf(2.4, 3.4, 4.85, 6.85, 9.65, 13.65, 24.0, 48.0, 96.0, 192.0, 384.0, 768.0, 1536.0, 3072.0, 6144.0)
        val rtcm = doubleArrayOf(2.0, 2.8, 4.0, 5.7, 8.0, 11.3, 16.0, 32.0, 64.0, 128.0, 256.0, 512.0, 1024.0, 2048.0, 4096.0)
        if (value < 0) return 15.0
        val index = nominal.indexOfFirst { abs(it - value) < 0.05 }.takeIf { it >= 0 }
            ?: rtcm.indexOfFirst { abs(it - value) < 0.05 }.takeIf { it >= 0 }
            ?: nominal.indexOfFirst { value <= it }.takeIf { it >= 0 }
            ?: 15
        return index.toDouble()
    }

    /** Galileo's SISA index for an accuracy in metres, 255 for none. */
    private fun sisa(v: Double): Double = when {
        v < 0 -> 255.0
        v <= 0.49 -> halfAway(v / 0.01)
        v <= 0.98 -> 50.0 + halfAway((v - 0.5) / 0.02)
        v <= 1.96 -> 75.0 + halfAway((v - 1.0) / 0.04)
        v <= 6.0 -> 100.0 + halfAway((v - 2.0) / 0.16)
        else -> 255.0
    }

    /** Rounds halves away from zero, as the reference does here (the encoder itself rounds them to even). */
    private fun halfAway(x: Double): Double = if (x >= 0) floor(x + 0.5) else -floor(-x + 0.5)
}
