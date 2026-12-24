package fr.hexoria.volt.app

import android.app.Activity
import android.content.Context
import android.location.Location
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import app.organicmaps.MwmActivity
import app.organicmaps.MwmApplication
import app.organicmaps.R
import app.organicmaps.sdk.bookmarks.data.MapObject
import app.organicmaps.sdk.search.SearchEngine
import app.organicmaps.sdk.search.SearchListener
import app.organicmaps.sdk.search.SearchResult
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import fr.hexoria.volt.app.ui.home.VoltHomeActions
import fr.hexoria.volt.ev.fuel.FuelCode
import fr.hexoria.volt.ev.fuel.FuelPrices
import fr.hexoria.volt.ev.garage.FuelType
import fr.hexoria.volt.ev.nearest.ChargerChoice
import fr.hexoria.volt.ev.nearest.Heading
import fr.hexoria.volt.ev.nearest.NearStop
import fr.hexoria.volt.ev.nearest.NearestLabels
import fr.hexoria.volt.ev.nearest.NearestStops
import fr.hexoria.volt.ev.places.ShortcutDistance
import java.text.NumberFormat
import java.util.concurrent.Executors
import kotlin.math.roundToInt

/**
 * « La plus proche » at a touch: the three nearest chargers or fuel stations, the ones ahead first when driving
 * ([NearestStops]); one tap starts the route. Without a position or the data, the usual category search instead.
 */
internal object VoltNearest {
    enum class Kind { CHARGER, FUEL }

    /** What the selected vehicle refills with; a plug-in hybrid has both, no vehicle means a charger (VoltNav). */
    @JvmStatic
    fun kinds(context: Context): List<Kind> {
        val powertrain = VoltGarage.selected(context)?.powertrain ?: return listOf(Kind.CHARGER)
        return buildList {
            if (powertrain.hasBattery) add(Kind.CHARGER)
            if (powertrain.burnsFuel) add(Kind.FUEL)
        }
    }

    private class Row(val title: String, val detail: String, val lat: Double, val lon: Double)

    private val worker = Executors.newSingleThreadExecutor { r -> Thread(r, "volt-nearest").apply { isDaemon = true } }
    private val main = Handler(Looper.getMainLooper())

    /** Reading the charger catalogue around the car takes tens of milliseconds: off the main thread. */
    @JvmStatic
    fun show(activity: Activity, kind: Kind) {
        // A position kept from another place would offer that place's stops: then the usual search.
        val here = MwmApplication.from(activity).locationHelper.savedLocation?.takeIf { ageMs(it) <= MAX_AGE_MS }
        // Fuel prices are read on the main thread by their own cache ([VoltFuelPrices.current]).
        val prices = if (kind == Kind.FUEL) VoltFuelPrices.current(activity) else null
        worker.execute {
            val rows = here?.let { rows(activity, kind, it, prices) }
            main.post {
                if (activity.isFinishing || activity.isDestroyed) return@post
                // Without prices around (none downloaded, none near): the stations of the offline map, with no price.
                if (kind == Kind.FUEL && rows.isNullOrEmpty() && here != null) {
                    MapFuel(activity, here, heading(here)).start()
                } else {
                    present(activity, kind, rows)
                }
            }
        }
    }

    /**
     * The nearest fuel stations of the downloaded maps, by the category search of the core. Nothing of it stays for
     * the search screen: its cached query and results are cleared once the rows are read. Main thread.
     */
    private class MapFuel(val activity: Activity, val here: Location, val heading: Heading?) : SearchListener {
        private val stamp = System.nanoTime()
        private var latest: Array<SearchResult> = emptyArray()
        private var done = false
        private val timeout = Runnable { finish() }

        fun start() {
            val engine = SearchEngine.INSTANCE
            engine.addListener(this)
            val query = activity.getString(R.string.category_fuel) + " "
            if (!engine.search(activity, query, true, stamp, true, here.latitude, here.longitude)) {
                finish()
                return
            }
            main.postDelayed(timeout, MAP_SEARCH_MS)
        }

        override fun onResultsUpdate(results: Array<SearchResult>, timestamp: Long) {
            if (timestamp == stamp) latest = results
        }

        override fun onResultsEnd(timestamp: Long) {
            if (timestamp == stamp) finish()
        }

        private fun finish() {
            if (done) return
            done = true
            main.removeCallbacks(timeout)
            SearchEngine.INSTANCE.removeListener(this)
            SearchEngine.INSTANCE.cancelInteractiveSearch()
            if (activity.isFinishing || activity.isDestroyed) return
            val places = latest.filter { it.type == SearchResult.TYPE_RESULT && (it.lat != 0.0 || it.lon != 0.0) }
            val rows = NearestStops.pick(places, here.latitude, here.longitude, heading, places.size) {
                it.lat to it.lon
            }.filter { it.distanceKm <= NearestStops.FUEL_RADIUS_KM }.take(NearestStops.COUNT).map { n ->
                val r = n.stop
                val parts = mutableListOf(distance(activity, n))
                r.description?.region?.takeIf { it.isNotBlank() }?.let { parts += it }
                parts += activity.getString(R.string.volt_nearest_no_price)
                val name = r.name.ifBlank { activity.getString(R.string.volt_fuel_station) }
                Row(name, parts.joinToString(" · "), r.lat, r.lon)
            }
            present(activity, Kind.FUEL, rows)
        }
    }

    private fun present(activity: Activity, kind: Kind, rows: List<Row>?) {
        if (rows.isNullOrEmpty()) {
            search(activity, kind)
            return
        }
        val items = rows.map { "${it.title}\n${it.detail}" }.toTypedArray<CharSequence>()
        MaterialAlertDialogBuilder(activity)
            .setTitle(if (kind == Kind.CHARGER) R.string.volt_nearest_chargers else R.string.volt_nearest_fuel)
            .setItems(items) { _, which -> routeTo(activity, rows[which]) }
            .setNeutralButton(R.string.volt_nearest_more) { _, _ -> search(activity, kind) }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun heading(here: Location): Heading? =
        if (here.hasBearing() && here.hasSpeed() && ageMs(here) <= HEADING_AGE_MS) {
            Heading(here.bearing.toDouble(), here.speed * MPS_TO_KMH)
        } else {
            null
        }

    private fun rows(activity: Activity, kind: Kind, here: Location, prices: FuelPrices?): List<Row>? {
        val heading = heading(here)
        return when (kind) {
            Kind.CHARGER -> chargers(activity, here, heading)
            Kind.FUEL -> prices?.let { fuel(activity, here, heading, it) }
        }
    }

    private fun chargers(context: Context, here: Location, heading: Heading?): List<Row>? {
        val found = VoltNearestChargers.around(context, here.latitude, here.longitude) ?: return null
        val car = VoltNearestChargers.car(context)
        return NearestStops.chargers(found.stations, here.latitude, here.longitude, heading).map { n ->
            val s = n.stop
            val parts = mutableListOf(distance(context, n))
            parts += context.getString(R.string.volt_nearest_access_unconfirmed)
            NearestLabels.chargerPower(s, car?.profile)?.let { p ->
                parts += context.getString(R.string.volt_nearest_kw, p.stationKw)
                p.carKw?.let { parts += context.getString(R.string.volt_nearest_kw_car, it) }
            }
            // No vehicle described: every plug is offered, the driver checks the car's.
            if (car == null) parts += context.getString(R.string.volt_nearest_plug_unchecked)
            if (NearestLabels.levelWarning(s, here.latitude, here.longitude, car, found.withinReach)) {
                parts += context.getString(R.string.volt_nearest_out_of_reach)
            } else {
                ChargerChoice.arrivalPercent(s, here.latitude, here.longitude, car)?.takeIf { it >= 0 }?.let {
                    parts += context.getString(R.string.volt_nearest_arrival, it.roundToInt())
                }
            }
            val name = NearestLabels.chargerName(s) ?: context.getString(R.string.volt_category_charging)
            Row(name, parts.joinToString(" · "), s.lat, s.lon)
        }
    }

    private fun fuel(context: Context, here: Location, heading: Heading?, prices: FuelPrices): List<Row>? {
        val vehicle = VoltGarage.selected(context)?.takeIf { it.powertrain.burnsFuel } ?: return null
        val type = vehicle.fuel?.fuel ?: return null
        return NearestStops.fuel(prices, type, here.latitude, here.longitude, heading).map { n ->
            val c = n.stop
            val name = listOfNotNull(c.station.brand, c.station.city.ifBlank { null }).joinToString(" · ")
                .ifBlank { context.getString(R.string.volt_fuel_station) }
            val parts = mutableListOf(distance(context, n))
            c.price?.let { p -> parts += price(context, p.perLitre, c.code, p.updatedEpochS) }
            Row(name, parts.joinToString(" · "), c.station.lat, c.station.lon)
        }
    }

    private fun distance(context: Context, n: NearStop<*>): String {
        val label = ShortcutDistance.label(n.distanceKm) ?: return ""
        val straight = context.getString(R.string.volt_home_place_straight, label)
        return if (n.ahead == false) context.getString(R.string.volt_nearest_behind, straight) else straight
    }

    private fun price(context: Context, eur: Double, code: FuelCode, atS: Long): String {
        val days = ((System.currentTimeMillis() / MS_PER_S - atS) / S_PER_DAY).toInt()
        val age = if (days < 1) {
            context.getString(R.string.volt_fuel_price_today)
        } else {
            context.resources.getQuantityString(R.plurals.volt_fuel_price_days, days, days)
        }
        val perLitre = NumberFormat.getNumberInstance(context.resources.configuration.locales[0]).apply {
            minimumFractionDigits = PUMP_DIGITS
            maximumFractionDigits = PUMP_DIGITS
        }.format(eur)
        return context.getString(R.string.volt_fuel_price, perLitre, context.getString(fuelName(code)), age)
    }

    private fun fuelName(code: FuelCode): Int = fr.hexoria.volt.app.ui.VoltFuelText.name(
        when (code) {
            FuelCode.B7 -> FuelType.DIESEL
            FuelCode.E5_95 -> FuelType.SP95
            FuelCode.E5_98 -> FuelType.SP98
            FuelCode.E10 -> FuelType.SP95_E10
            FuelCode.E85 -> FuelType.E85
            FuelCode.LPG -> FuelType.LPG
        },
    )

    private fun routeTo(activity: Activity, row: Row) {
        val point = MapObject.createMapObject(MapObject.API_POINT, row.title, "", row.lat, row.lon)
        if (activity is MwmActivity) activity.startLocationToPoint(point)
    }

    private fun search(activity: Activity, kind: Kind) = when (kind) {
        Kind.CHARGER -> VoltHomeActions.searchChargers(activity)
        Kind.FUEL -> VoltHomeActions.searchFuel(activity)
    }

    private fun ageMs(l: Location) = (SystemClock.elapsedRealtimeNanos() - l.elapsedRealtimeNanos) / NANOS_PER_MS

    private const val MAP_SEARCH_MS = 3_000L
    private const val MAX_AGE_MS = 2 * 60_000L
    private const val HEADING_AGE_MS = 10_000L
    private const val NANOS_PER_MS = 1_000_000L
    private const val MPS_TO_KMH = 3.6
    private const val MS_PER_S = 1000L
    private const val S_PER_DAY = 86_400L
    private const val PUMP_DIGITS = 3
}
