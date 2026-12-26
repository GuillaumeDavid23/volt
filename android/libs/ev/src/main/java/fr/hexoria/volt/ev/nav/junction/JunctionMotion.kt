package fr.hexoria.volt.ev.nav.junction

import kotlin.math.abs

/**
 * What moves in the junction view between two positions, which come once a second: the car goes on at its speed,
 * the view opens from the flat map and closes back to it. Times are in seconds, distances in meters.
 */
class JunctionMotion(private val animated: Boolean = true) {
    var distance = 0f
        private set
    var opening = 0f
        private set
    var phase = 0f
        private set
    private var target = 0f
    private var speed = 0f
    private var open = false
    private var started = false

    /** True when the view has nothing left to show. */
    val closed: Boolean get() = !open && opening <= 0f

    /** True when the next image would be the same: no need to draw. */
    val still: Boolean get() = (!animated || speed < STOPPED) && opening == (if (open) 1f else 0f) && settled

    private val settled: Boolean get() = abs(target - distance) < 0.05f

    fun onPosition(metersToFork: Float, metersPerSecond: Float) {
        target = metersToFork
        speed = metersPerSecond.coerceIn(0f, MAX_SPEED)
        // The first position, or a jump: no slide from a place where the car never was.
        if (!started || abs(target - distance) > JUMP) distance = target
        started = true
        open = true
        if (!animated) {
            distance = target
            opening = 1f
        }
    }

    /** The fork is passed, or the guidance has something else to say. */
    fun close() {
        open = false
        if (!animated) opening = 0f
    }

    /** Back to the start, for another junction. */
    fun reset() {
        started = false
        open = false
        opening = 0f
    }

    fun step(seconds: Float) {
        if (!animated) return
        val dt = seconds.coerceIn(0f, 0.1f)
        target -= speed * dt
        distance += -speed * dt + (target - (distance - speed * dt)) * (dt / CATCH_UP_S).coerceAtMost(1f)
        opening = (opening + (if (open) dt else -dt) / OPENING_S).coerceIn(0f, 1f)
        // The arrows run a little faster than the car, and stop with it.
        if (speed >= STOPPED) phase = (phase + dt * ARROWS_PER_S) % 1f
    }

    private companion object {
        const val STOPPED = 0.8f
        const val MAX_SPEED = 60f
        const val JUMP = 60f
        const val CATCH_UP_S = 0.5f
        const val OPENING_S = 0.8f
        const val ARROWS_PER_S = 0.9f
    }
}
