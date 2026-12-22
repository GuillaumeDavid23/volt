package fr.hexoria.volt.app

import android.content.Context
import android.location.Location
import androidx.core.content.edit
import androidx.preference.PreferenceManager
import app.organicmaps.sdk.Framework
import app.organicmaps.sdk.routing.RoutingController
import fr.hexoria.volt.app.ui.home.VoltPlaceStore
import fr.hexoria.volt.ev.DataOrigin
import fr.hexoria.volt.ev.VoltVehicle
import fr.hexoria.volt.ev.ask.DriverAnswer
import fr.hexoria.volt.ev.ask.DriverQuestion
import fr.hexoria.volt.ev.ask.DriverQuestions
import fr.hexoria.volt.ev.places.ShortcutKind
import fr.hexoria.volt.ev.trip.LevelWatch
import kotlin.math.roundToInt

/**
 * Alpha 6, section 8: without OBD2, asks for the battery level when the driver is back after a real stop
 * ([LevelWatch]), through [DriverQuestions] (phone and car). With OBD2 reading the car, nothing is ever asked, and a
 * reading arriving meanwhile takes the question away. Main thread only.
 */
object VoltLevelQuestions {
    private const val KEY = "volt_level_stop"
    private const val CONFIRM = "confirm-level"
    private const val AFTER_CHARGE = "level-after-charge"

    private var watch: LevelWatch? = null
    private var savedStop: Long? = null
    private var asked: LevelWatch.Ask? = null
    private var askedAtMs = 0L

    internal fun onFix(context: Context, location: Location) {
        val vehicle = VoltGarage.selected(context)
        if (vehicle?.toEnergyProfile() == null) return
        val now = System.currentTimeMillis()
        val level = VoltVehicle.provider?.lastBattery
        val measured = level?.origin == DataOrigin.MEASURED && level.usableAt(now)
        followAsked(measured, now)
        val watch = watch ?: LevelWatch.decode(prefs(context).getString(KEY, null)).also { watch = it }
        val fix = LevelWatch.Fix(now, location.latitude, location.longitude, location.speed.toDouble())
        val ask = watch.onFix(fix, level) { place(context, location) }
        // Written when a stop begins or ends, not at every fix.
        if (watch.stoppedSinceMs != savedStop || ask != null) {
            savedStop = watch.stoppedSinceMs
            prefs(context).edit { putString(KEY, watch.encode()) }
        }
        if (ask != null && !measured && VoltChargeStore.active(context) == null) ask(context, ask, now)
    }

    /** Another vehicle is active: its own stop starts now. */
    internal fun reset(context: Context) {
        watch = LevelWatch()
        savedStop = null
        prefs(context).edit { remove(KEY) }
        withdraw()
    }

    private fun ask(context: Context, ask: LevelWatch.Ask, now: Long) {
        asked = ask
        askedAtMs = now
        when (ask) {
            is LevelWatch.Ask.Confirm -> {
                val percent = ask.percent.roundToInt()
                DriverQuestions.board.ask(DriverQuestion.ConfirmLevel(percent)) { answer ->
                    asked = null
                    if (answer == DriverAnswer.Yes) VoltSetup.confirmLevel(context, percent.toDouble())
                    VoltTripPrep.onInputsChanged()
                }
            }

            is LevelWatch.Ask.AfterCharge -> {
                val question = DriverQuestion.LevelAfterCharge(ask.beforePercent.roundToInt())
                DriverQuestions.board.ask(question) {
                    asked = null
                    VoltTripPrep.onInputsChanged()
                }
            }
        }
    }

    private fun followAsked(measured: Boolean, now: Long) {
        val ask = asked ?: return
        val given = VoltSetup.manual.lastBattery?.let { it.timestampMs > askedAtMs } == true
        if (measured || given) return withdraw()
        if (now - askedAtMs < ANSWER_MS) return
        withdraw()
        // Nobody said whether it charged: the level before is no longer worth a range nor an alert.
        if (ask is LevelWatch.Ask.AfterCharge) VoltSetup.estimate.doubt()
    }

    private fun withdraw() {
        asked = null
        DriverQuestions.board.withdraw(CONFIRM)
        DriverQuestions.board.withdraw(AFTER_CHARGE)
    }

    private fun place(context: Context, here: Location): LevelWatch.Place {
        fun near(lat: Double, lon: Double): Boolean {
            val meters = FloatArray(1)
            Location.distanceBetween(here.latitude, here.longitude, lat, lon, meters)
            return meters[0] <= AROUND_PLACE_M
        }
        val usual = ShortcutKind.entries.any { kind ->
            val place = VoltPlaceStore.get(context, kind)
            place != null && VoltUsualCharge.kw(context, kind) != null && near(place.lat, place.lon)
        }
        val planned = RoutingController.get().isNavigating && Framework.nativeGetRoutePoints()
            .any { VoltAutoStops.isChargingStop(it) && near(it.mLat, it.mLon) }
        return when {
            planned -> LevelWatch.Place.PLANNED_CHARGE

            usual -> LevelWatch.Place.USUAL_CHARGE

            VoltRouteCharging.stationsNear(here.latitude, here.longitude, AT_STATION_KM).isNotEmpty() ->
                LevelWatch.Place.NEAR_STATION

            else -> LevelWatch.Place.ORDINARY
        }
    }

    private fun prefs(context: Context) = PreferenceManager.getDefaultSharedPreferences(context)

    private const val AROUND_PLACE_M = 200

    /** Published positions are often those of the car park, tens of metres from the plug. */
    private const val AT_STATION_KM = 0.08

    /** The driver left without answering: a banner that stays for the whole trip says nothing more. */
    private const val ANSWER_MS = 10 * 60_000L
}
