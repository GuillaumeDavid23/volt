package fr.hexoria.volt.ev

/**
 * Combines several sources (OBD2, Android Auto car data, manual entry, simulator) into the one provider the rest of
 * VoltNav reads. The first source, in the given order, with a fresh reading allowed for calculations wins; when none
 * has one, the most recent allowed reading is kept so it can be shown with its age. Readings from sources not allowed
 * for calculations ([TelemetrySource.usableForCalculations]) are never forwarded.
 *
 * Not wired in the app yet: today a single source is configured at a time. It exists so new sources plug in without
 * touching the consumers of [VoltVehicle].
 */
class PriorityVehicleDataProvider(
    private val sources: List<VehicleDataProvider>,
    private val clock: () -> Long = System::currentTimeMillis,
) : BaseVehicleDataProvider() {
    private val listener = VehicleDataProvider.Listener { _, _ -> recompute() }

    override fun start() {
        sources.forEach {
            it.addListener(listener)
            it.start()
        }
        recompute()
    }

    override fun stop() {
        sources.forEach {
            it.removeListener(listener)
            it.stop()
        }
        publish(ConnectionState.DISCONNECTED)
    }

    @Synchronized
    private fun recompute() {
        val now = clock()
        val allowed = sources.filter { s -> s.lastBattery?.source?.usableForCalculations != false }
        val fresh = allowed.firstOrNull { s -> s.lastBattery?.let { !it.isStale(now) } == true }
        val chosen = fresh ?: allowed.filter { it.lastBattery != null }.maxByOrNull { it.lastBattery!!.timestampMs }
        val battery = chosen?.lastBattery?.takeIf { it.source.usableForCalculations }
        val state = fresh?.connectionState ?: sources.map { it.connectionState }.maxByOrNull { it.rank() }
            ?: ConnectionState.DISCONNECTED
        if (battery == null || lastBattery == null || battery.timestampMs >= lastBattery!!.timestampMs) {
            publish(state, battery)
        } else {
            publish(state)
        }
    }

    private fun ConnectionState.rank() = when (this) {
        ConnectionState.CONNECTED -> 3
        ConnectionState.VEHICLE_ASLEEP -> 2
        ConnectionState.CONNECTING -> 1
        ConnectionState.DISCONNECTED -> 0
    }
}
