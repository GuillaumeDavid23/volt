package fr.hexoria.volt.ev.smart

import fr.hexoria.volt.ev.EnergyConsumptionEstimator
import fr.hexoria.volt.ev.PlannerPreferences
import fr.hexoria.volt.ev.VehicleProfile
import fr.hexoria.volt.ev.charge.ChargePricing
import fr.hexoria.volt.ev.charge.ChargeTariffPack
import fr.hexoria.volt.ev.cost.EnergyTariffs
import fr.hexoria.volt.ev.cost.TariffDefaults
import fr.hexoria.volt.ev.energy.EnergyEnvironment
import fr.hexoria.volt.ev.energy.EnergyParamsCatalog
import fr.hexoria.volt.ev.energy.PhysicsEnergyModel
import fr.hexoria.volt.ev.energy.TripEnergyPlanner
import fr.hexoria.volt.ev.energy.WeatherField
import fr.hexoria.volt.ev.energy.WeatherPoint
import fr.hexoria.volt.ev.garage.FuelType
import fr.hexoria.volt.ev.garage.GarageEntries
import fr.hexoria.volt.ev.garage.GarageVehicle
import fr.hexoria.volt.ev.garage.Powertrain
import fr.hexoria.volt.ev.garage.Sourced
import fr.hexoria.volt.ev.garage.VehicleCatalog
import java.io.File
import java.util.zip.GZIPInputStream

/** Weather of a whole trip. The temperature is « read on the car » when there is no forecast. */
data class Sky(val tempC: Double, val windMps: Double = 0.0, val windFromDeg: Double = 0.0, val rainMmH: Double = 0.0) {
    fun environment(): EnergyEnvironment {
        val hours = (0..30).map {
            val at = DEPART_MS + it * HOUR_MS
            val (lat, lon) = SmartCorpus.WEATHER_LAT to SmartCorpus.WEATHER_LON
            WeatherPoint(lat, lon, at, tempC, windMps, windFromDeg, rainMmH, DEPART_MS)
        }
        return EnergyEnvironment(WeatherField(hours, DEPART_MS), departureMs = DEPART_MS)
    }

    companion object {
        /** 13/04/2027 12:00 UTC, as the tolls of the corpus. */
        const val DEPART_MS = 1_807_617_600_000L
        const val HOUR_MS = 3_600_000L
        val MILD = Sky(15.0)
        val FREEZING = Sky(-5.0)
        val HOT = Sky(35.0)
        val WINDY = Sky(10.0, windMps = 10.0, windFromDeg = 200.0)
        val WET = Sky(8.0, rainMmH = 4.0)
    }
}

/** The cars of the campaign: VoltNav's own profiles and entries of the bundled catalogue, nothing made up. */
object SmartCars {
    private val assets = File("../../app/src/main/assets/volt")
    private val catalog by lazy { VehicleCatalog.parse(File(assets, "vehicle_catalog.json").readText()) }
    private val tariffPack by lazy {
        GZIPInputStream(File(assets, "charge_tariffs.tsv.gz").inputStream()).bufferedReader()
            .use(ChargeTariffPack::parse)
    }

    private fun entry(id: String): GarageVehicle = VehicleCatalog.toVehicle(catalog.entries.first { it.id == id }, id)

    private fun electric(id: String): VehicleProfile = checkNotNull(entry(id).toEnergyProfile()) { id }

    val E208: VehicleProfile = VehicleProfile.PEUGEOT_E208_2020
    val KONA: VehicleProfile = VehicleProfile.HYUNDAI_KONA_SX2_48
    val SPRING by lazy { electric("openev:dacia/spring/2024/spring") }
    val MEGANE by lazy { electric("openev:renault/megane_e_tech/2024/megane_e_tech") }
    val IONIQ by lazy { electric("openev:hyundai/ioniq_5/2024/ioniq_5") }
    val MODEL_3 by lazy { electric("openev:tesla/model_3/2024/model_3_long_range") }
    val ELECTRIC by lazy { listOf(E208, KONA, SPRING, MEGANE, IONIQ, MODEL_3) }

    /** French pump prices of the autumn of 2026, typed by the driver here. */
    private val petrolPrice = EnergyTariffs(fuelEurPerLiter = Sourced.manual(1.75))
    private val dieselPrice = EnergyTariffs(fuelEurPerLiter = Sourced.manual(1.65))
    val PETROL by lazy { entry("ademe:peugeot|208|208 (101ch)|petrol|sp95_e10").copy(tariffs = petrolPrice) }
    val DIESEL by lazy { entry("ademe:peugeot|208|208 (102ch)|diesel|diesel").copy(tariffs = dieselPrice) }
    val HYBRID by lazy { entry("ademe:renault|captur|captur (94ch+24kw)|hybrid|sp95_e10").copy(tariffs = petrolPrice) }
    val PLUG_IN by lazy {
        GarageEntries.manualPlugIn("phev", "Plug-in", FuelType.SP95_E10, usableKwh = 9.0, liters100km = 6.0)
            .copy(tariffs = TariffDefaults.filled(petrolPrice))
    }
    val FUEL by lazy { listOf(PETROL, DIESEL, HYBRID, PLUG_IN) }

    val HOME = TariffDefaults.filled(EnergyTariffs())

    @Suppress("LongParameterList")
    fun electricStudy(
        car: VehicleProfile,
        percent: Double,
        sky: Sky = Sky.MILD,
        tariffs: EnergyTariffs = HOME,
        prefs: PlannerPreferences = PlannerPreferences(),
        healthPercent: Double = 100.0,
    ): ElectricStudy {
        val aged = car.copy(usableCapacityKwh = car.usableCapacityKwh * healthPercent / 100)
        val estimator = EnergyConsumptionEstimator(
            aged,
            physics = PhysicsEnergyModel(EnergyParamsCatalog.forProfile(aged, aged.id)),
            environment = sky.environment(),
        )
        val pricing = ChargePricing(
            tariffOf = { station, minute -> tariffPack.tariff(station.id, minute) },
            fallback = tariffs,
            usualOf = { tariffPack.usual(it.id, it.maxPowerKw) },
        )
        // A Tuesday at 14:00 in France.
        val priced = prefs.copy(pricing = pricing, departureWeekday = 2, departureMinuteOfDay = 14 * 60)
        return ElectricStudy(aged, estimator, percent, priced, tariffs)
    }

    fun fuelStudy(car: GarageVehicle, sky: Sky = Sky.MILD, percent: Double? = null): FuelStudy {
        val battery = car.batteryProfile()?.takeIf { car.powertrain == Powertrain.PLUG_IN_HYBRID }
        val estimator = battery?.let {
            EnergyConsumptionEstimator(
                it,
                physics = PhysicsEnergyModel(EnergyParamsCatalog.forProfile(it)),
                environment = sky.environment(),
            )
        }
        val planner = TripEnergyPlanner(car, sky.environment(), estimator, battery?.usableCapacityKwh, car.tariffs)
        return FuelStudy(planner, tank = Sourced.manual(35.0), batteryPercent = percent)
    }
}
