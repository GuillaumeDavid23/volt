package fr.hexoria.volt.ev.obd

import fr.hexoria.volt.ev.VehicleProfile

/**
 * What VoltNav sends to one family of cars and how it reads the answers. Independent of the adapter.
 *
 * @param energyProfile consumption and charging model used by navigation, or null when VoltNav has none for this car
 * (the OBD lab still works, navigation keeps the current model).
 * @param navigationSoc the signal used as "the" battery level. Navigation only uses it if its confidence allows.
 */
@Suppress("LongParameterList") // A plain description of one car, all fields named at the call sites.
class ObdVehicleProfile(
    val id: String,
    val displayName: String,
    val generationNote: String,
    val energyProfile: VehicleProfile?,
    val init: List<String>,
    val requests: List<ObdRequest>,
    val navigationSoc: Signal = Signal.SOC_DISPLAY,
    /** Bump when a decoding formula changes: formulas are code and do not show in [fingerprint] otherwise. */
    val decoderVersion: Int = 1,
    /** Cars this profile is written for ([ObdCompatibility]); not part of [fingerprint], it does not change a read. */
    val fits: List<ObdFitment> = emptyList(),
) {
    /**
     * What a driver approval is worth: the commands sent, the bytes read, the signals, their confidence and the
     * decoder version. Any change gives another value, so an approval given for the old decoding no longer applies.
     */
    val fingerprint: String by lazy {
        val text = buildString {
            append(id).append("|v").append(decoderVersion).append("|").append(navigationSoc)
            init.forEach { append("|").append(it) }
            requests.forEach { r ->
                append("|").append(r.txHeader).append(">").append(r.rxHeader).append(":").append(r.command)
                r.signals.forEach { append(",").append(it.signal).append("=").append(it.confidence) }
            }
        }
        java.security.MessageDigest.getInstance("SHA-256").digest(text.toByteArray())
            .take(FINGERPRINT_BYTES).joinToString("") { (it.toInt() and 0xFF).toString(16).padStart(2, '0') }
    }

    /** Short id of this setup for readings: profile and fingerprint. */
    val vehicleId: String get() = "$id#$fingerprint"

    /** Adapter commands to talk to [request]'s ECU. Only adapter-local AT commands. */
    fun selectEcu(request: ObdRequest): List<String> =
        listOf("ATSH${request.txHeader}", "ATFCSH${request.txHeader}", "ATCRA${request.rxHeader}")

    fun signal(signal: Signal): ObdSignalDef? = requests.flatMap { it.signals }.firstOrNull { it.signal == signal }

    val navigationSocConfidence: PidConfidence? get() = signal(navigationSoc)?.confidence

    private companion object {
        const val FINGERPRINT_BYTES = 6
    }
}

/**
 * Supported cars. Every request and formula is cited in docs/volt/OBD2.md; nothing here was checked on a car yet
 * (no [PidConfidence.VEHICLE_VALIDATED] entry).
 */
object ObdProfiles {
    // ---- Stellantis e-CMP: Peugeot e-208 / e-2008, Opel Corsa-e, DS3 E-Tense ----

    private const val ECMP_BMS_TX = "6B4"
    private const val ECMP_BMS_RX = "694"

    /**
     * GoingElectric / WiCAN sequence without the hand-set flow control (ATFCSD/ATFCSM1): every e-CMP read below is
     * single-frame, so no flow control frame is ever sent, and the Vgate iCar Pro (ELM327 v2.3) answers "?" to
     * ATFCSM1 (first e-208 reading, 17/12/2026). Add it back with the first multi-frame request.
     */
    private val ECMP_INIT = listOf("ATWS", "ATE0", "ATL0", "ATS0", "ATH1", "ATCAF1", "ATSP6", "ATAT1")

    /** 2: D877 read as one byte (first e-208 reading), flow control dropped from [ECMP_INIT]. */
    private const val ECMP_DECODER = 2

    private fun ecmp(did: String, intervalMs: Long, signal: ObdSignalDef) =
        ObdRequest("ecmp-$did", ECMP_BMS_TX, ECMP_BMS_RX, did, multiFrame = false, intervalMs, listOf(signal))

    @Suppress("LongMethod") // One table entry per identifier, easier to check against docs/volt/OBD2.md as is.
    private fun ecmpRequests(cap: PidConfidence?): List<ObdRequest> {
        fun c(documented: PidConfidence) = cap?.let { maxOf(documented, it) } ?: documented
        return listOf(
            ecmp(
                "D410",
                POLL_FAST_MS,
                ObdSignalDef(
                    Signal.SOC_DISPLAY,
                    c(PidConfidence.CROSS_CHECKED),
                    0.0..100.0,
                    listOf("GoingElectric p=1514148", "WiCAN e-208", "EVNotify #205"),
                ) { d -> Bytes.u16(d, 0)?.div(512.0) },
            ),
            ecmp(
                "D815",
                POLL_ENERGY_MS,
                ObdSignalDef(
                    Signal.PACK_VOLTAGE,
                    c(PidConfidence.SINGLE_SOURCE),
                    150.0..450.0,
                    listOf("WiCAN e-208", "WiCAN Mokka-e"),
                    note = "Both WiCAN profiles share one origin.",
                ) { d -> Bytes.u16(d, 0)?.div(16.0) },
            ),
            ecmp(
                "D816",
                POLL_ENERGY_MS,
                ObdSignalDef(
                    Signal.PACK_CURRENT,
                    c(PidConfidence.SINGLE_SOURCE),
                    -600.0..600.0,
                    listOf("WiCAN Mokka-e"),
                    note = "Sign convention unknown: compare driving and charging.",
                ) { d -> Bytes.u32(d, 0)?.let { it / 64.0 - 1200.0 } },
            ),
            ecmp(
                "D877",
                POLL_SLOW_MS,
                ObdSignalDef(
                    Signal.BATTERY_TEMP_AVG,
                    c(PidConfidence.SINGLE_SOURCE),
                    -40.0..80.0,
                    listOf("OBDb Peugeot-e-208 (208_BAT_AVG_T)", "e-208 reading 17/12/2026: 1 byte, 0x30 = 8 °C"),
                    note = "One byte, raw - 40. WiCAN Mokka-e's two-byte formula does not match the e-208.",
                ) { d -> Bytes.u8(d, 0)?.let { it - 40.0 } },
            ),
            ecmp(
                "D865",
                POLL_SLOW_MS,
                ObdSignalDef(
                    Signal.AVAILABLE_ENERGY,
                    c(PidConfidence.SINGLE_SOURCE),
                    0.0..60.0,
                    listOf("WiCAN Mokka-e"),
                    note = "Unit assumed kWh.",
                ) { d -> Bytes.u16(d, 0)?.div(64.0) },
            ),
            ecmp(
                "D860",
                POLL_RARE_MS,
                ObdSignalDef(
                    Signal.SOH,
                    c(PidConfidence.SINGLE_SOURCE),
                    50.0..105.0,
                    listOf("WiCAN e-208"),
                ) { d -> Bytes.u16(d, 1)?.div(16.0) },
            ),
        )
    }

    private val ECMP_PHASE1 = 2019..2023
    private val ECMP_PHASE2 = 2023..OPEN_END

    /**
     * The sources describe the e-208 (and the Mokka-e for some identifiers); the other e-CMP cars share the BMS family
     * and are listed as platform matches, to be confirmed by the driver and the first readings.
     */
    private fun ecmpFits(years: IntRange) = listOf(
        ObdFitment(listOf("Peugeot"), listOf("e-208"), years),
        ObdFitment(listOf("Peugeot"), listOf("e-2008"), years, platform = true),
        ObdFitment(listOf("Opel", "Vauxhall"), listOf("Corsa-e", "Corsa Electric"), years, platform = true),
        ObdFitment(listOf("Opel", "Vauxhall"), listOf("Mokka-e", "Mokka Electric"), years, platform = true),
        ObdFitment(
            listOf("DS", "DS Automobiles"),
            listOf("DS 3 Crossback E-Tense", "DS 3 E-Tense", "3 Crossback E-Tense"),
            years,
            platform = true,
        ),
    )

    /** Peugeot e-208 phase 1, 50 kWh gross, 100 kW / 136 ch (2019 to 2023). The car this research targets. */
    @JvmField
    val PEUGEOT_E208_2020 = ObdVehicleProfile(
        id = "peugeot-e208-2020",
        displayName = "Peugeot e-208 50 kWh 136 ch (2019-2023)",
        generationNote = "e-CMP, BMS 6B4/694, UDS 0x22 only. Car must be ON (READY).",
        energyProfile = VehicleProfile.PEUGEOT_E208_2020,
        init = ECMP_INIT,
        decoderVersion = ECMP_DECODER,
        requests = ecmpRequests(cap = null),
        fits = ecmpFits(ECMP_PHASE1),
    )

    /**
     * Peugeot e-208 51 kWh, 115 kW / 156 ch (2023+, including the 2024 facelift). Same family, but no public source
     * confirms that its BMS answers the same identifiers: every value is [PidConfidence.ASSUMED].
     */
    @JvmField
    val PEUGEOT_E208_2023 = ObdVehicleProfile(
        id = "peugeot-e208-2023",
        displayName = "Peugeot e-208 51 kWh 156 ch (2023+)",
        generationNote = "Assumed identical to the 50 kWh e-CMP. Unverified.",
        energyProfile = VehicleProfile.PEUGEOT_E208_2023,
        init = ECMP_INIT,
        decoderVersion = ECMP_DECODER,
        requests = ecmpRequests(cap = PidConfidence.ASSUMED),
        fits = ecmpFits(ECMP_PHASE2),
    )

    // ---- Hyundai Kona Electric ----

    private const val HKMC_BMS_TX = "7E4"
    private const val HKMC_BMS_RX = "7EC"

    /** Default ELM flow control works for the Hyundai BMS (7E4/7EC). ATST96: 600 ms timeout as in WiCAN. */
    private val HKMC_INIT = listOf("ATWS", "ATE0", "ATL0", "ATS0", "ATH1", "ATCAF1", "ATSP6", "ATAT1", "ATST96")

    private val KONA_NAMES = listOf("Kona Electric", "Kona EV", "Kona Electrique")

    private val KONA_SOURCES = listOf("JejuSoul OBD-PIDs-for-HKMC-EVs", "OBDb Hyundai-Kona", "WiCAN ioniq5-6/kona")

    private fun konaRequests(cap: PidConfidence?): List<ObdRequest> {
        val conf = cap ?: PidConfidence.CROSS_CHECKED
        fun def(
            signal: Signal,
            range: ClosedFloatingPointRange<Double>,
            note: String? = null,
            f: (IntArray) -> Double?,
        ) = ObdSignalDef(signal, conf, range, KONA_SOURCES, note, f)
        return listOf(
            ObdRequest(
                "hkmc-0101",
                HKMC_BMS_TX,
                HKMC_BMS_RX,
                "0101",
                multiFrame = true,
                POLL_FAST_MS,
                listOf(
                    def(Signal.SOC_BMS, 0.0..100.0) { d -> Bytes.u8(d, 4)?.div(2.0) },
                    def(Signal.PACK_CURRENT, -400.0..400.0, "Sign convention not stated by the sources.") { d ->
                        Bytes.s16(d, 10)?.div(10.0)
                    },
                    def(Signal.PACK_VOLTAGE, 150.0..500.0) { d -> Bytes.u16(d, 12)?.div(10.0) },
                    def(Signal.BATTERY_TEMP_MAX, -40.0..80.0) { d -> Bytes.s8(d, 14)?.toDouble() },
                    def(Signal.BATTERY_TEMP_MIN, -40.0..80.0) { d -> Bytes.s8(d, 15)?.toDouble() },
                ),
            ),
            ObdRequest(
                "hkmc-0105",
                HKMC_BMS_TX,
                HKMC_BMS_RX,
                "0105",
                multiFrame = true,
                POLL_FAST_MS,
                listOf(
                    def(Signal.SOC_DISPLAY, 0.0..100.0) { d -> Bytes.u8(d, 31)?.div(2.0) },
                    def(Signal.SOH, 50.0..105.0) { d -> Bytes.u16(d, 25)?.div(10.0) },
                ),
            ),
        )
    }

    /** Kona Electric OS, 39.2 or 64 kWh (2018 to 2023). The generation the public sources were written for. */
    @JvmField
    val HYUNDAI_KONA_EV_GEN1 = ObdVehicleProfile(
        id = "hyundai-kona-ev-gen1",
        displayName = "Hyundai Kona Electric 1st gen. 39/64 kWh (2018-2023)",
        generationNote = "BMS 7E4/7EC, multi-frame 220101/220105. No VoltNav energy model for this car.",
        energyProfile = null,
        init = HKMC_INIT,
        requests = konaRequests(cap = null),
        fits = listOf(ObdFitment(listOf("Hyundai"), KONA_NAMES, 2018..2023)),
    )

    /**
     * Kona Electric SX2, 48.4 kWh usable (2023+). Sources do not separate generations (OBDb applies the same reads to
     * every year from 2021), so every value is [PidConfidence.ASSUMED] until checked on the car.
     */
    @JvmField
    val HYUNDAI_KONA_EV_GEN2_48 = ObdVehicleProfile(
        id = "hyundai-kona-ev-gen2-48",
        displayName = "Hyundai Kona Electric 2nd gen. 48 kWh (2023+)",
        generationNote = "Assumed identical to the 1st generation BMS. Unverified.",
        energyProfile = VehicleProfile.HYUNDAI_KONA_SX2_48,
        init = HKMC_INIT,
        requests = konaRequests(cap = PidConfidence.ASSUMED),
        fits = listOf(ObdFitment(listOf("Hyundai"), KONA_NAMES, 2023..OPEN_END)),
    )

    /** Battery profiles, one family of cars each. [StandardObd.PROFILE] reads fuel and fits no make in particular. */
    @JvmField
    val ALL = listOf(PEUGEOT_E208_2020, PEUGEOT_E208_2023, HYUNDAI_KONA_EV_GEN2_48, HYUNDAI_KONA_EV_GEN1)

    @JvmStatic
    fun byId(id: String?): ObdVehicleProfile? = (ALL + StandardObd.PROFILE).firstOrNull { it.id == id }

    /** Battery level: 10 s, reading it more often adds bus traffic for nothing. */
    const val POLL_FAST_MS = 10_000L

    /**
     * Pack voltage and current, read back to back (one request each on the e-CMP), so the energy meter integrates
     * U × I finely: read every 20 s, a 26 min trip's energy was uncertain by about ±15 % (19/12/2026). Two short
     * read-only requests every 2 s keep most of the link free.
     */
    const val POLL_ENERGY_MS = 2_000L
    const val POLL_MEDIUM_MS = 20_000L
    const val POLL_SLOW_MS = 60_000L
    const val POLL_RARE_MS = 10 * 60_000L

    /** Last year of a fitment still on sale: the range stays open. */
    private const val OPEN_END = 2100
}
