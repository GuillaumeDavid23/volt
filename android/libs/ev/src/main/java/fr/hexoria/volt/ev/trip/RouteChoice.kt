package fr.hexoria.volt.ev.trip

/**
 * What became of the route the driver tapped (campaign 4, A5 Amiens 30 %: the 52 km card tapped twice, « No plan
 * from 30 % », the 59 km route back, nothing said). A choice is judged once, on the first final result of a later
 * request ([PrepState.Ready] or [PrepState.Unreachable]) for the same destination: kept when the route planned is the
 * one chosen and the trip is ready, otherwise not kept, with the reason the screens tell.
 */
class RouteChoice {
    /**
     * The route chosen: its variant and length, as its card says it, for request [afterGeneration] onwards. [roadsKm]
     * is its length without stops, the one routes are compared by: a card already planned counts the way to chargers.
     */
    data class Pending(
        val variant: Int,
        val km: Double,
        val trip: String?,
        val afterGeneration: Int,
        val roadsKm: Double = km,
    )

    sealed interface Outcome {
        data object Kept : Outcome

        data class NotKept(val variant: Int, val km: Double, val reason: Reason) : Outcome
    }

    enum class Reason {
        /** No charging plan keeps the reserves on the route chosen, once built with its real detours. */
        NO_PLAN,

        /** The router built another route than the one chosen. */
        OTHER_ROUTE,
    }

    var pending: Pending? = null
        private set

    /** The driver chose [option] while request [generation] was current, for the trip ending at [trip]. */
    fun chose(option: TripOption, trip: String?, generation: Int, roadsKm: Double? = null) {
        pending = Pending(option.variant, option.distanceKm, trip, generation, roadsKm ?: option.distanceKm)
    }

    fun clear() {
        pending = null
    }

    /**
     * The preparation is in [state], planned on a route of [plannedKm] without stops, for the trip ending at [trip].
     * The outcome once it is known (the choice is then forgotten), null meanwhile.
     */
    fun judge(state: PrepState, plannedKm: Double?, trip: String?): Outcome? {
        val p = pending ?: return null
        if (trip != p.trip) {
            pending = null
            return null
        }
        if (state.generation <= p.afterGeneration) return null
        val same = plannedKm != null && TripPreparation.sameRoute(p.roadsKm, plannedKm)
        val outcome = when {
            state is PrepState.Ready && same -> Outcome.Kept

            state is PrepState.Ready -> Outcome.NotKept(p.variant, p.km, Reason.OTHER_ROUTE)

            state is PrepState.Unreachable && state.reason in ROUTE_REASONS ->
                Outcome.NotKept(p.variant, p.km, if (same) Reason.NO_PLAN else Reason.OTHER_ROUTE)

            else -> return null
        }
        pending = null
        return outcome
    }

    private companion object {
        /** Results about the route; a missing charger list says nothing about it (the trip waits or retries). */
        val ROUTE_REASONS = setOf(
            PrepState.Reason.NO_FEASIBLE_PLAN,
            PrepState.Reason.ROUTE_CHECK_FAILED,
            PrepState.Reason.ROUTE_FAILED,
        )
    }
}
