package fr.hexoria.volt.ev

/**
 * Combines several sources (OBD2, Android Auto car data, manual entry, simulator) into the one provider the rest of
 * VoltNav reads. The first source, in the given order, with a fresh reading allowed for calculations wins; when none
 * has one, the most recent allowed reading is kept so it can be shown with its age. Readings from sources not allowed
 * for calculations ([TelemetrySource.usableForCalculations]) are never forwarded.
 *
 * The app chains the OBD2 adapter (or its simulator) and the manual entry. Android Auto car data (PR #7) can be added
 * as a [TelemetrySource.CAR_HOST] source: it is displayed elsewhere, never forwarded here.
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

    /** The source whose reading navigation uses right now, or null. */
    @Volatile
    var activeSource: VehicleDataProvider? = null
        private set

    override fun refresh() = recompute()

    @Synchronized
    private fun recompute() {
        val now = clock()
        val allowed = sources.filter { s -> s.lastBattery?.source?.usableForCalculations == true }
        val fresh = allowed.firstOrNull { s -> !s.lastBattery!!.isStale(now) }
        if (fresh != null) {
            update(fresh, linkState())
            return
        }
        // Nothing fresh: keep the most recent allowed reading so it can be shown with its age, never as current.
        update(allowed.maxByOrNull { it.lastBattery!!.timestampMs }, linkState())
    }

    /** Publishes only on change: [refresh] runs on every read and listeners must not loop on it. */
    private fun update(active: VehicleDataProvider?, state: ConnectionState) {
        val battery = active?.lastBattery
        val sameBattery = battery == null || battery === lastBattery
        if (active === activeSource && state == connectionState && sameBattery) return
        activeSource = active
        publish(state, battery)
    }

    /** The link state is the first source's (the adapter): a typed value does not mean "connected to the car". */
    private fun linkState() = sources.firstOrNull()?.connectionState ?: ConnectionState.DISCONNECTED
}
