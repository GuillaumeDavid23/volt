package fr.hexoria.volt.ev

/**
 * Battery level typed by the driver from the dashboard, the fallback when no adapter is available or trusted.
 * Tagged [DataOrigin.MANUAL] and stale after [BatteryState.MANUAL_MAX_AGE_MS]: VoltNav then asks for a new value
 * instead of quietly keeping the old one.
 */
class ManualVehicleDataProvider(private val clock: () -> Long = System::currentTimeMillis) :
    BaseVehicleDataProvider() {
    override fun start() {
        publish(if (lastBattery != null) ConnectionState.CONNECTED else ConnectionState.DISCONNECTED)
    }

    override fun stop() = Unit

    /** Records [socPercent] as read on the dashboard now. */
    fun enter(socPercent: Double) {
        require(socPercent in 0.0..100.0) { "SoC out of range: $socPercent" }
        publish(
            ConnectionState.CONNECTED,
            BatteryState(socPercent, clock(), DataOrigin.MANUAL, source = TelemetrySource.MANUAL),
        )
    }

    /** Restores an entry saved before the app restarted, keeping its original time so its age stays true. */
    fun restore(socPercent: Double, timestampMs: Long) {
        if (socPercent !in 0.0..100.0) return
        publish(
            ConnectionState.CONNECTED,
            BatteryState(socPercent, timestampMs, DataOrigin.MANUAL, source = TelemetrySource.MANUAL),
        )
    }
}
