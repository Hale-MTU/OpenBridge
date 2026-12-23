package tech.mmarca.openvitals.bridge.satellites.predicted

import tech.mmarca.openvitals.bridge.satellites.Broadcast
import tech.mmarca.openvitals.bridge.satellites.GnssSystem
import tech.mmarca.openvitals.bridge.satellites.GnssTime
import tech.mmarca.openvitals.bridge.satellites.Navigation
import kotlin.math.abs

/**
 * The check a set of predicted orbits must pass before a watch is given it: wrong satellite data
 * has broken watches for good. Each file's index and blocks must line up and every record's time
 * match its slot; every orbit must be one a satellite of its system can fly; and each satellite's
 * path must join up from one record to the next: a fault there is the conversion's, and refuses
 * the set whole. In the first slot, each satellite must be where the broadcast orbits OpenBridge
 * downloads from BKG put it now. One that is not may have been moved since Huawei made its file,
 * and is taken out of the set, which is then checked again; more than [MAX_OUT_OF_PLACE] refuse it.
 */
internal object PredictedOrbitsCheck {

    class Refused(reason: String) : IllegalArgumentException(reason)

    /** The files that may be given, any satellite out of place taken out of them, and a line per system on what was checked. */
    class Checked(val files: List<PredictedFile>, val notes: List<String>)

    /**
     * How far, in metres, a satellite may be from where the broadcast puts it now. Huawei's own
     * predictions were up to 42 m off for Galileo on 2026-12-23 (GPS 2.5 m, BeiDou 3.6 m, GLONASS
     * 6.3 m); a fault in the files, a time read in the wrong scale or a field in the wrong unit,
     * is kilometres off.
     */
    const val BROADCAST_LIMIT_METRES = 500.0

    /** How far a satellite's path may jump from one record to the next; the fits join within 3 m. */
    const val JOIN_LIMIT_METRES = 100.0

    /**
     * Satellites that may be taken out as out of place before the set is refused, as with the
     * current orbits: BeiDou's geostationary ones, which Huawei's file holds, are moved every few days.
     */
    const val MAX_OUT_OF_PLACE = 2

    /** Slots a file must hold: 36 make three days, a few may be missing at the far end. */
    const val MIN_SLOTS = 33

    /** Satellites of a system that must be compared with the broadcast; QZSS, with few, has no minimum. */
    const val MIN_COMPARED = 4

    const val ORBIT_RADIUS_MIN = 20_000_000.0
    const val ORBIT_RADIUS_MAX = 46_500_000.0
    private const val GLONASS_RADIUS_MIN = 24_000_000.0
    private const val GLONASS_RADIUS_MAX = 27_000_000.0
    private const val MAX_ECCENTRICITY = 0.1
    private const val HALF_SLOT = SLOT_SECONDS / 2.0
    private const val GLONASS_HALF_STEP = GLONASS_STEP_SECONDS / 2.0
    private const val GLONASS_BROADCAST_REACH = 900.0
    private const val QZSS_UNHEALTHY = 0x20
    private const val BLOCKS_PER_GLONASS_SLOT = (SLOT_SECONDS / GLONASS_STEP_SECONDS).toInt()

    private fun refuse(reason: String): Nothing = throw Refused(reason)

    private fun system(c: Constellation): GnssSystem = when (c) {
        Constellation.GPS -> GnssSystem.GPS
        Constellation.GLONASS -> GnssSystem.GLONASS
        Constellation.BEIDOU -> GnssSystem.BEIDOU
        Constellation.GALILEO -> GnssSystem.GALILEO
        Constellation.QZSS -> GnssSystem.QZSS
    }

    /** Checks [files] for [unixNow]; throws [Refused] with the first fault. */
    fun check(files: List<PredictedFile>, broadcast: Broadcast, unixNow: Long, minSlots: Int = MIN_SLOTS): Checked {
        val outOfPlace = OutOfPlace()
        val notes = pass(files, broadcast, unixNow, minSlots, outOfPlace)
        if (outOfPlace.metres.isEmpty()) return Checked(files, notes)
        val moved = outOfPlace.metres.maxBy { it.value }.let { (satellite, metres) -> "${satellite.first.name} ${satellite.second} is $metres m from where the broadcast puts it" }
        val others = outOfPlace.metres.size - 1
        if (others >= MAX_OUT_OF_PLACE) refuse("$moved, and $others more satellites are out of place")
        val kept = files.map { file -> without(file, outOfPlace.metres.keys) }
        val still = OutOfPlace()
        val keptNotes = try {
            pass(kept, broadcast, unixNow, minSlots, still)
        } catch (left: Refused) {
            refuse("$moved; without it, ${left.message}")
        }
        if (still.metres.isNotEmpty()) refuse("$moved and could not be taken out")
        return Checked(kept, keptNotes + outOfPlace.metres.map { (satellite, metres) -> "${satellite.first.name} ${satellite.second} left out: $metres m from where the broadcast puts it" })
    }

    /** The satellites the broadcast puts elsewhere, each with how many metres away at most. */
    private class OutOfPlace {
        val metres = LinkedHashMap<Pair<Constellation, Int>, Long>()

        fun add(c: Constellation, svid: Int, gap: Double) {
            metres[c to svid] = maxOf(metres[c to svid] ?: 0, gap.toLong())
        }
    }

    /** [file] without the records of [satellites]: in every block those after one move up, as if the seed had not held it. */
    private fun without(file: PredictedFile, satellites: Set<Pair<Constellation, Int>>): PredictedFile {
        val c = Constellation.entries.firstOrNull { PredictedOrbits.fileName(it) == file.name } ?: return file
        val gone = satellites.filter { it.first == c }.map { it.second }
        if (gone.isEmpty()) return file
        val (block, stride) = if (c == Constellation.GLONASS) GLONASS_BLOCK_BYTES to GLONASS_RECORD_BYTES else blockBytes(c) to recordBytes(c)
        // Every record begins with its satellite's number less one.
        val out = file.bytes.copyOf()
        for (at in PredictedOrbits.INDEX_BYTES until out.size step block) {
            val records = at + BLOCK_COUNT_BYTES
            val count = file.bytes[at].toInt() and 0xFF
            val kept = (0 until count).filter { (file.bytes[records + it * stride].toInt() and 0xFF) + 1 !in gone }
            out.fill(0, records, records + count * stride)
            kept.forEachIndexed { i, from -> file.bytes.copyInto(out, records + i * stride, records + from * stride, records + (from + 1) * stride) }
            out[at] = kept.size.toByte()
        }
        return PredictedFile(file.name, out)
    }

    /** One pass over [files]: a line per system, the satellites the broadcast puts elsewhere noted in [outOfPlace]. */
    private fun pass(files: List<PredictedFile>, broadcast: Broadcast, unixNow: Long, minSlots: Int, outOfPlace: OutOfPlace): List<String> {
        if (files.map { it.name } != PredictedOrbits.FILE_NAMES) refuse("files are not the six the watch takes")
        val byName = files.associate { it.name to it.bytes }
        val gpsNow = GnssTime.gps(unixNow)
        val notes = ArrayList<String>()
        for (c in listOf(Constellation.GPS, Constellation.GALILEO, Constellation.BEIDOU, Constellation.QZSS)) {
            notes += checkKepler(c, byName.getValue(PredictedOrbits.fileName(c)), broadcast, gpsNow, minSlots, outOfPlace)
        }
        notes += checkGlonass(byName.getValue(PredictedOrbits.fileName(Constellation.GLONASS)), broadcast, gpsNow, minSlots, outOfPlace)
        checkExtra(byName.getValue(PredictedOrbits.EXTRA_FILE), gpsNow)
        return notes
    }

    /** What a system's check found, satellites with no healthy broadcast orbit to be held against named as such. */
    private fun note(c: Constellation, slots: Int, satellites: Int, compared: Int, unchecked: Int, worst: Double, worstJoin: Double): String =
        "%s: %d slots, up to %d satellites, %d checked against the broadcast (worst %.1f m)%s, joins within %.1f m".format(
            c.name, slots, satellites, compared, worst, if (unchecked > 0) ", $unchecked with no healthy broadcast to check" else "", worstJoin,
        )

    /**
     * Whether a broadcast orbit can be held against a prediction. QZSS sets a health bit for each
     * signal a satellite does not send, which says nothing of its orbit; only the top bit does.
     */
    private fun flying(c: Constellation, n: Navigation): Boolean =
        if (c == Constellation.QZSS) n.get("sv_health").toInt() and QZSS_UNHEALTHY == 0 else n.healthy

    private class Slot(val time: Long, val offset: Int, val size: Int)

    private fun u16(b: ByteArray, at: Int): Long = (b[at].toLong() and 0xFF) or ((b[at + 1].toLong() and 0xFF) shl 8)
    private fun i16(b: ByteArray, at: Int): Long = u16(b, at).toShort().toLong()
    private fun u32(b: ByteArray, at: Int): Long = u16(b, at) or (u16(b, at + 2) shl 16)
    private fun i32(b: ByteArray, at: Int): Long = u32(b, at).toInt().toLong()

    /** The index's slots up to the first blank one, each checked to point at the block it should. */
    private fun slots(name: String, file: ByteArray, size: Int, minSlots: Int): List<Slot> {
        val index = PredictedOrbits.INDEX_BYTES
        if (file.size < index) refuse("$name is shorter than its index")
        val slots = ArrayList<Slot>()
        for (k in 0 until index / INDEX_SLOT_BYTES) {
            val at = k * INDEX_SLOT_BYTES
            val time = u32(file, at)
            if (time == 0L) break
            val slot = Slot(time, u32(file, at + 4).toInt(), u32(file, at + 8).toInt())
            if (slot.size != size || slot.offset != index + k * size) refuse("$name slot $k points at the wrong block")
            if (k > 0 && slot.time - slots.last().time != SLOT_SECONDS) refuse("$name slot $k is not two hours after the one before")
            slots += slot
        }
        if (slots.size < minSlots) refuse("$name has ${slots.size} slots, fewer than $minSlots")
        if (file.size != index + slots.size * size) refuse("$name holds blocks its index does not list")
        return slots
    }

    /** A record's orbit, as the converter wrote it. */
    fun decodeKepler(c: Constellation, b: ByteArray, at: Int): OrbitPositions.Kepler {
        fun angle(raw: Long, scale: Double) = raw.toDouble() * GNSS_PI / scale
        return when (c) {
            Constellation.GPS -> GpsLayout.let { l ->
                OrbitPositions.Kepler(
                    c, (b[at + l.SVID].toInt() and 0xFF) + 1, (u16(b, at + l.TOE) * GPS_TOC_UNIT_SECONDS).toDouble(),
                    u32(b, at + l.SQRT_A) / P2_19, u32(b, at + l.ECCENTRICITY) / P2_33,
                    angle(i32(b, at + l.INCLINATION), P2_31), angle(i32(b, at + l.ASCENDING_NODE), P2_31),
                    angle(i32(b, at + l.PERIGEE), P2_31), angle(i32(b, at + l.MEAN_ANOMALY), P2_31),
                    angle(i16(b, at + l.MEAN_MOTION_DELTA), P2_43), angle(i32(b, at + l.ASCENDING_NODE_RATE), P2_43),
                    angle(i16(b, at + l.INCLINATION_RATE), P2_43),
                    i16(b, at + l.CUC) / P2_29, i16(b, at + l.CUS) / P2_29, i16(b, at + l.CRC) / P2_5,
                    i16(b, at + l.CRS) / P2_5, i16(b, at + l.CIC) / P2_29, i16(b, at + l.CIS) / P2_29,
                )
            }
            Constellation.GALILEO, Constellation.QZSS -> GalileoQzssLayout.let { k ->
                val toe = if (c == Constellation.GALILEO) u32(b, at + k.TOE) * GALILEO_TOE_UNIT_SECONDS else u16(b, at + k.TOE) * GPS_TOC_UNIT_SECONDS
                OrbitPositions.Kepler(
                    c, (b[at + k.SVID].toInt() and 0xFF) + 1, toe.toDouble(),
                    u32(b, at + k.SQRT_A) / P2_19, u32(b, at + k.ECCENTRICITY) / P2_33,
                    angle(i32(b, at + k.INCLINATION), P2_31), angle(i32(b, at + k.ASCENDING_NODE), P2_31),
                    angle(i32(b, at + k.PERIGEE), P2_31), angle(i32(b, at + k.MEAN_ANOMALY), P2_31),
                    angle(i16(b, at + k.MEAN_MOTION_DELTA), P2_43), angle(i32(b, at + k.ASCENDING_NODE_RATE), P2_43),
                    angle(i16(b, at + k.INCLINATION_RATE), P2_43),
                    i16(b, at + k.CUC) / P2_29, i16(b, at + k.CUS) / P2_29, i16(b, at + k.CRC) / P2_5,
                    i16(b, at + k.CRS) / P2_5, i16(b, at + k.CIC) / P2_29, i16(b, at + k.CIS) / P2_29,
                )
            }
            Constellation.BEIDOU -> BeidouLayout.let { l ->
                OrbitPositions.Kepler(
                    c, (b[at + l.SVID].toInt() and 0xFF) + 1, (u32(b, at + l.TOE) * BEIDOU_TOE_UNIT_SECONDS).toDouble(),
                    u32(b, at + l.SQRT_A) / P2_19, u32(b, at + l.ECCENTRICITY) / P2_33,
                    angle(i32(b, at + l.INCLINATION), P2_31), angle(i32(b, at + l.ASCENDING_NODE), P2_31),
                    angle(i32(b, at + l.PERIGEE), P2_31), angle(i32(b, at + l.MEAN_ANOMALY), P2_31),
                    angle(i16(b, at + l.MEAN_MOTION_DELTA), P2_43), angle(i32(b, at + l.ASCENDING_NODE_RATE), P2_43),
                    angle(i16(b, at + l.INCLINATION_RATE), P2_43),
                    i32(b, at + l.CUC) / P2_31, i32(b, at + l.CUS) / P2_31, i32(b, at + l.CRC) / P2_6,
                    i32(b, at + l.CRS) / P2_6, i32(b, at + l.CIC) / P2_31, i32(b, at + l.CIS) / P2_31,
                )
            }
            Constellation.GLONASS -> error("GLONASS records are state vectors")
        }
    }

    /** A broadcast ephemeris as the same orbit elements, its reference time in seconds of its system's week. */
    fun broadcastKepler(c: Constellation, n: Navigation): OrbitPositions.Kepler = OrbitPositions.Kepler(
        c, n.svid, n.get("toe"), n.get("sqrt_a"), n.get("ecc"), n.get("i0"), n.get("omega0"), n.get("omega"), n.get("m0"),
        n.get("delta_n"), n.get("omegadot"), n.get("idot"), n.get("cuc"), n.get("cus"), n.get("crc"), n.get("crs"),
        n.get("cic"), n.get("cis"),
    )

    private fun checkKepler(c: Constellation, file: ByteArray, broadcast: Broadcast, gpsNow: Long, minSlots: Int, outOfPlace: OutOfPlace): String {
        val name = PredictedOrbits.fileName(c)
        val stride = recordBytes(c)
        val slots = slots(name, file, blockBytes(c), minSlots)
        // The slot's time is GPS time; the record's reference time is in its system's (BeiDou's 14 s behind).
        val lag = if (c == Constellation.BEIDOU) BDT_OFFSET_SECONDS else 0
        if (slots.first().time > gpsNow + SLOT_SECONDS + lag) refuse("$name starts after the two hours from now")
        var previous: Map<Int, OrbitPositions.Kepler> = emptyMap()
        var worstJoin = 0.0
        var satellites = 0
        val decoded = slots.map { slot ->
            val count = file[slot.offset].toInt() and 0xFF
            if (count == 0 || count > c.maxSatellites) refuse("$name block at ${slot.time} lists $count satellites")
            val records = (0 until count).map { i -> decodeKepler(c, file, slot.offset + BLOCK_COUNT_BYTES + i * stride) }
            if (records.map { it.svid }.toSet().size != count || records.any { it.svid !in 1..c.maxSatellites }) {
                refuse("$name block at ${slot.time} has a satellite twice or out of range")
            }
            for (k in records) {
                if (k.toe.toLong() != (slot.time - lag) % SECONDS_PER_WEEK) refuse("$name ${k.svid}: its time is not its slot's")
                val r = OrbitPositions.radius(OrbitPositions.kepler(k, 0.0))
                if (k.eccentricity !in 0.0..MAX_ECCENTRICITY || r !in ORBIT_RADIUS_MIN..ORBIT_RADIUS_MAX) refuse("$name ${k.svid}: no satellite flies that orbit")
            }
            val bySvid = records.associateBy { it.svid }
            for ((svid, k) in bySvid) {
                val before = previous[svid] ?: continue
                val gap = OrbitPositions.distance(OrbitPositions.kepler(before, HALF_SLOT), OrbitPositions.kepler(k, -HALF_SLOT))
                worstJoin = maxOf(worstJoin, gap)
                if (gap > JOIN_LIMIT_METRES) refuse("$name $svid jumps ${gap.toInt()} m between two slots")
            }
            satellites = maxOf(satellites, count)
            previous = bySvid
            records
        }

        // Now, in the first slot, against the broadcast orbits.
        val first = slots.first()
        val tk = (gpsNow - first.time).toDouble()
        var compared = 0
        var worst = 0.0
        for (k in decoded.first()) {
            val navigation = broadcast.nearestToe(system(c), k.svid, gpsNow.toDouble())?.takeIf { flying(c, it) } ?: continue
            val there = OrbitPositions.kepler(broadcastKepler(c, navigation), gpsNow - navigation.toe())
            val gap = OrbitPositions.distance(OrbitPositions.kepler(k, tk), there)
            compared++
            // Written so that a figure that is no number does not pass.
            if (!(gap <= BROADCAST_LIMIT_METRES)) outOfPlace.add(c, k.svid, gap) else worst = maxOf(worst, gap)
        }
        if (c != Constellation.QZSS && compared < MIN_COMPARED) refuse("$name: $compared satellites could be compared with the broadcast")
        return note(c, slots.size, satellites, compared, decoded.first().size - compared, worst, worstJoin)
    }

    private class GlonassRecord(val svid: Int, val gps: Long, val position: DoubleArray, val velocity: DoubleArray, val acceleration: DoubleArray)

    private fun checkGlonass(file: ByteArray, broadcast: Broadcast, gpsNow: Long, minSlots: Int, outOfPlace: OutOfPlace): String {
        val name = PredictedOrbits.fileName(Constellation.GLONASS)
        val slots = slots(name, file, GLONASS_SLOT_BYTES, minSlots)
        if (slots.first().time > gpsNow + SLOT_SECONDS) refuse("$name starts after the two hours from now")
        val g = GlonassLayout
        var previous: Map<Int, GlonassRecord> = emptyMap()
        var worstJoin = 0.0
        var satellites = 0
        val firstSlot = ArrayList<GlonassRecord>()
        for ((k, slot) in slots.withIndex()) {
            for (b in 0 until BLOCKS_PER_GLONASS_SLOT) {
                val at = slot.offset + b * GLONASS_BLOCK_BYTES
                // The converter's GLONASS times count UTC seconds from the GPS epoch's date.
                val utc = slot.time - SECONDS_PER_HOUR + b * GLONASS_STEP_SECONDS
                val count = file[at].toInt() and 0xFF
                if (count == 0 || count > Constellation.GLONASS.maxSatellites) refuse("$name block at $utc lists $count satellites")
                val gps = GnssTime.gps(utc + GnssTime.GPS_EPOCH_UNIX)
                val records = (0 until count).map { i ->
                    val r = at + BLOCK_COUNT_BYTES + i * GLONASS_RECORD_BYTES
                    if (u16(file, r + g.SLOT_OF_DAY) != ((utc + GLONASS_UTC_OFFSET_SECONDS) % SECONDS_PER_DAY) / GLONASS_STEP_SECONDS || file[r + g.FLAG].toInt() != 1) {
                        refuse("$name block at $utc: a record's time is not its block's")
                    }
                    GlonassRecord(
                        (file[r + g.SVID].toInt() and 0xFF) + 1, gps,
                        DoubleArray(AXES) { i32(file, r + g.AXIS[it] + g.POSITION) / 2048.0 },
                        DoubleArray(AXES) { i32(file, r + g.AXIS[it] + g.VELOCITY) / 1048576.0 },
                        DoubleArray(AXES) { file[r + g.AXIS[it] + g.ACCELERATION].toDouble() / 1073741824.0 },
                    )
                }
                if (records.map { it.svid }.toSet().size != count || records.any { it.svid !in 1..Constellation.GLONASS.maxSatellites }) {
                    refuse("$name block at $utc has a satellite twice or out of range")
                }
                for (r in records) {
                    val radius = OrbitPositions.radius(r.position) * 1000
                    if (radius !in GLONASS_RADIUS_MIN..GLONASS_RADIUS_MAX) refuse("$name ${r.svid}: no satellite flies that orbit")
                    val before = previous[r.svid] ?: continue
                    val gap = OrbitPositions.distance(
                        OrbitPositions.glonass(before.position, before.velocity, before.acceleration, GLONASS_HALF_STEP),
                        OrbitPositions.glonass(r.position, r.velocity, r.acceleration, -GLONASS_HALF_STEP),
                    )
                    worstJoin = maxOf(worstJoin, gap)
                    if (gap > JOIN_LIMIT_METRES) refuse("$name ${r.svid} jumps ${gap.toInt()} m between two blocks")
                }
                satellites = maxOf(satellites, count)
                previous = records.associateBy { it.svid }
                if (k == 0) firstSlot += records
            }
        }

        // In the first slot's blocks, each satellite against a broadcast state within a quarter of an hour.
        var worst = 0.0
        val compared = HashSet<Int>()
        for (r in firstSlot) {
            val navigation = broadcast.records[GnssSystem.GLONASS to r.svid].orEmpty()
                .filter { it.healthy && abs(it.epoch - r.gps) <= GLONASS_BROADCAST_REACH }
                .minByOrNull { abs(it.epoch - r.gps) } ?: continue
            val there = OrbitPositions.glonass(
                doubleArrayOf(navigation.get("x"), navigation.get("y"), navigation.get("z")),
                doubleArrayOf(navigation.get("vx"), navigation.get("vy"), navigation.get("vz")),
                doubleArrayOf(navigation.get("ax"), navigation.get("ay"), navigation.get("az")),
                r.gps - navigation.epoch,
            )
            val gap = OrbitPositions.distance(DoubleArray(AXES) { r.position[it] * 1000 }, there)
            compared += r.svid
            if (!(gap <= BROADCAST_LIMIT_METRES)) outOfPlace.add(Constellation.GLONASS, r.svid, gap) else worst = maxOf(worst, gap)
        }
        if (compared.size < MIN_COMPARED) refuse("$name: ${compared.size} satellites could be compared with the broadcast")
        val unchecked = firstSlot.map { it.svid }.toSet().size - compared.size
        return note(Constellation.GLONASS, slots.size, satellites, compared.size, unchecked, worst, worstJoin)
    }

    private fun checkExtra(file: ByteArray, gpsNow: Long) {
        if (file.size != EXTRA_FILE_BYTES) refuse("HW_PGNSS_EXTRA is ${file.size} bytes")
        val seed = file.size - 16
        val start = u32(file, seed)
        val end = u32(file, seed + 4)
        if (start > gpsNow || end < gpsNow + PredictedOrbits.DAYS * SECONDS_PER_DAY) refuse("HW_PGNSS_EXTRA's seed does not cover the three days from now")
    }
}
