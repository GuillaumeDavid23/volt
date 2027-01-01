package fr.hexoria.volt.app

import android.app.Activity
import android.app.Dialog
import android.content.Context
import android.content.DialogInterface
import android.location.Location
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.LayoutInflater
import android.view.View
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.core.view.isVisible
import app.organicmaps.MwmActivity
import app.organicmaps.MwmApplication
import app.organicmaps.R
import app.organicmaps.sdk.bookmarks.data.MapObject
import app.organicmaps.sdk.search.SearchEngine
import app.organicmaps.sdk.search.SearchListener
import app.organicmaps.sdk.search.SearchResult
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import fr.hexoria.volt.app.ui.VoltFuelText
import fr.hexoria.volt.app.ui.VoltStyledText
import fr.hexoria.volt.app.ui.VoltTurnedForm
import fr.hexoria.volt.app.ui.home.VoltHomeActions
import fr.hexoria.volt.ev.charge.SlowChargers
import fr.hexoria.volt.ev.fuel.FuelCode
import fr.hexoria.volt.ev.fuel.FuelPrices
import fr.hexoria.volt.ev.garage.FuelType
import fr.hexoria.volt.ev.nearest.ChargerChoice
import fr.hexoria.volt.ev.nearest.Heading
import fr.hexoria.volt.ev.nearest.NearStop
import fr.hexoria.volt.ev.nearest.NearestFix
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

    /** One line: [warning] is shown apart, in the warning colour, when the estimate has something to say. */
    internal class Row(val title: String, val detail: String, val warning: String?, val lat: Double, val lon: Double)

    /** What a request is computed from, taken once on the main thread: a later fix or vehicle cannot mix in. */
    internal data class Snapshot(
        val kind: Kind,
        val fix: NearestFix,
        val car: ChargerChoice.Car?,
        val fuel: FuelType?,
        val prices: FuelPrices?,
        val request: Int,
    )

    private val worker = Executors.newSingleThreadExecutor { r -> Thread(r, "volt-nearest").apply { isDaemon = true } }
    private val main = Handler(Looper.getMainLooper())

    /** Only the last request answers: an earlier one still computing is dropped. Main thread. */
    internal var request = 0
        private set

    /** Reading the charger catalogue around the car takes tens of milliseconds: off the main thread. */
    @JvmStatic
    fun show(activity: Activity, kind: Kind) {
        val fix = MwmApplication.from(activity).locationHelper.savedLocation?.let(::fixOf)
        // No position, or one too old or too vague: the stops of another place would be offered. The usual search.
        if (fix == null || !fix.usable) {
            // The list that would open is not measured from where the driver is: say so first, never a silent
            // distance. A dialog, not a toast: a toast was gone before the list was read (emulator, 25/12).
            MaterialAlertDialogBuilder(activity)
                .setMessage(if (fix == null) R.string.volt_nearest_no_position else R.string.volt_nearest_old_position)
                .setPositiveButton(R.string.volt_nearest_search_anyway) { _, _ -> search(activity, kind) }
                .setNegativeButton(android.R.string.cancel, null)
                .show()
            return
        }
        val vehicle = VoltGarage.selected(activity)
        val snapshot = Snapshot(
            kind,
            fix,
            if (kind == Kind.CHARGER) VoltNearestChargers.car(activity) else null,
            vehicle?.takeIf { it.powertrain.burnsFuel }?.fuel?.fuel,
            if (kind == Kind.FUEL) VoltFuelPrices.current(activity) else null,
            ++request,
        )
        worker.execute {
            val rows = rows(activity, snapshot)
            main.post {
                if (snapshot.request != request || activity.isFinishing || activity.isDestroyed) return@post
                // Without prices around (none downloaded, none near): the stations of the offline map, with no price.
                if (kind == Kind.FUEL && rows.isNullOrEmpty()) {
                    MapFuel(activity, snapshot).start()
                } else {
                    present(activity, snapshot, rows)
                }
            }
        }
    }

    private fun fixOf(l: Location) = NearestFix(
        l.latitude,
        l.longitude,
        if (l.hasAccuracy()) l.accuracy.toDouble() else null,
        (SystemClock.elapsedRealtimeNanos() - l.elapsedRealtimeNanos) / NANOS_PER_MS,
        if (l.hasBearing()) l.bearing.toDouble() else null,
        if (l.hasSpeed()) l.speed * MPS_TO_KMH else null,
    )

    /**
     * The nearest fuel stations of the downloaded maps, by the category search of the core. Nothing of it stays for
     * the search screen: its cached query and results are cleared once the rows are read. Main thread.
     */
    private class MapFuel(val activity: Activity, val snapshot: Snapshot) : SearchListener {
        private val stamp = System.nanoTime()
        private var latest: Array<SearchResult> = emptyArray()
        private var done = false
        private val timeout = Runnable { finish() }

        fun start() {
            val engine = SearchEngine.INSTANCE
            engine.addListener(this)
            val query = activity.getString(R.string.category_fuel) + " "
            if (!engine.search(activity, query, true, stamp, true, snapshot.fix.lat, snapshot.fix.lon)) {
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
            if (snapshot.request != request || activity.isFinishing || activity.isDestroyed) return
            val places = latest.filter { it.type == SearchResult.TYPE_RESULT && (it.lat != 0.0 || it.lon != 0.0) }
            val rows = nearest(places, snapshot.fix) { it.lat to it.lon }
                .filter { it.distanceKm <= NearestStops.FUEL_RADIUS_KM }.map { n ->
                    val r = n.stop
                    val parts = mutableListOf(distance(activity, n))
                    r.description?.region?.takeIf { it.isNotBlank() }?.let { parts += it }
                    parts += activity.getString(R.string.volt_nearest_no_price)
                    val name = r.name.ifBlank { activity.getString(R.string.volt_fuel_station) }
                    Row(name, parts.joinToString(" · "), null, r.lat, r.lon)
                }
            present(activity, snapshot, rows)
        }
    }

    /**
     * Strictly by distance: a bearing does not prove the road gets there, so it only says « derrière vous ». The
     * straight line is shown as such, never as a road distance.
     */
    private fun <T> nearest(
        stops: List<T>,
        fix: NearestFix,
        count: Int = NearestStops.COUNT,
        at: (T) -> Pair<Double, Double>,
    ): List<NearStop<T>> = NearestStops.pick(stops, fix.lat, fix.lon, fix.heading, stops.size, at)
        .sortedBy { it.distanceKm }
        .take(count)

    /**
     * The first [NearestStops.COUNT] rows; for chargers « Voir tout » opens the other rows of the same request, so
     * both lists come from one snapshot and one filter (the category search reads other data, in another order).
     */
    internal fun present(activity: Activity, snapshot: Snapshot, all: List<Row>?, expanded: Boolean = false) {
        if (all.isNullOrEmpty()) {
            search(activity, snapshot.kind)
            return
        }
        val rows = if (expanded) all else all.take(NearestStops.COUNT)
        val count = rows.size
        val title = if (snapshot.kind == Kind.CHARGER) {
            activity.resources.getQuantityString(R.plurals.volt_nearest_chargers_n, count, count)
        } else {
            activity.resources.getQuantityString(R.plurals.volt_nearest_fuel_n, count, count)
        }
        val list = LayoutInflater.from(activity).inflate(R.layout.volt_nearest_list, null) as LinearLayout
        snapshot.fix.staleMinutes?.let { minutes ->
            list.findViewById<TextView>(R.id.volt_nearest_freshness).apply {
                text = activity.resources.getQuantityString(R.plurals.volt_nearest_stale, minutes, minutes)
                isVisible = true
            }
        }
        val builder = MaterialAlertDialogBuilder(activity)
            .setTitle(title)
            // Three choices in large text are taller than a small screen.
            .setView(ScrollView(activity).apply { addView(list) })
            .setNegativeButton(android.R.string.cancel, null)
        seeAll(activity, snapshot, all, rows.size, expanded)?.let {
            builder.setNeutralButton(R.string.volt_nearest_more, it)
        }
        val dialog = builder.create()
        val lines = rows.map { row ->
            val v = LayoutInflater.from(activity).inflate(R.layout.volt_nearest_row, list, false)
            v.findViewById<TextView>(R.id.volt_nearest_row_title).text = row.title
            write(v, row)
            v.setOnClickListener {
                dialog.dismiss()
                routeTo(activity, row)
            }
            list.addView(v)
            row to v
        }
        // Said once for the whole list: no source proves the way in to a charger.
        list.findViewById<TextView>(R.id.volt_nearest_note).apply {
            isVisible = snapshot.kind == Kind.CHARGER
            bringToFront()
        }
        dialog.show()
        if (snapshot.kind == Kind.FUEL && snapshot.prices == null) {
            val fill = { prices: FuelPrices -> priceLines(activity, snapshot.copy(prices = prices), dialog, lines) }
            VoltFuelPrices.current(activity) { VoltFuelPrices.loaded?.let(fill) }?.let(fill)
        }
        // Turned: the same stops, worked out from the same position, on the new screen.
        VoltTurnedForm.keep(dialog, list) { turned ->
            present(turned, snapshot, all, expanded)
            null
        }
    }

    /**
     * The prices came while the list was open (the first look, just after they were asked for): written on the same
     * lines, which stay where they are under the finger.
     */
    private fun priceLines(activity: Activity, priced: Snapshot, dialog: Dialog, lines: List<Pair<Row, View>>) {
        if (!dialog.isShowing) return
        worker.execute {
            val found = rows(activity, priced).orEmpty()
            main.post {
                if (!dialog.isShowing) return@post
                for ((row, view) in lines) {
                    val same = NearestStops.pick(found, row.lat, row.lon, null, 1) { it.lat to it.lon }
                        .firstOrNull { it.distanceKm < SAME_STATION_KM }?.stop
                    if (same != null) write(view, same)
                }
            }
        }
    }

    private fun write(view: View, row: Row) {
        view.findViewById<TextView>(R.id.volt_nearest_row_detail).text = VoltStyledText.unbroken(row.detail)
        view.findViewById<TextView>(R.id.volt_nearest_row_warning).apply {
            text = row.warning
            isVisible = row.warning != null
        }
    }

    /** Fuel: the category search (its stations are those of the map). Chargers: the other rows, once, when any. */
    private fun seeAll(
        activity: Activity,
        snapshot: Snapshot,
        all: List<Row>,
        shown: Int,
        expanded: Boolean,
    ): DialogInterface.OnClickListener? = when {
        snapshot.kind == Kind.FUEL -> DialogInterface.OnClickListener { _, _ -> search(activity, snapshot.kind) }

        !expanded && all.size > shown -> DialogInterface.OnClickListener { _, _ ->
            if (snapshot.request == request && !activity.isFinishing && !activity.isDestroyed) {
                present(activity, snapshot, all, expanded = true)
            }
        }

        else -> null
    }

    private fun rows(context: Context, s: Snapshot): List<Row>? = when (s.kind) {
        Kind.CHARGER -> chargers(context, s)
        Kind.FUEL -> s.prices?.let { prices -> s.fuel?.let { fuel(context, s, prices, it) } }
    }

    private fun chargers(context: Context, snap: Snapshot): List<Row>? {
        val fix = snap.fix
        val car = snap.car
        val found = VoltNearestChargers.around(fix.lat, fix.lon, car) ?: return null
        return nearest(found.stations, fix, ALL_CHARGERS) { it.lat to it.lon }.map { n ->
            val s = n.stop
            val parts = mutableListOf(distance(context, n))
            NearestLabels.chargerPower(s, car?.profile)?.let { p ->
                val kw = if (NearestLabels.mixedSite(s)) R.string.volt_nearest_kw_site else R.string.volt_nearest_kw
                parts += context.getString(kw, p.stationKw)
                p.carKw?.let { parts += context.getString(R.string.volt_nearest_kw_car, it) }
            }
            // No vehicle described: every plug is offered, the driver checks the car's.
            if (car == null) parts += context.getString(R.string.volt_nearest_plug_unchecked)
            if (found.slowBack && SlowChargers.isSlow(s)) parts += context.getString(R.string.volt_slow_back)
            val reach = NearestLabels.reach(s, fix.lat, fix.lon, car)
            if (reach == NearestLabels.Reach.NONE) {
                ChargerChoice.arrivalPercent(s, fix.lat, fix.lon, car)?.takeIf { it >= 0 }?.let {
                    parts += context.getString(R.string.volt_nearest_arrival, it.roundToInt())
                }
            }
            val warning = when (reach) {
                NearestLabels.Reach.NONE -> null
                NearestLabels.Reach.UNDER_RESERVE -> context.getString(R.string.volt_nearest_under_reserve)
                NearestLabels.Reach.CANNOT_REACH -> context.getString(R.string.volt_nearest_out_of_reach)
            }
            val name = NearestLabels.chargerName(s) ?: context.getString(R.string.volt_category_charging)
            Row(name, parts.joinToString(" · "), warning, s.lat, s.lon)
        }
    }

    private fun fuel(context: Context, snap: Snapshot, prices: FuelPrices, type: FuelType): List<Row> {
        val fix = snap.fix
        val now = VoltStationClock.now(prices)
        val choices = NearestStops.fuel(prices, type, fix.lat, fix.lon, fix.heading, count = Int.MAX_VALUE)
        return choices.sortedBy { it.distanceKm }.take(NearestStops.COUNT).map { n ->
            val c = n.stop
            val name = listOfNotNull(c.station.brand, c.station.city.ifBlank { null }).joinToString(" · ")
                .ifBlank { context.getString(R.string.volt_fuel_station) }
            val parts = mutableListOf(distance(context, n))
            parts += c.price?.let { p -> price(context, p.perLitre, c.code, p.updatedEpochS) }
                ?: context.getString(R.string.volt_nearest_no_price)
            parts += VoltFuelText.hoursAt(context, c.station, now)
            val shut = VoltFuelText.isShut(c.station, now)
            val warning = if (shut) context.getString(R.string.volt_fuel_closed_now) else null
            Row(name, parts.joinToString(" · "), warning, c.station.lat, c.station.lon)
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

    private fun fuelName(code: FuelCode): Int = VoltFuelText.name(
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

    /** « Voir tout » for chargers: the nearest of the same request, enough to choose without a long list. */
    private const val ALL_CHARGERS = 10
    private const val MAP_SEARCH_MS = 3_000L
    private const val NANOS_PER_MS = 1_000_000L
    private const val MPS_TO_KMH = 3.6
    private const val MS_PER_S = 1000L
    private const val S_PER_DAY = 86_400L
    private const val PUMP_DIGITS = 3

    /** The map and the official file do not place a station at the same point. */
    private const val SAME_STATION_KM = 0.15
}
