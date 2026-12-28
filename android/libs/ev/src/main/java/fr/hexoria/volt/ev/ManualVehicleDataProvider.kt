package fr.hexoria.volt.ev

/**
 * Battery level typed by the driver from the dashboard, the fallback when no adapter is available or trusted.
 * Tagged [DataOrigin.MANUAL]. Parked, an entry holds [BatteryState.MANUAL_MAX_AGE_MS]. While driving the battery
 * drains, so the entry holds only as long as it takes to use [DRIFT_BUDGET_PERCENT] of the battery ([setDriving]).
 * The estimate that follows it ([SocEstimator]) then goes on from there.
 */
class ManualVehicleDataProvider(private val clock: () -> Long = System::currentTimeMillis) :
    BaseVehicleDataProvider() {
    @Volatile
    private var drivingBudgetMs: Long? = null

    /** Battery health the driver gave for this vehicle, %: carried by every typed level, null when unknown. */
    @Volatile
    var healthPercent: Double? = null

    override fun start() {
        publish(if (lastBattery != null) ConnectionState.CONNECTED else ConnectionState.DISCONNECTED)
    }

    override fun stop() = Unit

    /** Records [socPercent] as read on the dashboard now. */
    @Synchronized
    fun enter(socPercent: Double) {
        require(socPercent in 0.0..100.0) { "SoC out of range: $socPercent" }
        val now = clock()
        publish(ConnectionState.CONNECTED, reading(socPercent, now, drivingBudgetMs?.let { now + it }))
    }

    /**
     * Restores an entry saved before the app restarted, keeping its original time and validity so a restart never
     * lengthens it. An expired entry comes back stale, shown with its age.
     */
    @Synchronized
    @JvmOverloads
    fun restore(socPercent: Double, timestampMs: Long, validUntilMs: Long? = null) {
        if (socPercent !in 0.0..100.0) return
        publish(ConnectionState.CONNECTED, reading(socPercent, timestampMs, validUntilMs))
    }

    /** Forgets the entry (another vehicle was selected). */
    @Synchronized
    fun clear() = invalidate()

    /**
     * Driving started ([budgetMs] from [drivingBudgetMs]) or stopped (null). Starting shortens the current entry's
     * validity; stopping does not lengthen it back, since what was used meanwhile is unknown.
     */
    @Synchronized
    fun setDriving(budgetMs: Long?) {
        drivingBudgetMs = budgetMs
        val b = lastBattery ?: return
        if (budgetMs == null) return
        val until = maxOf(clock(), b.timestampMs) + budgetMs
        if (b.validUntilMs != null && b.validUntilMs <= until) return
        publish(connectionState, b.copy(validUntilMs = until))
    }

    private fun reading(soc: Double, ts: Long, validUntil: Long?) = BatteryState(
        soc,
        ts,
        DataOrigin.MANUAL,
        source = TelemetrySource.MANUAL,
        validUntilMs = validUntil,
        trust = DataTrust.TYPED_BY_DRIVER,
        sohPercent = healthPercent,
        sohGiven = healthPercent != null,
    )

    companion object {
        /**
         * Battery share a typed value may drift by before it is treated as stale and [SocEstimator] takes over. With
         * 5 % the driver read « 90 % » for 20 km of motorway, then « 76 % » at once.
         */
        const val DRIFT_BUDGET_PERCENT = 1.0

        private const val MS_PER_HOUR = 3_600_000.0

        /**
         * Time needed to use [DRIFT_BUDGET_PERCENT] of [usableCapacityKwh] at [drivingPowerKw] (the estimator's
         * power at a brisk pace), capped at [BatteryState.MANUAL_MAX_AGE_MS]. Null for unusable inputs.
         */
        @JvmStatic
        fun drivingBudgetMs(usableCapacityKwh: Double, drivingPowerKw: Double): Long? {
            if (!(usableCapacityKwh > 0) || !(drivingPowerKw > 0)) return null
            val hours = usableCapacityKwh * DRIFT_BUDGET_PERCENT / 100 / drivingPowerKw
            return minOf((hours * MS_PER_HOUR).toLong(), BatteryState.MANUAL_MAX_AGE_MS)
        }
    }
}
