package tech.mmarca.openvitals.bridge.satellites.predicted

import java.io.ByteArrayOutputStream

/** One file of the set a watch takes, under the name it asks for. */
class PredictedFile(val name: String, val bytes: ByteArray)

/**
 * huac's pgnss.cpp: Huawei's predicted orbits for the three days from now, as the watch asks for
 * them under HW_PGNSS_PRED. Each system's file holds an index of two-hour slots ahead of one
 * block per slot; GLONASS's holds a block every fifteen minutes. HW_PGNSS_EXTRA carries the rest
 * of the seed. The seven-day kind, gzipped, is left out: no watch has asked for it here.
 */
object PredictedOrbits {
    private const val SEED_LIST_TAG = "\"HiEE\":["
    const val DAYS = 3
    private const val LONG_DAYS = 7
    internal const val INDEX_BYTES = LONG_DAYS * SLOTS_PER_DAY * INDEX_SLOT_BYTES

    private class Product(val constellation: Constellation, val fileName: String)

    private val BUILD_ORDER = listOf(
        Product(Constellation.GPS, "HW_PGNSS_GPS"),
        Product(Constellation.GALILEO, "HW_PGNSS_GALILEO"),
        Product(Constellation.BEIDOU, "HW_PGNSS_BDS"),
        Product(Constellation.GLONASS, "HW_PGNSS_GLONASS"),
        Product(Constellation.QZSS, "HW_PGNSS_QZS"),
    )

    private val FILE_ORDER = listOf(Constellation.GPS, Constellation.GLONASS, Constellation.GALILEO, Constellation.BEIDOU, Constellation.QZSS)

    const val EXTRA_FILE = "HW_PGNSS_EXTRA"

    /** The files' names, in the order the watch is given them. */
    val FILE_NAMES: List<String> = FILE_ORDER.map { c -> BUILD_ORDER.first { it.constellation == c }.fileName } + EXTRA_FILE

    internal fun fileName(constellation: Constellation): String = BUILD_ORDER.first { it.constellation == constellation }.fileName

    /** The six files for the seed [seed] at [unixTime]; null where the seed cannot be read. */
    fun build(seed: ByteArray, unixTime: Long): List<PredictedFile>? {
        val text = seedText(seed)
        if (text.isEmpty() || !hasSeedList(text, SEED_LIST_TAG)) return null
        val ctx = Context()
        val gpsTime = gpsTimeAt(unixTime)
        val files = HashMap<Constellation, ByteArray>()
        val predictions = PredictionSet()
        for (product in BUILD_ORDER) {
            files[product.constellation] = if (product.constellation == Constellation.GLONASS) {
                buildGlonassFile(text, gpsTime, DAYS, ctx, INDEX_BYTES)
            } else {
                buildBroadcastFile(text, product.constellation, gpsTime, DAYS, ctx, predictions)
            } ?: return null
        }
        return FILE_ORDER.map { PredictedFile(fileName(it), files.getValue(it)) } + PredictedFile(EXTRA_FILE, buildAssistFile(text))
    }

    private fun buildBroadcastFile(text: String, c: Constellation, gpsTime: Long, days: Int, ctx: Context, predictions: PredictionSet): ByteArray? {
        val size = blockBytes(c)
        val index = ByteArray(INDEX_BYTES)
        val data = ByteArrayOutputStream()
        val shift = if (c == Constellation.BEIDOU) BDT_OFFSET_SECONDS else 0
        val firstSlot = u32(gpsTime / SLOT_SECONDS * SLOT_SECONDS + shift)
        val block = ByteArray(size)
        var slotIndex = 0
        for (day in 0 until days) {
            val dayStart = u32(firstSlot + day * SECONDS_PER_DAY)
            val fits = decodeFitSet(text, dayStart, c, ctx) ?: return unfinishedFile(index, data)
            for (slot in 0 until SLOTS_PER_DAY) {
                val time = u32(dayStart + (slot + 1) * SLOT_SECONDS)
                block.fill(0)
                if (!buildBroadcastBlock(c, fits, time, false, ctx, predictions, block)) break
                if (!writeIndexSlot(index, slotIndex, time, u32(slotIndex.toLong() * size + INDEX_BYTES), size.toLong())) return null
                data.write(block)
                slotIndex++
            }
        }
        return index + data.toByteArray()
    }
}
