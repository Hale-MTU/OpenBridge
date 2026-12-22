package tech.mmarca.openvitals.bridge.satellites

/**
 * The fields of the RTCM 3 messages a watch's assistance data carries, in order: 1019 GPS, 1020
 * GLONASS, 1042 BeiDou and 1046 Galileo ephemerides, and 4056 the GPS ionosphere. A field's raw
 * value is value / scale + bias, in its width of bits, unsigned (U), two's complement (S) or sign
 * and magnitude (M). Generated from weinav-forge's tables (AGPL-3.0), which match the vendor's files.
 */
internal object RtcmFields {
    enum class Kind { U, S, M }

    class Field(val name: String, val width: Int, val kind: Kind, val scale: Double, val bias: Double)

    private fun f(name: String, width: Int, kind: Kind, scale: Double = 1.0, bias: Double = 0.0) = Field(name, width, kind, scale, bias)

    fun of(message: Int): List<Field>? = when (message) {
        1019 -> M1019
        1020 -> M1020
        1042 -> M1042
        1046 -> M1046
        4056 -> M4056
        else -> null
    }

    private val M1019 = listOf(
        f("prn", 6, Kind.U),
        f("week", 10, Kind.U),
        f("ura", 4, Kind.U),
        f("code_l2", 2, Kind.U),
        f("idot", 14, Kind.S, 1.1368683772161603e-13),
        f("iode", 8, Kind.U),
        f("toc", 16, Kind.U, 16.0),
        f("af2", 8, Kind.S, 2.7755575615628914e-17),
        f("af1", 16, Kind.S, 1.1368683772161603e-13),
        f("af0", 22, Kind.S, 4.656612873077393e-10),
        f("iodc", 10, Kind.U),
        f("crs", 16, Kind.S, 0.03125),
        f("delta_n", 16, Kind.S, 1.1368683772161603e-13),
        f("m0", 32, Kind.S, 4.656612873077393e-10),
        f("cuc", 16, Kind.S, 1.862645149230957e-09),
        f("ecc", 32, Kind.U, 1.1641532182693481e-10),
        f("cus", 16, Kind.S, 1.862645149230957e-09),
        f("sqrt_a", 32, Kind.U, 1.9073486328125e-06),
        f("toe", 16, Kind.U, 16.0),
        f("cic", 16, Kind.S, 1.862645149230957e-09),
        f("omega0", 32, Kind.S, 4.656612873077393e-10),
        f("cis", 16, Kind.S, 1.862645149230957e-09),
        f("i0", 32, Kind.S, 4.656612873077393e-10),
        f("crc", 16, Kind.S, 0.03125),
        f("omega", 32, Kind.S, 4.656612873077393e-10),
        f("omegadot", 24, Kind.S, 1.1368683772161603e-13),
        f("tgd", 8, Kind.S, 4.656612873077393e-10),
        f("health", 6, Kind.U),
        f("l2p", 1, Kind.U),
        f("fit", 1, Kind.U),
    )

    private val M1020 = listOf(
        f("slot", 6, Kind.U),
        f("freq", 5, Kind.U, 1.0, 7.0),
        f("alm_health", 1, Kind.U),
        f("alm_health_avail", 1, Kind.U),
        f("p1", 2, Kind.U),
        f("tk", 12, Kind.U),
        f("bn_msb", 1, Kind.U),
        f("p2", 1, Kind.U),
        f("tb", 7, Kind.U, 900.0),
        f("vx", 24, Kind.M, 9.5367431640625e-07),
        f("x", 27, Kind.M, 0.00048828125),
        f("ax", 5, Kind.M, 9.313225746154785e-10),
        f("vy", 24, Kind.M, 9.5367431640625e-07),
        f("y", 27, Kind.M, 0.00048828125),
        f("ay", 5, Kind.M, 9.313225746154785e-10),
        f("vz", 24, Kind.M, 9.5367431640625e-07),
        f("z", 27, Kind.M, 0.00048828125),
        f("az", 5, Kind.M, 9.313225746154785e-10),
        f("p3", 1, Kind.U),
        f("gamma_n", 11, Kind.M, 9.094947017729282e-13),
        f("p", 2, Kind.U),
        f("ln3", 1, Kind.U),
        f("tau_n", 22, Kind.M, 9.313225746154785e-10),
        f("dtau_n", 5, Kind.M, 9.313225746154785e-10),
        f("en", 5, Kind.U),
        f("p4", 1, Kind.U),
        f("ft", 4, Kind.U),
        f("nt", 11, Kind.U),
        f("m", 2, Kind.U),
        f("add_avail", 1, Kind.U),
        f("na", 11, Kind.U),
        f("tau_c", 32, Kind.M, 4.656612873077393e-10),
        f("n4", 5, Kind.U),
        f("tau_gps", 22, Kind.M, 9.313225746154785e-10),
        f("ln5", 1, Kind.U),
    )

    private val M1042 = listOf(
        f("prn", 6, Kind.U),
        f("week", 13, Kind.U),
        f("urai", 4, Kind.U),
        f("idot", 14, Kind.S, 1.1368683772161603e-13),
        f("aode", 5, Kind.U),
        f("toc", 17, Kind.U, 8.0),
        f("af2", 11, Kind.S, 1.3552527156068805e-20),
        f("af1", 22, Kind.S, 8.881784197001252e-16),
        f("af0", 24, Kind.S, 1.1641532182693481e-10),
        f("aodc", 5, Kind.U),
        f("crs", 18, Kind.S, 0.015625),
        f("delta_n", 16, Kind.S, 1.1368683772161603e-13),
        f("m0", 32, Kind.S, 4.656612873077393e-10),
        f("cuc", 18, Kind.S, 4.656612873077393e-10),
        f("ecc", 32, Kind.U, 1.1641532182693481e-10),
        f("cus", 18, Kind.S, 4.656612873077393e-10),
        f("sqrt_a", 32, Kind.U, 1.9073486328125e-06),
        f("toe", 17, Kind.U, 8.0),
        f("cic", 18, Kind.S, 4.656612873077393e-10),
        f("omega0", 32, Kind.S, 4.656612873077393e-10),
        f("cis", 18, Kind.S, 4.656612873077393e-10),
        f("i0", 32, Kind.S, 4.656612873077393e-10),
        f("crc", 18, Kind.S, 0.015625),
        f("omega", 32, Kind.S, 4.656612873077393e-10),
        f("omegadot", 24, Kind.S, 1.1368683772161603e-13),
        f("tgd1", 10, Kind.S, 1e-10),
        f("tgd2", 10, Kind.S, 1e-10),
        f("health", 1, Kind.U),
    )

    private val M1046 = listOf(
        f("prn", 6, Kind.U),
        f("week", 12, Kind.U),
        f("iodnav", 10, Kind.U),
        f("sisa", 8, Kind.U),
        f("idot", 14, Kind.S, 1.1368683772161603e-13),
        f("toc", 14, Kind.U, 60.0),
        f("af2", 6, Kind.S, 1.734723475976807e-18),
        f("af1", 21, Kind.S, 1.4210854715202004e-14),
        f("af0", 31, Kind.S, 5.820766091346741e-11),
        f("crs", 16, Kind.S, 0.03125),
        f("delta_n", 16, Kind.S, 1.1368683772161603e-13),
        f("m0", 32, Kind.S, 4.656612873077393e-10),
        f("cuc", 16, Kind.S, 1.862645149230957e-09),
        f("ecc", 32, Kind.U, 1.1641532182693481e-10),
        f("cus", 16, Kind.S, 1.862645149230957e-09),
        f("sqrt_a", 32, Kind.U, 1.9073486328125e-06),
        f("toe", 14, Kind.U, 60.0),
        f("cic", 16, Kind.S, 1.862645149230957e-09),
        f("omega0", 32, Kind.S, 4.656612873077393e-10),
        f("cis", 16, Kind.S, 1.862645149230957e-09),
        f("i0", 32, Kind.S, 4.656612873077393e-10),
        f("crc", 16, Kind.S, 0.03125),
        f("omega", 32, Kind.S, 4.656612873077393e-10),
        f("omegadot", 24, Kind.S, 1.1368683772161603e-13),
        f("bgd_e5a", 10, Kind.S, 2.3283064365386963e-10),
        f("bgd_e5b", 10, Kind.S, 2.3283064365386963e-10),
        f("e5b_health", 2, Kind.U),
        f("e5b_valid", 1, Kind.U),
        f("e1b_health", 2, Kind.U),
        f("e1b_valid", 1, Kind.U),
    )

    private val M4056 = listOf(
        f("tag", 12, Kind.U),
        f("alpha0", 8, Kind.S, 9.313225746154785e-10),
        f("alpha1", 8, Kind.S, 7.450580596923828e-09),
        f("alpha2", 8, Kind.S, 5.960464477539063e-08),
        f("alpha3", 8, Kind.S, 5.960464477539063e-08),
        f("beta0", 8, Kind.S, 2048.0),
        f("beta1", 8, Kind.S, 16384.0),
        f("beta2", 8, Kind.S, 65536.0),
        f("beta3", 8, Kind.S, 65536.0),
    )

}
