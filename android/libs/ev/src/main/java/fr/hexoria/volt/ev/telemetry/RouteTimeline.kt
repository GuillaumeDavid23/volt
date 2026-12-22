package fr.hexoria.volt.ev.telemetry

/**
 * Delays of one route request, on a monotonic clock ([clockMs], SystemClock.elapsedRealtime on the phone), from the
 * driver's request to:
 * - the first route on the map (`route_ms`);
 * - the first EV plan, checked on the route through its chargers or not (`plan_ms`, `plan_verified`);
 * - the plans of every route variant (`variants_ms`).
 *
 * One [TelemetryTypes.ROUTE_BUILT] record per request, sent once the plan and the variants are known, or when the
 * request ends otherwise: `outcome` = [READY], [SUPERSEDED] (a new request before the end), [FAILED] or [NAVIGATING]
 * (the driver started before the end). The rebuilds VoltNav makes itself, through the chargers it chose, belong to the
 * same request ([internalRebuild]); `builds` counts them all. `cold` marks the first request of the process, whose
 * delays include loading the maps and the routing graph.
 *
 * Measures, never estimates; nothing about the places themselves (no coordinates, no names).
 */
class RouteTimeline(private val clockMs: () -> Long, private val emit: (Map<String, Any?>) -> Unit) {
    private var startMs: Long? = null
    private var routeMs: Long? = null
    private var planMs: Long? = null
    private var variantsMs: Long? = null
    private var builds = 0
    private var stops: Int? = null
    private var verified: Boolean? = null
    private var variants: Int? = null
    private var routeKm: Double? = null
    private var cold = true
    private var anyRequest = false
    private var internalPending = false

    /** True between a request and its record. */
    val open: Boolean get() = startMs != null

    /** A route build starts: a new request unless VoltNav announced its own rebuild just before. */
    fun buildStarted() {
        if (internalPending && open) {
            internalPending = false
            return
        }
        internalPending = false
        if (open) finish(SUPERSEDED)
        startMs = clockMs()
        cold = !anyRequest
        anyRequest = true
    }

    /** VoltNav builds the route again through its chargers: the next [buildStarted] is part of this request. */
    fun internalRebuild() {
        if (open) internalPending = true
    }

    fun routeBuilt(km: Double?) {
        val start = startMs ?: return
        builds++
        if (routeMs == null) {
            routeMs = clockMs() - start
            routeKm = km
        }
    }

    /** The EV plan is ready; [checked]: verified on the route it will drive. */
    fun planReady(stopCount: Int, checked: Boolean) {
        val start = startMs ?: return
        if (planMs == null || (checked && verified != true)) {
            planMs = clockMs() - start
            stops = stopCount
            verified = checked
        }
        finishIfComplete()
    }

    /** Every variant has its plan; [count] 0 or 1 when the router offered no alternative. */
    fun variantsReady(count: Int) {
        val start = startMs ?: return
        if (variantsMs == null) {
            variantsMs = clockMs() - start
            variants = count
        }
        finishIfComplete()
    }

    fun failed() {
        if (open) finish(FAILED)
    }

    fun navigationStarted() {
        if (open) finish(NAVIGATING)
    }

    private fun finishIfComplete() {
        if (verified == true && variantsMs != null) finish(READY)
    }

    private fun finish(outcome: String) {
        emit(
            linkedMapOf(
                "outcome" to outcome,
                "cold" to cold,
                "route_ms" to routeMs,
                "plan_ms" to planMs,
                "plan_verified" to verified,
                "variants_ms" to variantsMs,
                "variants" to variants,
                "builds" to builds,
                "stops" to stops,
                "route_km" to routeKm?.let { Math.round(it * 10) / 10.0 },
            ),
        )
        startMs = null
        routeMs = null
        planMs = null
        variantsMs = null
        builds = 0
        stops = null
        verified = null
        variants = null
        routeKm = null
        internalPending = false
    }

    companion object {
        const val READY = "ready"
        const val SUPERSEDED = "superseded"
        const val FAILED = "failed"
        const val NAVIGATING = "navigating"
    }
}
