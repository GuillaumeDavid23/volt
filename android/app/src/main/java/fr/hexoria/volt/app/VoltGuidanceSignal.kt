package fr.hexoria.volt.app

import android.app.Application
import android.content.Context
import android.location.Location
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import app.organicmaps.MwmApplication
import app.organicmaps.R
import app.organicmaps.sdk.Framework
import app.organicmaps.sdk.location.LocationHelper
import app.organicmaps.sdk.location.LocationListener
import app.organicmaps.sdk.location.LocationUtils
import app.organicmaps.sdk.routing.CarDirection
import app.organicmaps.sdk.routing.RoutingController
import app.organicmaps.sdk.routing.RoutingInfo
import fr.hexoria.volt.ev.nav.GuidanceSignal
import fr.hexoria.volt.ev.nav.VagueFix

/**
 * Whether the figures of the guidance are current ([GuidanceSignal]), for the banner and the notification. Without it
 * a lost position left the last distance and speed on screen, and a car off the route was told to go straight on.
 * Android Auto has its own (NavigationScreen). Main thread.
 */
object VoltGuidanceSignal : LocationListener {
    private val observers = mutableListOf<Runnable>()

    var positionLost = false
        private set

    fun init(app: Application) {
        LocationHelper.setFixFilter(::usable)
        RoutingController.get().addNavigationStateListener { active ->
            positionLost = false
            val helper = (app as MwmApplication).locationHelper
            helper.removeListener(this)
            if (active) helper.addListener(this)
        }
    }

    /** Outside the guidance a vague position is still better than none. */
    internal fun usable(location: Location): Boolean =
        !RoutingController.get().isNavigating || VagueFix.guides(location.accuracy.toDouble())

    @JvmStatic
    fun of(info: RoutingInfo): GuidanceSignal {
        val hasInstruction = info.distToTurn.isValid
        return GuidanceSignal.of(
            positionLost,
            hasInstruction,
            // Asked only without an instruction: the guidance updates every second.
            building = !hasInstruction && Framework.nativeIsRouteBuilding(),
            followingTrack = RoutingController.get().isFollowingTrack,
            inCarPark = !hasInstruction && Framework.nativeIsInCarPark(),
        )
    }

    /** Runs [changed] when the position is lost or back, until [owner] is destroyed. */
    @JvmStatic
    fun observe(owner: LifecycleOwner, changed: Runnable) {
        observers += changed
        owner.lifecycle.addObserver(
            object : DefaultLifecycleObserver {
                override fun onDestroy(owner: LifecycleOwner) {
                    observers -= changed
                }
            },
        )
    }

    /** Short title of a [signal] that is not [GuidanceSignal.LIVE]. */
    @JvmStatic
    fun title(context: Context, signal: GuidanceSignal): String = context.getString(
        when (signal) {
            GuidanceSignal.POSITION_LOST -> R.string.volt_nav_lost_title
            GuidanceSignal.CAR_PARK -> R.string.volt_nav_car_park_title
            GuidanceSignal.RECALCULATING -> R.string.volt_nav_recalc_title
            else -> R.string.volt_nav_off_title
        },
    )

    /** The line under it. In a tunnel the last instruction still helps: given as the last one, without distance. */
    @JvmStatic
    fun hint(context: Context, signal: GuidanceSignal, info: RoutingInfo): String = when (signal) {
        GuidanceSignal.POSITION_LOST -> if (LocationUtils.checkFineLocationPermission(context)) {
            lastInstruction(context, info)
        } else {
            context.getString(R.string.volt_nav_lost_approximate)
        }

        GuidanceSignal.CAR_PARK -> context.getString(R.string.volt_nav_car_park_hint)

        GuidanceSignal.RECALCULATING -> context.getString(R.string.volt_nav_recalc_hint)

        else -> context.getString(R.string.volt_nav_off_hint)
    }

    private fun lastInstruction(context: Context, info: RoutingInfo): String {
        // On foot there is no car maneuver: only the street is said.
        val maneuver = info.carDirection.takeIf { it != CarDirection.NoTurn }
            ?.let { VoltManeuverText.of(context, it, info.exitNum) }
        val last = listOfNotNull(maneuver, info.nextStreet).filter { it.isNotBlank() }.joinToString(", ")
        if (!info.distToTurn.isValid || last.isEmpty()) return context.getString(R.string.volt_nav_lost_hint)
        return context.getString(R.string.volt_nav_lost_last, last)
    }

    override fun onLocationUpdated(location: Location) = set(lost = false)

    // Also when no provider is left.
    override fun onLocationUpdateTimeout() = set(lost = true)

    override fun onLocationDisabled() = set(lost = true)

    private fun set(lost: Boolean) {
        if (positionLost == lost) return
        positionLost = lost
        observers.toList().forEach { it.run() }
    }
}
