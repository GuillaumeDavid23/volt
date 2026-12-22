package fr.hexoria.volt.ev.range

/**
 * Turns what one car's engine computer reports into litres, over one uninterrupted connection: a tank level steady
 * enough to show, and samples of real consumption to learn from. One instance per vehicle, never shared.
 *
 * A float in a moving tank swings by several points in bends and slopes, so a level is a median, never one reading.
 *
 * @param capacityLiters tank size; null leaves the level a percentage nobody can turn into litres.
 * @param learns false for a plug-in hybrid: its share of electric driving would pass for a frugal engine.
 */
class FuelMeter(private val capacityLiters: Double?, private val learns: Boolean) {
    private val levels = ArrayDeque<Double>()

    private var rate: Pair<Long, Double>? = null
    private var hasRate = false
    private var burnt = 0.0
    private var burntHours = 0.0
    private var byRate = Window()

    private var anchor: Double? = null
    private var lowest = 0.0
    private var byLevel = Window()

    private class Window(var km: Double = 0.0, var liters: Double = 0.0, var model: Double = 0.0) {
        fun sample() = FuelSample(km, liters, model)
    }

    /** Median percentage of the last readings, null until there are enough. */
    private val steady: Double?
        get() = levels.takeIf { it.size >= MIN_READINGS }?.sorted()?.let { it[it.size / 2] }

    /** One tank reading; litres in the tank once steady. */
    fun onLevel(percent: Double): Double? {
        levels.addLast(percent)
        if (levels.size > MAX_READINGS) levels.removeFirst()
        val now = steady ?: return null
        if (anchor == null || now > lowest + REFUEL_POINTS) {
            anchor = now
            lowest = now
            byLevel = Window()
        }
        lowest = minOf(lowest, now)
        return capacityLiters?.let { now / PERCENT * it }
    }

    fun onRate(litersPerHour: Double, atMs: Long) {
        hasRate = true
        val before = rate
        rate = atMs to litersPerHour
        val dt = atMs - (before?.first ?: return)
        if (dt !in 1..MAX_GAP_MS) return
        burnt += (before.second + litersPerHour) / 2 * dt / MS_PER_H
        burntHours += dt / MS_PER_H
    }

    /**
     * [km] just driven in [hours], for which the model alone gives [modelLiters]. Returns a sample when enough real
     * litres were measured: from the flow when the car gives it, else from a large drop of the tank.
     */
    fun drove(km: Double, hours: Double, modelLiters: Double): FuelSample? {
        val liters = burnt
        val covered = burntHours / hours
        burnt = 0.0
        burntHours = 0.0
        if (!learns) return null
        return if (hasRate) flowSample(km, liters, covered, modelLiters) else levelSample(km, modelLiters)
    }

    private fun flowSample(km: Double, liters: Double, covered: Double, modelLiters: Double): FuelSample? {
        // A stretch the flow did not follow from end to end is left out of both sides.
        if (covered !in MIN_COVERED..MAX_COVERED) return null
        byRate.km += km
        byRate.liters += liters
        byRate.model += modelLiters
        if (byRate.km < FLOW_SAMPLE_KM) return null
        return byRate.sample().also { byRate = Window() }
    }

    private fun levelSample(km: Double, modelLiters: Double): FuelSample? {
        val from = anchor ?: return null
        val now = steady ?: return null
        byLevel.km += km
        byLevel.model += modelLiters
        val capacity = capacityLiters ?: return null
        if (from - now < LEVEL_DROP_POINTS) return null
        byLevel.liters = (from - now) / PERCENT * capacity
        anchor = now
        lowest = now
        return byLevel.sample().also { byLevel = Window() }
    }

    /** The link dropped, or the driver just gave the level (a stop at the pump): nothing before counts any more. */
    fun interrupt() {
        levels.clear()
        rate = null
        burnt = 0.0
        burntHours = 0.0
        byRate = Window()
        anchor = null
        byLevel = Window()
    }

    companion object {
        const val MIN_READINGS = 3

        /** 3.5 min of readings every 30 s. */
        const val MAX_READINGS = 7

        /** A tank that rises by this was filled. */
        const val REFUEL_POINTS = 5.0

        /** A float is only good to a few points: a quarter of a tank keeps that under about a tenth. */
        const val LEVEL_DROP_POINTS = 25.0
        const val FLOW_SAMPLE_KM = 25.0
        const val MIN_COVERED = 0.85
        const val MAX_COVERED = 1.15
        private const val MAX_GAP_MS = 10_000L
        private const val MS_PER_H = 3_600_000.0
        private const val PERCENT = 100.0
    }
}
