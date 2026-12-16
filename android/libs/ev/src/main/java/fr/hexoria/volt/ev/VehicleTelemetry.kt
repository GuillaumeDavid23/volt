package fr.hexoria.volt.ev

/**
 * Immutable view of the vehicle data at [atMs], built from a single read of the provider by [VoltVehicle.snapshot].
 * Every field comes from the same [battery], so a screen never mixes the origin of one reading with the estimate of
 * another. See docs/volt/TELEMETRY.md.
 *
 * @param connection link state published together with [battery] (for OBD2, the adapter's).
 * @param battery last reading, possibly stale: show it with its age, never as current, when [usable] is false.
 * @param usable whether [battery] may feed calculations (allowed source, not stale).
 * @param arrival arrival estimate computed from [battery], null outside navigation or when [usable] is false.
 * @param rangeKm range estimate from [battery], null when [usable] is false.
 * @param vehicle consumption model used for [arrival] and [rangeKm].
 */
data class VehicleTelemetry(
    val atMs: Long,
    val status: TelemetryStatus,
    val connection: ConnectionState,
    val battery: BatteryState?,
    val usable: Boolean,
    val arrival: ArrivalEstimate?,
    val rangeKm: Double?,
    val vehicle: VehicleProfile,
) {
    /** Where the reading comes from (OBD2, manual, simulator…), or null without one. */
    val source: TelemetrySource? get() = battery?.source

    /** How far the reading was checked, or null without one. */
    val trust: DataTrust? get() = battery?.trust

    /** Origin of the reading used for [arrival] and [rangeKm], or null when nothing usable. */
    val origin: DataOrigin? get() = battery?.takeIf { usable }?.origin

    /** Age of [battery] at [atMs], or null without a reading. */
    val ageMs: Long? get() = battery?.ageMs(atMs)

    /** Whether [battery] is a live value read from the car (not simulated, typed, stale or display-only). */
    val measured: Boolean get() = usable && battery?.origin == DataOrigin.MEASURED
}
