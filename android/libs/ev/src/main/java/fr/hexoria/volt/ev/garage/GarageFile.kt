package fr.hexoria.volt.ev.garage

import fr.hexoria.volt.ev.ChargingCurve
import fr.hexoria.volt.ev.Connector
import fr.hexoria.volt.ev.VehicleProfile
import fr.hexoria.volt.ev.charge.ChargeChoicePrefs
import fr.hexoria.volt.ev.charge.ChargeStrategy
import fr.hexoria.volt.ev.cost.EnergyTariffs
import fr.hexoria.volt.ev.energy.EnergyEngine
import fr.hexoria.volt.ev.energy.GaugeBehaviour
import fr.hexoria.volt.ev.energy.GaugeTrip
import fr.hexoria.volt.ev.energy.HeaterKind
import fr.hexoria.volt.ev.range.CalibrationSample
import fr.hexoria.volt.ev.range.FuelSample
import fr.hexoria.volt.ev.range.LearnedConsumption
import fr.hexoria.volt.ev.range.LearnedFuel
import fr.hexoria.volt.ev.routing.VehicleSize
import fr.hexoria.volt.ev.routing.VehicleSizeFile
import fr.hexoria.volt.ev.voice.natural.MiniJson
import java.io.File

/**
 * `volt_garage.json` in the writable directory: the garage in a neutral, versioned format shared with a future iOS
 * app. Unknown keys are ignored so newer files stay readable; an unreadable file gives an empty garage (the app
 * keeps working without a vehicle). A sourced value is written `{"v":46.3,"p":"MANUAL","s":"…","t":123}`.
 */
object GarageFile {
    const val FILE_NAME = "volt_garage.json"
    const val VERSION = 1
    private const val FUEL_SAMPLE_FIELDS = 3
    private const val GAUGE_TRIP_FIELDS = 4

    fun read(file: File): Garage = if (file.isFile) parse(file.readText()) else Garage()

    fun write(file: File, garage: Garage) {
        val tmp = File(file.parentFile, file.name + ".tmp")
        tmp.writeText(toJson(garage))
        if (!tmp.renameTo(file)) {
            file.delete()
            check(tmp.renameTo(file)) { "Cannot replace $file" }
        }
    }

    /**
     * First garage of a driver who used VoltNav before the garage existed: their selected [profile] and the vehicle
     * size they typed, so nothing they set up is lost.
     */
    @JvmStatic
    fun migrate(profile: VehicleProfile, size: VehicleSize): Garage =
        Garage().put(GarageVehicle.fromProfile(profile).copy(size = size))

    fun parse(json: String): Garage {
        val root = runCatching { MiniJson.parseDoubles(json) }.getOrNull() as? Map<*, *> ?: return Garage()
        if ((root["version"] as? Double)?.toInt() != VERSION) return Garage()
        val vehicles = (root["vehicles"] as? List<*>).orEmpty().mapNotNull { v ->
            (v as? Map<*, *>)?.let { runCatching { vehicle(it) }.getOrNull() }
        }.distinctBy { it.id }
        val selected = (root["selectedId"] as? String)?.takeIf { id -> vehicles.any { it.id == id } }
        return Garage(vehicles, selected ?: vehicles.firstOrNull()?.id, root["askBeforeEachTrip"] == true)
    }

    fun toJson(garage: Garage): String = buildString {
        append("{\"version\":").append(VERSION)
        garage.selectedId?.let { append(",\"selectedId\":").append(MiniJson.quote(it)) }
        append(",\"askBeforeEachTrip\":").append(garage.askBeforeEachTrip)
        append(",\"vehicles\":[")
        garage.vehicles.forEachIndexed { i, v ->
            if (i > 0) append(',')
            vehicleJson(v)
        }
        append("]}")
    }

    private fun StringBuilder.vehicleJson(v: GarageVehicle) {
        append('{')
        field("id", v.id, first = true)
        field("name", v.name)
        field("powertrain", v.powertrain.name)
        field("kind", v.kind.name)
        field("make", v.make)
        field("model", v.model)
        v.year?.let { append(",\"year\":").append(it) }
        field("variant", v.variant)
        field("catalogId", v.catalogId)
        v.battery?.let { b ->
            append(",\"battery\":{\"referenceSpeedKmh\":").append(b.referenceSpeedKmh)
            sourced("usableKwh", b.usableKwh) { append(it) }
            sourced("maxAcKw", b.maxAcKw) { append(it) }
            sourced("maxDcKw", b.maxDcKw) { append(it) }
            sourced("manufacturerRangeKm", b.manufacturerRangeKm) { append(it) }
            sourced("consumptionWhKm", b.consumptionWhKm) { append(it) }
            sourced("healthPercent", b.healthPercent) { append(it) }
            sourced("dcCurve", b.dcCurve) { curve ->
                append(curve.points.joinToString(",", "[", "]") { (soc, kw) -> "[$soc,$kw]" })
            }
            append(",\"connectors\":").append(b.connectors.joinToString(",", "[", "]") { MiniJson.quote(it.name) })
            append('}')
        }
        v.fuel?.let { f ->
            append(",\"fuel\":{\"type\":").append(MiniJson.quote(f.fuel.name))
            sourced("tankLiters", f.tankLiters) { append(it) }
            sourced("consumptionL100km", f.consumptionL100km) { append(it) }
            field("hybrid", f.hybrid?.name)
            append('}')
        }
        sourced("massKg", v.massKg) { append(it) }
        if (v.size.isSet) append(",\"size\":").append(VehicleSizeFile.toJson(v.size))
        sourced("tollClass", v.tollClass) { append(MiniJson.quote(it.name)) }
        tariffsJson(v.tariffs)
        field("obdAdapter", v.obdAdapter)
        field("obdProfileId", v.obdProfileId)
        field("heater", v.heater?.name)
        if (v.chargeChoice != ChargeChoicePrefs()) chargeChoiceJson(v.chargeChoice)
        if (v.learned.trips > 0 || v.learned.legacyFactor != null) learnedJson(v.learned)
        if (v.learnedFuel.samples.isNotEmpty()) {
            val rows = v.learnedFuel.samples.map { "[${it.km},${it.realLiters},${it.modelLiters}]" }
            append(",\"learnedFuel\":").append(rows.joinToString(",", "[", "]"))
        }
        if (v.gauge.trips.isNotEmpty()) {
            val rows = v.gauge.trips.map {
                "[${it.hiddenPoints},${it.kwhPerPoint},${it.stepPoints},${it.changeEveryS}]"
            }
            append(",\"gauge\":").append(rows.joinToString(",", "[", "]"))
        }
        append('}')
    }

    /** Learned consumption: engine version and windows since energy-2.0 (older files have neither). */
    private fun StringBuilder.learnedJson(l: LearnedConsumption) {
        append(",\"learned\":{\"factor\":").append(l.factor).append(",\"trips\":").append(l.trips)
        append(",\"km\":").append(l.km).append(",\"measured\":").append(l.measured)
        append(",\"engine\":").append(MiniJson.quote(l.engineVersion))
        l.legacyFactor?.let { append(",\"legacyFactor\":").append(it) }
        samplesJson("samples", l.samples)
        samplesJson("earlier", l.earlier)
        append('}')
    }

    private fun StringBuilder.samplesJson(name: String, samples: List<CalibrationSample>) {
        if (samples.isEmpty()) return
        append(",\"").append(name).append("\":[")
        samples.forEachIndexed { i, s ->
            if (i > 0) append(',')
            append("{\"r\":").append(s.ratio).append(",\"km\":").append(s.km)
            if (s.speedKmh.isFinite()) append(",\"v\":").append(s.speedKmh)
            s.tempC?.takeIf { it.isFinite() }?.let { append(",\"t\":").append(it) }
            s.energyRatio?.takeIf { it.isFinite() }?.let { append(",\"e\":").append(it) }
            s.packTempC?.takeIf { it.isFinite() }?.let { append(",\"b\":").append(it) }
            append(",\"wet\":").append(s.wet).append(",\"m\":").append(s.measured).append('}')
        }
        append(']')
    }

    private fun StringBuilder.chargeChoiceJson(c: ChargeChoicePrefs) {
        fun names(s: Set<String>) = s.sorted().joinToString(",", "[", "]") { MiniJson.quote(it) }
        append(",\"chargeChoice\":{\"strategy\":").append(MiniJson.quote(c.strategy.name))
        c.secondsPerEuro?.let { append(",\"secondsPerEuro\":").append(it) }
        append(",\"preferred\":").append(names(c.preferredNetworks))
        append(",\"avoided\":").append(names(c.avoidedNetworks))
        append(",\"networkPrices\":{")
        c.subscriptions.entries.sortedBy { it.key }.forEachIndexed { i, (k, v) ->
            if (i > 0) append(',')
            append(MiniJson.quote(k)).append(':').append(v)
        }
        append('}')
        c.maxEurPerKwh?.let { append(",\"maxEurPerKwh\":").append(it) }
        c.maxDetourMin?.let { append(",\"maxDetourMin\":").append(it) }
        c.arrivalReservePercent?.let { append(",\"arrivalReservePercent\":").append(it) }
        if (c.strictReserve) append(",\"strictReserve\":true")
        if (c.hideSlow) append(",\"hideSlow\":true")
        if (c.favouriteStations.isNotEmpty()) {
            append(",\"favouriteStations\":")
            append(
                c.favouriteStations.entries.sortedBy { it.key }
                    .joinToString(",", "{", "}") { (id, name) -> "${MiniJson.quote(id)}:${MiniJson.quote(name)}" },
            )
        }
        append('}')
    }

    private fun StringBuilder.tariffsJson(t: EnergyTariffs) {
        append(",\"tariffs\":{\"offPeakShare\":").append(t.offPeakShare)
        sourced("homeEurPerKwh", t.homeEurPerKwh) { append(it) }
        sourced("homeOffPeakEurPerKwh", t.homeOffPeakEurPerKwh) { append(it) }
        sourced("publicAcEurPerKwh", t.publicAcEurPerKwh) { append(it) }
        sourced("publicDcEurPerKwh", t.publicDcEurPerKwh) { append(it) }
        sourced("fuelEurPerLiter", t.fuelEurPerLiter) { append(it) }
        append('}')
    }

    private fun StringBuilder.field(key: String, value: String?, first: Boolean = false) {
        if (value == null) return
        if (!first) append(',')
        append(MiniJson.quote(key)).append(':').append(MiniJson.quote(value))
    }

    private fun <T : Any> StringBuilder.sourced(key: String, s: Sourced<T>?, value: StringBuilder.(T) -> Unit) {
        if (s == null) return
        append(',').append(MiniJson.quote(key)).append(":{\"v\":")
        value(s.value)
        append(",\"p\":").append(MiniJson.quote(s.provenance.name))
        s.source?.let { append(",\"s\":").append(MiniJson.quote(it)) }
        s.asOfMs?.let { append(",\"t\":").append(it) }
        append('}')
    }

    private fun vehicle(m: Map<*, *>): GarageVehicle {
        val powertrain = Powertrain.valueOf(m["powertrain"] as String)
        val battery = (m["battery"] as? Map<*, *>)?.let(::battery)
        val fuel = (m["fuel"] as? Map<*, *>)?.let(::fuel)
        return GarageVehicle(
            id = m["id"] as String,
            name = m["name"] as? String ?: "",
            powertrain = powertrain,
            kind = enumOr(m["kind"], VehicleKind.CAR),
            make = m["make"] as? String,
            model = m["model"] as? String,
            year = (m["year"] as? Double)?.toInt(),
            variant = m["variant"] as? String,
            catalogId = m["catalogId"] as? String,
            // A spec that does not match the powertrain is dropped rather than failing the whole garage.
            battery = battery.takeIf { powertrain.hasBattery } ?: BatterySpec(null).takeIf { powertrain.hasBattery },
            fuel = fuel.takeIf { powertrain.burnsFuel },
            massKg = double(m["massKg"]),
            size = (m["size"] as? Map<*, *>)?.let { sizeOf(it) } ?: VehicleSize(),
            tollClass = sourced(m["tollClass"]) { enumOrNull<TollClass>(it) },
            tariffs = (m["tariffs"] as? Map<*, *>)?.let(::tariffs) ?: EnergyTariffs(),
            obdAdapter = m["obdAdapter"] as? String,
            obdProfileId = m["obdProfileId"] as? String,
            learned = (m["learned"] as? Map<*, *>)?.let(::learned) ?: LearnedConsumption(),
            chargeChoice = (m["chargeChoice"] as? Map<*, *>)?.let(::chargeChoice) ?: ChargeChoicePrefs(),
            heater = (m["heater"] as? String)?.let { enumOrNull<HeaterKind>(it) },
            learnedFuel = learnedFuel(m["learnedFuel"]),
            gauge = gauge(m["gauge"]),
        )
    }

    private fun gauge(raw: Any?): GaugeBehaviour = (raw as? List<*>).orEmpty().fold(GaugeBehaviour()) { known, row ->
        val v = (row as? List<*>)?.mapNotNull { n -> (n as? Double)?.takeIf { it.isFinite() } }
        if (v?.size == GAUGE_TRIP_FIELDS) known.plus(GaugeTrip(v[0], v[1], v[2], v[3])) else known
    }

    private fun learnedFuel(raw: Any?) = LearnedFuel(
        (raw as? List<*>).orEmpty().mapNotNull { row ->
            val v = (row as? List<*>)?.mapNotNull { n -> (n as? Double)?.takeIf { it.isFinite() && it > 0 } }
            v?.takeIf { it.size == FUEL_SAMPLE_FIELDS }?.let { (km, real, model) -> FuelSample(km, real, model) }
        },
    )

    private fun chargeChoice(m: Map<*, *>): ChargeChoicePrefs {
        fun names(raw: Any?) = (raw as? List<*>)?.filterIsInstance<String>()?.toSet().orEmpty()
        fun positive(raw: Any?) = (raw as? Double)?.takeIf { it.isFinite() && it > 0 }
        return ChargeChoicePrefs(
            strategy = enumOr(m["strategy"], ChargeStrategy.BALANCED),
            secondsPerEuro = positive(m["secondsPerEuro"]),
            preferredNetworks = names(m["preferred"]),
            avoidedNetworks = names(m["avoided"]),
            subscriptions = (m["networkPrices"] as? Map<*, *>)?.entries
                ?.mapNotNull { (k, v) -> (k as? String)?.let { key -> positive(v)?.let { key to it } } }
                ?.toMap().orEmpty(),
            maxEurPerKwh = positive(m["maxEurPerKwh"]),
            maxDetourMin = positive(m["maxDetourMin"]),
            arrivalReservePercent = positive(m["arrivalReservePercent"]),
            strictReserve = m["strictReserve"] == true,
            hideSlow = m["hideSlow"] == true,
            favouriteStations = (m["favouriteStations"] as? Map<*, *>)?.entries
                ?.mapNotNull { (id, name) -> (id as? String)?.let { key -> (name as? String)?.let { key to it } } }
                ?.toMap().orEmpty(),
        )
    }

    private fun learned(m: Map<*, *>) = LearnedConsumption(
        factor = (m["factor"] as? Double)?.takeIf { it.isFinite() && it > 0 } ?: 1.0,
        trips = (m["trips"] as? Double)?.toInt() ?: 0,
        km = m["km"] as? Double ?: 0.0,
        measured = m["measured"] == true,
        // Files written before energy-2.0 have no engine: their factor belongs to the Alpha 1-3 model.
        engineVersion = m["engine"] as? String ?: EnergyEngine.LEGACY_VERSION,
        samples = samples(m["samples"]),
        legacyFactor = (m["legacyFactor"] as? Double)?.takeIf { it.isFinite() && it > 0 },
        earlier = samples(m["earlier"]),
    )

    private fun samples(v: Any?) = (v as? List<*>).orEmpty().mapNotNull { (it as? Map<*, *>)?.let(::sample) }

    private fun sample(m: Map<*, *>): CalibrationSample? {
        val ratio = (m["r"] as? Double)?.takeIf { it.isFinite() && it > 0 } ?: return null
        val km = (m["km"] as? Double)?.takeIf { it.isFinite() && it > 0 } ?: return null
        return CalibrationSample(
            ratio = ratio,
            km = km,
            speedKmh = m["v"] as? Double ?: Double.NaN,
            tempC = m["t"] as? Double,
            wet = m["wet"] == true,
            measured = m["m"] == true,
            energyRatio = (m["e"] as? Double)?.takeIf { it.isFinite() && it > 0 },
            packTempC = m["b"] as? Double,
        )
    }

    private fun battery(m: Map<*, *>) = BatterySpec(
        usableKwh = double(m["usableKwh"]),
        maxAcKw = double(m["maxAcKw"]),
        maxDcKw = double(m["maxDcKw"]),
        dcCurve = sourced(m["dcCurve"]) { v ->
            val points = (v as? List<*>)?.mapNotNull { p ->
                val pair = p as? List<*>
                val soc = pair?.getOrNull(0) as? Double
                val kw = pair?.getOrNull(1) as? Double
                if (soc != null && kw != null) soc to kw else null
            }
            points?.let { runCatching { ChargingCurve(it) }.getOrNull() }
        },
        connectors = (m["connectors"] as? List<*>).orEmpty().mapNotNull { enumOrNull<Connector>(it) }.toSet(),
        manufacturerRangeKm = double(m["manufacturerRangeKm"]),
        consumptionWhKm = double(m["consumptionWhKm"]),
        referenceSpeedKmh = m["referenceSpeedKmh"] as? Double ?: BatterySpec.DEFAULT_REFERENCE_SPEED_KMH,
        healthPercent = double(m["healthPercent"]),
    )

    private fun fuel(m: Map<*, *>): FuelSpec? {
        val type = enumOrNull<FuelType>(m["type"]) ?: return null
        val hybrid = enumOrNull<HybridKind>(m["hybrid"])
        return FuelSpec(type, double(m["tankLiters"]), double(m["consumptionL100km"]), hybrid)
    }

    private fun tariffs(m: Map<*, *>) = EnergyTariffs(
        homeEurPerKwh = double(m["homeEurPerKwh"]),
        homeOffPeakEurPerKwh = double(m["homeOffPeakEurPerKwh"]),
        offPeakShare = (m["offPeakShare"] as? Double)?.coerceIn(0.0, 1.0) ?: 0.0,
        publicAcEurPerKwh = double(m["publicAcEurPerKwh"]),
        publicDcEurPerKwh = double(m["publicDcEurPerKwh"]),
        fuelEurPerLiter = double(m["fuelEurPerLiter"]),
    )

    private fun sizeOf(m: Map<*, *>): VehicleSize {
        fun int(key: String) = (m[key] as? Double)?.toInt()?.takeIf { it > 0 }
        return VehicleSize(int("heightCm"), int("widthCm"), int("lengthCm"), int("weightKg"), m["trailer"] == true)
    }

    private fun double(raw: Any?): Sourced<Double>? = sourced(raw) { it as? Double }

    private fun <T : Any> sourced(raw: Any?, value: (Any?) -> T?): Sourced<T>? {
        val m = raw as? Map<*, *> ?: return null
        val v = value(m["v"]) ?: return null
        val provenance = enumOrNull<Provenance>(m["p"]) ?: Provenance.UNKNOWN
        return Sourced(v, provenance, m["s"] as? String, (m["t"] as? Double)?.toLong())
    }

    private inline fun <reified E : Enum<E>> enumOrNull(raw: Any?): E? = enumValues<E>().firstOrNull { it.name == raw }

    private inline fun <reified E : Enum<E>> enumOr(raw: Any?, default: E): E = enumOrNull<E>(raw) ?: default
}
