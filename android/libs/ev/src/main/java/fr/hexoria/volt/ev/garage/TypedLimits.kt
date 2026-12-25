package fr.hexoria.volt.ev.garage

/** What a figure typed in the garage can be, in the unit of its field: outside of it the driver mistyped. */
object TypedLimits {
    val USABLE_KWH = 1.0..250.0
    val KWH_PER_100KM = 4.0..60.0
    val DC_KW = 1.0..1000.0
    val AC_KW = 1.0..50.0
    val RANGE_KM = 1.0..1500.0
    val HEALTH_PERCENT = GarageVehicle.PLAUSIBLE_HEALTH
    val LITERS_PER_100KM = 0.2..40.0
    val TANK_LITERS = 5.0..300.0
}
