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

/** A link state and the battery reading that goes with it, read together so they never come from two updates. */
data class TelemetrySnapshot(val state: ConnectionState, val battery: BatteryState?)

/** Listener bookkeeping shared by providers. */
abstract class BaseVehicleDataProvider : VehicleDataProvider {
    private val listeners = java.util.concurrent.CopyOnWriteArrayList<VehicleDataProvider.Listener>()

    @Volatile
    private var current = TelemetrySnapshot(ConnectionState.DISCONNECTED, null)

    /** State and battery from the same update. Prefer it to reading [connectionState] then [lastBattery]. */
    val snapshot: TelemetrySnapshot get() = current

    final override val connectionState: ConnectionState get() = current.state

    final override val lastBattery: BatteryState? get() = current.battery

    override fun addListener(listener: VehicleDataProvider.Listener) {
        listeners.add(listener)
        val s = current
        listener.onUpdate(s.state, s.battery)
    }

    override fun removeListener(listener: VehicleDataProvider.Listener) {
        listeners.remove(listener)
    }

    /** Publishes [state] with [battery]; a null [battery] keeps the previous reading (shown with its age). */
    protected fun publish(state: ConnectionState, battery: BatteryState? = null) {
        val s = synchronized(this) { TelemetrySnapshot(state, battery ?: current.battery).also { current = it } }
        listeners.forEach { it.onUpdate(s.state, s.battery) }
    }

    /** Drops the kept reading: it no longer describes this vehicle (source stopped, vehicle changed). */
    protected fun invalidate(state: ConnectionState = ConnectionState.DISCONNECTED) {
        val s = synchronized(this) { TelemetrySnapshot(state, null).also { current = it } }
        listeners.forEach { it.onUpdate(s.state, s.battery) }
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
        publish(ConnectionState.CONNECTED, reading())
    }

    override fun stop() {
        publish(ConnectionState.DISCONNECTED)
    }

    fun tick(elapsedS: Double) {
        socPercent = (socPercent - consumptionKw * elapsedS / 3600 / usableCapacityKwh * 100).coerceIn(0.0, 100.0)
        publish(ConnectionState.CONNECTED, reading())
    }

    private fun reading() = BatteryState(
        socPercent = socPercent,
        timestampMs = clock(),
        origin = DataOrigin.SIMULATED,
        energyKwh = socPercent / 100 * usableCapacityKwh,
        source = TelemetrySource.SIMULATOR,
        trust = DataTrust.SIMULATED,
    )
}
