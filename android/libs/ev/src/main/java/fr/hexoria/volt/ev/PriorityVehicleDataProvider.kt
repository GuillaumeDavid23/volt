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

    @Volatile
    private var running = false

    override fun start() {
        running = true
        sources.forEach {
            it.addListener(listener)
            it.start()
        }
        recompute()
    }

    override fun stop() {
        running = false
        sources.forEach {
            it.removeListener(listener)
            it.stop()
        }
        synchronized(this) { activeSource = null }
        // Stopped: nothing may be read from here until the next start, not even an old reading with its age.
        invalidate()
    }

    /** The source whose reading navigation uses right now, or null. */
    @Volatile
    var activeSource: VehicleDataProvider? = null
        private set

    override fun refresh() {
        if (!running) return
        sources.forEach { it.refresh() } // an estimate's uncertainty grows with time
        recompute()
    }

    @Synchronized
    private fun recompute() {
        if (!running) return
        val now = clock()
        // One read per source: a source may publish while we choose, the choice must use a single value of each.
        val readings = sources.map {
            it to it.lastBattery
        }.filter { (_, b) -> b?.source?.usableForCalculations == true }
        val fresh = readings.firstOrNull { (_, b) -> !b!!.isStale(now) }
        // Nothing fresh: keep the most recent allowed reading so it can be shown with its age, never as current.
        val chosen = fresh ?: readings.maxByOrNull { (_, b) -> b!!.timestampMs }
        update(chosen?.first, chosen?.second, linkState())
    }

    /** Publishes only on change: [refresh] runs on every read and listeners must not loop on it. */
    private fun update(active: VehicleDataProvider?, battery: BatteryState?, state: ConnectionState) {
        val current = snapshot
        if (active === activeSource && state == current.state && battery === current.battery) return
        activeSource = active
        // No allowed reading left (sources cleared, vehicle changed): drop ours too instead of keeping an old one.
        if (battery == null) invalidate(state) else publish(state, battery)
    }

    /** The link state is the first source's (the adapter): a typed value does not mean "connected to the car". */
    private fun linkState() = sources.firstOrNull()?.connectionState ?: ConnectionState.DISCONNECTED
}
