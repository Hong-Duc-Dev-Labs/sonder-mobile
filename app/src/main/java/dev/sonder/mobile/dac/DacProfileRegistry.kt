package dev.sonder.mobile.dac

/**
 * Offline registry of DAC profiles plus vendor/name heuristics.
 *
 * Entries are limited to device families whose USB wiring and vendor DSP registers are
 * verified. FiiO (schema-driven), Moondrop Bluetooth (RCSP/GAIA), Bluetrum/BES Bluetooth
 * bridges and CB1100AU/KT1213/CX variants that need a different packet layout are not in
 * this registry; they surface as detected-but-unsupported in the DAC screen.
 */
class DacProfileRegistry(
    private val profiles: List<DacProfile> = DEFAULT_PROFILES,
) {

    fun match(descriptor: DacUsbDeviceDescriptor): DacProfile? {
        val normalizedName = normalize(descriptor.productName)
        if (normalizedName.isNotEmpty()) {
            val byName = profiles
                .filter { it.nameAliases.isNotEmpty() }
                .mapNotNull { profile ->
                    val hit = profile.nameAliases
                        .map { normalize(it) }
                        .filter { it.length >= 4 && normalizedName.contains(it) }
                        .maxByOrNull { it.length }
                    hit?.let { profile to it.length }
                }
                .maxByOrNull { it.second }
                ?.first
            if (byName != null) return byName
        }

        profiles.firstOrNull {
            it.productId != null &&
                it.vendorId == descriptor.vendorId &&
                it.productId == descriptor.productId
        }?.let { return it }

        return heuristicProfile(descriptor, normalizedName)
    }

    fun byId(id: String): DacProfile? = profiles.firstOrNull { it.id == id }

    private fun heuristicProfile(
        descriptor: DacUsbDeviceDescriptor,
        normalizedName: String,
    ): DacProfile? {
        if (descriptor.vendorId == FIIO_VENDOR_ID || normalizedName.contains("fiio")) return null
        if (normalizedName.contains("cx31993")) {
            return CX31993_PROFILE.copy(
                vendorId = descriptor.vendorId,
                productId = descriptor.productId,
                source = "name-heuristic",
            )
        }
        if (normalizedName.contains("kt0231")) {
            return KT0231H_GENERIC.copy(
                vendorId = descriptor.vendorId,
                productId = descriptor.productId,
                source = "name-heuristic",
            )
        }
        if (normalizedName.contains("kt02h20")) {
            return KT02H20_GENERIC.copy(
                vendorId = descriptor.vendorId,
                productId = descriptor.productId,
                source = "name-heuristic",
            )
        }
        if (normalizedName.contains("gm55")) {
            return GM55_PROFILE.copy(
                vendorId = descriptor.vendorId,
                productId = descriptor.productId,
                source = "name-heuristic",
            )
        }
        if (descriptor.vendorId == GM55_VENDOR_ID && descriptor.productId == GM55_PRODUCT_ID) {
            return GM55_PROFILE.copy(
                vendorId = descriptor.vendorId,
                productId = descriptor.productId,
                source = "vid-pid-heuristic",
            )
        }
        if (descriptor.vendorId in WALKPLAY_VENDOR_IDS) {
            return CB_GENERIC.copy(
                vendorId = descriptor.vendorId,
                productId = descriptor.productId,
                source = "vendor-heuristic",
            )
        }
        return null
    }

    companion object {
        private const val FIIO_VENDOR_ID = 0x2972
        private const val GM55_VENDOR_ID = 0x1024
        private const val GM55_PRODUCT_ID = 0x8087

        /** Shared WalkPlay/TTGK vendor IDs; unknown PIDs on these bridges speak the CB 0x4B protocol. */
        private val WALKPLAY_VENDOR_IDS = setOf(
            0x3302, 0x0762, 0x35D8, 0x2FC6, 0x0104, 0xB44D,
            0x0661, 0x0666, 0x0D8C, 0x0663, 0x011D, 0x0909,
            0x34BE, 0x36A7, 0x373B, 0x5AC1, 0x31B2,
        )

        internal fun normalize(value: String?): String = value
            .orEmpty()
            .lowercase()
            .map { if (it.isLetterOrDigit()) it else ' ' }
            .joinToString("")
            .replace(Regex("\\s+"), " ")
            .trim()

        private val CB_GENERIC = DacProfile(
            id = "generic_cb",
            brand = "WalkPlay / TTGK",
            model = "USB DSP Dongle",
            vendorId = 0,
            family = DacProtocolFamily.CB,
            schemeNo = "11",
            bandCount = 10,
            sampleRate = 96_000,
            supportsDacFilter = true,
            source = "heuristic",
        )

        private val KT02H20_GENERIC = DacProfile(
            id = "generic_kt02h20",
            brand = "KTMicro",
            model = "KT02H20 DSP",
            vendorId = 0,
            family = DacProtocolFamily.KT02H20,
            schemeNo = "17",
            bandCount = 5,
            sampleRate = 48_000,
            supportsDacFilter = false,
        )

        private val KT0231H_GENERIC = DacProfile(
            id = "generic_kt0231h",
            brand = "KTMicro",
            model = "KT0231H DSP",
            vendorId = 0,
            family = DacProtocolFamily.KT0231H,
            schemeNo = "19",
            bandCount = 6,
            sampleRate = 48_000,
            supportsDacFilter = false,
        )

        private val CX31993_PROFILE = DacProfile(
            id = "generic_cx31993",
            brand = "Conexant",
            model = "CX31993 DSP",
            vendorId = 0,
            family = DacProtocolFamily.CX31993,
            bandCount = 9,
            sampleRate = 48_000,
            reportId = 0x01,
        )

        private val GM55_PROFILE = DacProfile(
            id = "epz_gm55",
            brand = "EPZ",
            model = "GM55",
            vendorId = GM55_VENDOR_ID,
            productId = GM55_PRODUCT_ID,
            family = DacProtocolFamily.GM55,
            bandCount = 10,
            sampleRate = 48_000,
            reportId = 0x02,
        )

        /**
         * Curated catalog. The upstream project ships a 450+ entry WalkPlay database; Sonder
         * keeps a maintained subset of verified families and falls back to per-vendor CB
         * heuristics for the rest (see [WALKPLAY_VENDOR_IDS]).
         */
        val DEFAULT_PROFILES: List<DacProfile> = listOf(
            profile("epz_tp13", "EPZ", "TP13", 0x3302, 0x5076, "11"),
            profile("epz_tp35_pro", "EPZ", "TP35 Pro", 0x3302, 0x43E6, "16"),
            profile("epz_tp55", "EPZ", "TP55", 0x3302, 0x4383, "16"),
            profile("epz_tp65", "EPZ", "TP65", 0x3302, 0x4325, "16"),
            profile("epz_g10", "EPZ", "G10", 0x3302, 0x1233, "11"),
            profile("epz_g20", "EPZ", "G20", 0x3302, 0x12CE, "11"),
            profile("epz_g20_pro", "EPZ", "G20 Pro", 0x3302, 0xC217, "11"),
            profile("epz_g30", "EPZ", "G30", 0x3302, 0x128F, "11"),
            profile("epz_h10", "EPZ", "H10", 0x5AC1, 0x1111, "11", bands = 10),
            profile("epz_ts01", "EPZ", "TS01", 0x3302, 0xC453, "11"),
            profile("moondrop_quark2", "MOONDROP", "Quark2", 0x3302, 0x12DB, "11"),
            profile("moondrop_echo_a", "MOONDROP", "ECHO-A", 0x3302, 0x12C5, "11"),
            profile("moondrop_muse_dash", "MOONDROP", "Muse Dash & Quarks2", 0x3302, 0x1269, "11"),
            profile("moondrop_md_qt_033", "MOONDROP", "MD-QT-033", 0x3302, 0x13DC, "11"),
            profile("tanchjim_space2", "TANCHJIM", "SPACE II", 0x3302, 0x4381, "tanchjim_space2", bands = 10, balance = DacBalanceEncoding.Q8_8_LE_AT_5),
            profile("tanchjim_space_pro", "TANCHJIM", "SPACE PRO", 0x3302, 0x4367, "tanchjim_space2", bands = 10, balance = DacBalanceEncoding.Q8_8_LE_AT_5),
            profile("tanchjim_stargate2", "TANCHJIM", "STARGATE II", 0x3302, 0x43D4, "tanchjim_stargate2", dacFilter = false, balance = DacBalanceEncoding.Q8_8_LE_AT_5),
            profile("tanchjim_stargate2_alt", "TANCHJIM", "STARGATE II", 0x3302, 0xF3D4, "tanchjim_stargate2", dacFilter = false, balance = DacBalanceEncoding.Q8_8_LE_AT_5),
            profile("tanchjim_dsp_m", "TANCHJIM", "DSP M", 0x3302, 0x129D, "tanchjim_stargate2", dacFilter = false, balance = DacBalanceEncoding.Q8_8_LE_AT_5),
            profile("tanchjim_luna2", "TANCHJIM", "LUNA II", 0x3302, 0x434A, "16"),
            profile("dunu_dtc500x", "DUNU", "DTC 500 X", 0x3302, 0x4382, "16"),
            profile("dunu_titan_s2", "DUNU", "Titan S2", 0x3302, 0x128A, "11"),
            profile("dunu_titan_x", "DUNU", "Titan X", 0x3302, 0x128B, "11"),
            profile("bgvp_mx1_pro", "BGVP", "MX1 Pro", 0x3302, 0x4324, "16"),
            profile("bgvp_c01", "BGVP", "C01", 0x3302, 0x1266, "11"),
            profile("simgot_eg280", "SIMGOT", "EG280", 0x3302, 0x1278, "11"),
            profile("tinhifi_t6", "TINHIFI", "T6", 0x3302, 0x1320, "13"),
            profile("tinhifi_c7", "TINHIFI", "C7", 0x3302, 0x60C9, "13"),
            profile("truthear_4493s", "Truthear", "4493S-2", 0x3302, 0x44D1, "18"),
            profile("celest_cd30", "CELEST", "CD-30", 0x3302, 0x39C4, "18"),
            profile("celest_cd10_pro", "CELEST", "CD-10 PRO", 0x3302, 0x43C8, "16"),
            profile("celest_cde1", "CELEST", "CDE-1", 0x3302, 0x126B, "11"),
            profile("plextone_rx3", "PLEXTONE", "RX3 PLUS", 0x3302, 0x1262, "11"),
            profile("plextone_g38", "PLEXTONE", "G38", 0x3302, 0x1299, "11"),
            profile("plextone_m416", "PLEXTONE", "M416", 0x3302, 0x1264, "11"),
            profile("keysion_kshf01", "Keysion", "KSHF-01 (EQ)", 0x3302, 0x98D4, "16"),
            profile("keysion_kshfd01", "Keysion", "KSHF-D01/D02 (EQ)", 0x3302, 0x128C, "11"),
            profile("hdsir_ae3", "HDsir", "AE3", 0x2FC6, 0xF807, "11"),
            profile("hdsir_ae6", "HDsir", "AE6", 0x2FC6, 0xF808, "16"),
            profile("nicehck_hifi", "NICEHCK", "HiFi Audio", 0x3302, 0xC23D, "11"),
            profile("bingle_eagle", "Bingle", "Eagle", 0x3302, 0x13AE, "13"),
            profile("audiocular_d11", "Audiocular", "D11", 0x3302, 0x43D6, "15"),
            profile("litz_cs43198", "Litz", "USB-C HiFi Audio CS43198", 0x3302, 0x4332, "16"),
            ktProfile("simgot_dew0s", "SIMGOT", "DEW0S", 0x3302, 0x20E1),
            ktProfile("audiocular_c18", "Audiocular", "C18", 0x3302, 0x20EA),
            ktProfile("celest_cd3", "CELEST", "CD-3", 0x3302, 0x2030),
            ktProfile("walkplay_kt02h20p", "Walk Play", "KT02H20P with EQ", 0x3302, 0x20EE),
            kt6Profile("tinhifi_huo", "TINHIFI", "HUO", 0x3302, 0x233D),
            kt6Profile("plextone_audio", "PLEXTONE", "Audio", 0x3302, 0x231F),
            kt6Profile("plextone_akm", "PLEXTONE", "AKM", 0x3302, 0x231E),
            DacProfile(
                id = "tanchjim_bunny_dsp",
                brand = "TANCHJIM",
                model = "BUNNY DSP",
                vendorId = 0x3302,
                nameAliases = listOf("TANCHJIM BUNNY DSP"),
                family = DacProtocolFamily.KT02H20,
                schemeNo = "tanchjim_dsp",
                bandCount = 5,
                sampleRate = 48_000,
                compensate2X = false,
            ),
            DacProfile(
                id = "tanchjim_one_dsp",
                brand = "TANCHJIM",
                model = "ONE DSP",
                vendorId = 0x3302,
                nameAliases = listOf("TANCHJIM ONE DSP"),
                family = DacProtocolFamily.KT02H20,
                schemeNo = "tanchjim_dsp",
                bandCount = 5,
                sampleRate = 48_000,
                compensate2X = false,
            ),
            DacProfile(
                id = "moondrop_chu2_dsp",
                brand = "MOONDROP",
                model = "CHU2 DSP",
                vendorId = 0x3302,
                nameAliases = listOf("CHU2 DSP", "CHU 2 DSP", "MOONDROP CHU2 DSP"),
                family = DacProtocolFamily.KT02H20,
                schemeNo = "tanchjim_dsp_nomic",
                bandCount = 5,
                sampleRate = 48_000,
                compensate2X = false,
            ),
            DacProfile(
                id = "moondrop_jiu",
                brand = "MOONDROP",
                model = "JIU",
                vendorId = 0x3302,
                nameAliases = listOf("MOONDROP JIU"),
                family = DacProtocolFamily.KT02H20,
                schemeNo = "tanchjim_dsp_nomic",
                bandCount = 5,
                sampleRate = 48_000,
                compensate2X = false,
            ),
            GM55_PROFILE,
            CX31993_PROFILE,
        )

        private fun profile(
            id: String,
            brand: String,
            model: String,
            vendorId: Int,
            productId: Int,
            schemeNo: String,
            bands: Int = 8,
            dacFilter: Boolean = true,
            balance: DacBalanceEncoding = DacBalanceEncoding.WALKPLAY_BE_MAP,
        ) = DacProfile(
            id = id,
            brand = brand,
            model = model,
            vendorId = vendorId,
            productId = productId,
            family = DacProtocolFamily.CB,
            schemeNo = schemeNo,
            bandCount = bands,
            sampleRate = 96_000,
            supportsDacFilter = dacFilter,
            balanceEncoding = balance,
        )

        private fun ktProfile(
            id: String,
            brand: String,
            model: String,
            vendorId: Int,
            productId: Int,
        ) = DacProfile(
            id = id,
            brand = brand,
            model = model,
            vendorId = vendorId,
            productId = productId,
            family = DacProtocolFamily.KT02H20,
            schemeNo = "17",
            bandCount = 5,
            sampleRate = 48_000,
        )

        private fun kt6Profile(
            id: String,
            brand: String,
            model: String,
            vendorId: Int,
            productId: Int,
        ) = DacProfile(
            id = id,
            brand = brand,
            model = model,
            vendorId = vendorId,
            productId = productId,
            family = DacProtocolFamily.KT0231H,
            schemeNo = "19",
            bandCount = 6,
            sampleRate = 48_000,
        )
    }
}
