package fr.hexoria.volt.ev.garage

import fr.hexoria.volt.ev.Connector
import fr.hexoria.volt.ev.VehicleProfile

/** Ready-made garage entries and the rule that feeds the existing electric engines. */
object GarageEntries {
    /** Catalogue offered when adding a vehicle until the open catalogues are imported (ALPHA3_PLAN.md A3-2). */
    @JvmStatic
    fun catalogue(): List<VehicleProfile> = VehicleProfile.ALL

    /**
     * Electric vehicle typed by the driver. Only the usable capacity is required. A missing consumption or peak DC
     * power gets a cautious default marked [Provenance.ESTIMATED], so the driver sees it is a guess and can fix it.
     */
    @JvmStatic
    @JvmOverloads
    fun manualElectric(
        id: String,
        name: String,
        usableKwh: Double,
        consumptionWhKm: Double? = null,
        maxDcKw: Double? = null,
    ): GarageVehicle {
        require(usableKwh > 0) { "Usable capacity must be positive" }
        return GarageVehicle(
            id = id,
            name = name,
            powertrain = Powertrain.ELECTRIC,
            battery = BatterySpec(
                usableKwh = Sourced.manual(usableKwh),
                maxDcKw = maxDcKw?.let { Sourced.manual(it) } ?: Sourced.estimated(DEFAULT_DC_KW, DEFAULT_SOURCE),
                connectors = setOf(Connector.CCS, Connector.TYPE2),
                consumptionWhKm = consumptionWhKm?.let { Sourced.manual(it) }
                    ?: Sourced.estimated(DEFAULT_CONSUMPTION_WH_KM, DEFAULT_SOURCE),
            ),
        )
    }

    /** Combustion or self-charging hybrid vehicle typed by the driver; consumption optional (cost unknown then). */
    @JvmStatic
    @JvmOverloads
    fun manualFuel(
        id: String,
        name: String,
        powertrain: Powertrain,
        fuel: FuelType,
        liters100km: Double? = null,
    ): GarageVehicle {
        require(powertrain.burnsFuel && !powertrain.hasBattery) { "Not a fuel-only powertrain: $powertrain" }
        return GarageVehicle(
            id = id,
            name = name,
            powertrain = powertrain,
            fuel = FuelSpec(fuel, consumptionL100km = liters100km?.let { Sourced.manual(it) }),
        )
    }

    /**
     * Plug-in hybrid typed by the driver. Without its capacity everything is counted on fuel, and said so.
     *
     * @param liters100km once the battery is empty: the official figure assumes a charge every day.
     */
    @JvmStatic
    fun manualPlugIn(
        id: String,
        name: String,
        fuel: FuelType,
        usableKwh: Double? = null,
        liters100km: Double? = null,
    ): GarageVehicle = GarageVehicle(
        id = id,
        name = name,
        powertrain = Powertrain.PLUG_IN_HYBRID,
        battery = BatterySpec(
            usableKwh = usableKwh?.let { Sourced.manual(it) },
            connectors = setOf(Connector.TYPE2),
        ),
        fuel = FuelSpec(fuel, consumptionL100km = liters100km?.let { Sourced.manual(it) }),
    )

    /**
     * Energy profile the battery estimates, range and charge planning use: [legacy] with an empty garage (VoltNav
     * as before the garage), the selected vehicle's profile when it is electric, null when it is not (no battery
     * figures are shown for a petrol car) or when a required figure is unknown.
     */
    @JvmStatic
    fun energyProfile(garage: Garage, legacy: VehicleProfile): VehicleProfile? {
        val vehicle = garage.selected ?: return legacy
        if (!vehicle.powertrain.hasBattery) return null
        return vehicle.toEnergyProfile()
    }

    /** The same for what follows the battery level: a plug-in hybrid has one too ([GarageVehicle.batteryProfile]). */
    @JvmStatic
    fun batteryProfile(garage: Garage, legacy: VehicleProfile): VehicleProfile? =
        garage.selected.let { if (it == null) legacy else it.batteryProfile() }

    /** Typical European compact EV consumption at 90 km/h; a guess shown as such. */
    const val DEFAULT_CONSUMPTION_WH_KM = 170.0

    /** Nearly every EV sold in Europe since 2020 charges at 50 kW or more on DC. */
    const val DEFAULT_DC_KW = 50.0
    const val DEFAULT_SOURCE = "cautious VoltNav default"
}
