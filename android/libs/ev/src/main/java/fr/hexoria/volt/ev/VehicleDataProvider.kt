package fr.hexoria.volt.ev

enum class ConnectionState { DISCONNECTED, CONNECTING, CONNECTED, VEHICLE_ASLEEP }

/** Source of live vehicle data: OBD2 adapter, or the simulator in tests. */
interface VehicleDataProvider {
    fun interface Listener {
        fun onUpdate(state: ConnectionState, battery: BatteryState?)
    }

    val connectionState: ConnectionState

    /** Last good reading, kept after a disconnection so the UI can show it with its age. */
    val lastBattery: BatteryState?

    fun addListener(listener: Listener)

    fun removeListener(listener: Listener)

    fun start()

    fun stop()

    /** Re-evaluates time-dependent choices (a source going stale). Called before every read by [VoltVehicle]. */
    fun refresh() = Unit
}

/** Listener bookkeeping shared by providers. */
abstract class BaseVehicleDataProvider : VehicleDataProvider {
    private val listeners = java.util.concurrent.CopyOnWriteArrayList<VehicleDataProvider.Listener>()

    @Volatile
    final override var connectionState: ConnectionState = ConnectionState.DISCONNECTED
        private set

    @Volatile
    final override var lastBattery: BatteryState? = null
        private set

    override fun addListener(listener: VehicleDataProvider.Listener) {
        listeners.add(listener)
        listener.onUpdate(connectionState, lastBattery)
    }

    override fun removeListener(listener: VehicleDataProvider.Listener) {
        listeners.remove(listener)
    }

    protected fun publish(state: ConnectionState, battery: BatteryState? = lastBattery) {
        connectionState = state
        if (battery != null) lastBattery = battery
        listeners.forEach { it.onUpdate(state, lastBattery) }
    }
}

/**
 * Fake car for development and tests. Every value is tagged [DataOrigin.SIMULATED] so it can never be
 * mistaken for a measure. [tick] drains the battery as if driving at [consumptionKw].
 */
class SimulatedVehicleDataProvider(
    private var socPercent: Double = 65.0,
    private val usableCapacityKwh: Double = VehicleProfile.PEUGEOT_E208_2020.usableCapacityKwh,
    private val consumptionKw: Double = 15.0,
    private val clock: () -> Long = System::currentTimeMillis,
) : BaseVehicleDataProvider() {
    override fun start() {
        publish(ConnectionState.CONNECTED, snapshot())
    }

    override fun stop() {
        publish(ConnectionState.DISCONNECTED)
    }

    fun tick(elapsedS: Double) {
        socPercent = (socPercent - consumptionKw * elapsedS / 3600 / usableCapacityKwh * 100).coerceIn(0.0, 100.0)
        publish(ConnectionState.CONNECTED, snapshot())
    }

    private fun snapshot() = BatteryState(
        socPercent = socPercent,
        timestampMs = clock(),
        origin = DataOrigin.SIMULATED,
        energyKwh = socPercent / 100 * usableCapacityKwh,
        source = TelemetrySource.SIMULATOR,
    )
}
