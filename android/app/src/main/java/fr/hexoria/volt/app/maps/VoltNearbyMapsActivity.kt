package fr.hexoria.volt.app.maps

import android.Manifest.permission.ACCESS_COARSE_LOCATION
import android.Manifest.permission.ACCESS_FINE_LOCATION
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.location.Location
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts.RequestMultiplePermissions
import androidx.core.content.edit
import androidx.core.view.isVisible
import androidx.fragment.app.Fragment
import androidx.preference.PreferenceManager
import app.organicmaps.MwmApplication
import app.organicmaps.R
import app.organicmaps.downloader.MapManagerHelper
import app.organicmaps.sdk.Framework
import app.organicmaps.sdk.downloader.CountryItem
import app.organicmaps.sdk.downloader.MapManager
import app.organicmaps.sdk.location.LocationListener
import app.organicmaps.sdk.location.LocationUtils
import app.organicmaps.sdk.util.ConnectionState
import app.organicmaps.sdk.util.StringUtils
import com.google.android.material.button.MaterialButtonToggleGroup
import com.google.android.material.checkbox.MaterialCheckBox
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import fr.hexoria.volt.app.VoltBatteryUi
import fr.hexoria.volt.app.data.VoltDataManager
import fr.hexoria.volt.app.testers.TesterStore
import fr.hexoria.volt.app.testers.VoltTesters
import fr.hexoria.volt.app.ui.VoltHaptics
import fr.hexoria.volt.app.ui.VoltToolbarActivity
import fr.hexoria.volt.ev.maps.DepartmentMaps
import fr.hexoria.volt.ev.maps.GeoPoint
import fr.hexoria.volt.ev.maps.MapBatchPlan
import fr.hexoria.volt.ev.maps.MapBatchPlanner
import fr.hexoria.volt.ev.maps.NearbyRadius
import fr.hexoria.volt.ev.maps.NearbyRegions
import fr.hexoria.volt.ev.maps.NearbySection
import fr.hexoria.volt.ev.maps.NearbySections
import fr.hexoria.volt.ev.maps.NetworkKind
import fr.hexoria.volt.ev.maps.RegionCandidate
import fr.hexoria.volt.ev.maps.RegionState
import fr.hexoria.volt.ev.packs.OfflineView
import fr.hexoria.volt.ev.packs.SearchPart
import java.io.File
import java.util.concurrent.Executors
import kotlin.math.roundToInt

/**
 * "Maps around you": regions within 25, 50 or 100 km, their size, and one confirmed download.
 * Nothing is downloaded before the user presses the button; the app's mobile data rules apply after it.
 * The entry points (menu, settings) belong to the UX 2.1 work; [intent] is the only way in.
 */
class VoltNearbyMapsActivity : VoltToolbarActivity() {
    override fun getFragmentClass(): Class<out Fragment> = VoltNearbyMapsFragment::class.java

    override fun getToolbarTitle(): Int = R.string.volt_nearby_title

    companion object {
        private const val KEY_OFFERED = "volt_nearby_offered"

        @JvmStatic
        fun intent(context: Context): Intent = Intent(context, VoltNearbyMapsActivity::class.java)

        internal const val EXTRA_FIRST_RUN = "first_run"

        /** From the first run: once the download is started, back to it rather than staying on the progress. */
        fun firstRunIntent(context: Context): Intent = intent(context).putExtra(EXTRA_FIRST_RUN, true)

        /**
         * First launch proposal: true until the screen was offered once. The caller (UX 2.1) decides where
         * and when to show the proposal, then calls [markOffered]; the screen itself never downloads alone.
         */
        @JvmStatic
        fun shouldOffer(context: Context): Boolean =
            !PreferenceManager.getDefaultSharedPreferences(context).getBoolean(KEY_OFFERED, false)

        @JvmStatic
        fun markOffered(context: Context) =
            PreferenceManager.getDefaultSharedPreferences(context).edit { putBoolean(KEY_OFFERED, true) }
    }
}

class VoltNearbyMapsFragment : Fragment() {
    private lateinit var radiusGroup: MaterialButtonToggleGroup
    private lateinit var status: TextView
    private lateinit var list: LinearLayout
    private lateinit var summary: TextView
    private lateinit var download: Button
    private lateinit var locate: Button

    private val worker = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())
    private var candidates: List<RegionCandidate> = emptyList()
    private val selected = LinkedHashSet<String>()

    /** Ticked or unticked by hand: kept over a rotation and another radius, where the proposal is made again. */
    private val choices = LinkedHashMap<String, Boolean>()

    /** The maps to update when the list was made: they keep their place in it once updated. */
    private var updates: Set<String> = emptySet()
    private var plan: MapBatchPlan? = null
    private var generation = 0

    private val firstFix = object : LocationListener {
        override fun onLocationUpdated(location: Location) {
            if (isLastKnown(location)) return // Handed over at once: still not where the car is now.
            MwmApplication.from(requireContext()).locationHelper.removeListener(this)
            search(savedRadius())
        }
    }

    /** The age of a last known position is said: it grows while the screen stays open. */
    private val tellAge = object : Runnable {
        override fun run() {
            if (candidates.isNotEmpty()) {
                status.text = statusText(savedRadius(), candidates)
            }
            main.postDelayed(this, AGE_REFRESH_MS)
        }
    }

    private val askLocation = registerForActivityResult(RequestMultiplePermissions()) { granted ->
        if (granted.values.any { it }) {
            waitForFix() // The question may only have paused this screen.
        } else if (!shouldShowRequestPermissionRationale(ACCESS_COARSE_LOCATION)) {
            // Refused for good, the system asks nothing any more: only its settings can change that.
            open(
                Intent(
                    Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.fromParts("package", requireContext().packageName, null),
                ),
            )
        }
    }

    /** Bytes of the search files that come with [plan]. */
    private var searchBytes = 0L

    /** What the rows depend on in the download shown above them, not its search files. */
    private var downloadStep: List<Any?>? = null

    // The size of the search files is known once the server was read.
    private val onPacks = VoltDataManager.Listener {
        if (candidates.isNotEmpty()) if (searches() == searchesShown) refreshPlan() else refreshRows()
    }

    /** What the rows say of the detailed search of the maps on the phone. */
    private var searchesShown: List<SearchPart?> = emptyList()

    private fun searches() = candidates.map { searchOf(it) }

    /** Null while there is nothing sure to say: a check that starts again must not make the list blink. */
    private fun searchOf(c: RegionCandidate): SearchPart? = VoltOfflineDownload.search(c.id)
        .takeIf { c.state == RegionState.INSTALLED && it != SearchPart.CHECKING && it != SearchPart.UNREACHABLE }

    private fun paused(id: String) = id in VoltOfflineDownload.view?.paused.orEmpty()

    // A map that arrives or leaves the queue changes its row.
    private val onDownload = VoltOfflineDownload.Listener {
        val step = step(it)
        if (step != downloadStep) {
            downloadStep = step
            refreshRows()
        }
    }

    private fun step(v: OfflineView?): List<Any?>? =
        v?.let { listOf(it.maps, it.mapsReady, it.paused, it.status.takeIf { _ -> it.mapsReady < it.maps }) }

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View =
        inflater.inflate(R.layout.volt_screen_nearby_maps, container, false)

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        radiusGroup = view.findViewById(R.id.volt_nearby_radius)
        status = view.findViewById(R.id.volt_nearby_status)
        list = view.findViewById(R.id.volt_nearby_list)
        summary = view.findViewById(R.id.volt_nearby_summary)
        download = view.findViewById(R.id.volt_nearby_download)
        locate = view.findViewById(R.id.volt_nearby_locate)
        locate.setOnClickListener { turnOnLocation() }
        savedInstanceState?.run {
            getStringArray(KEY_TICKED)?.forEach { choices[it] = true }
            getStringArray(KEY_UNTICKED)?.forEach { choices[it] = false }
        }
        if (app.organicmaps.BuildConfig.VOLT_MAPS_BASE_URL.isNotEmpty()) {
            view.findViewById<TextView>(R.id.volt_nearby_hint).setText(R.string.volt_nearby_hint_voltnav)
        }

        radiusGroup.check(buttonFor(savedRadius()))
        radiusGroup.addOnButtonCheckedListener { _, id, checked ->
            if (!checked) return@addOnButtonCheckedListener
            val radius = radiusFor(id)
            prefs().edit { putInt(KEY_RADIUS, radius.km) }
            search(radius)
        }
        download.setOnClickListener {
            VoltHaptics.confirm(it)
            startDownload()
        }
        showOutside(view)
        // Once the screen was seen, from any entry, the first launch proposal is not needed any more.
        VoltNearbyMapsActivity.markOffered(requireContext())
        downloadStep = step(VoltOfflineDownload.view)
        search(savedRadius())
        VoltDataManager.addListener(onPacks)
        VoltOfflineDownload.addListener(onDownload)
    }

    /** Maps kept from an older list: on the phone, but nothing on this screen can offer or update them. */
    private fun showOutside(view: View) {
        val names = MapManager.nativeGetNamesOutsideTheList()
        view.findViewById<View>(R.id.volt_nearby_outside).isVisible = names.isNotEmpty()
        if (names.isEmpty()) return
        view.findViewById<TextView>(R.id.volt_nearby_outside_names).text = names.sorted().joinToString()
        view.findViewById<TextView>(R.id.volt_nearby_outside_detail).text =
            resources.getQuantityString(R.plurals.volt_nearby_outside, names.size)
    }

    override fun onDestroyView() {
        VoltDataManager.removeListener(onPacks)
        VoltOfflineDownload.removeListener(onDownload)
        super.onDestroyView()
    }

    override fun onStart() {
        super.onStart()
        waitForFix() // Also the return from the location settings.
        main.postDelayed(tellAge, AGE_REFRESH_MS)
    }

    private fun waitForFix() {
        val helper = MwmApplication.from(requireContext()).locationHelper
        if (helper.savedLocation?.let(::isLastKnown) == false) return
        if (locating()) helper.start()
        search(savedRadius())
        helper.removeListener(firstFix)
        helper.addListener(firstFix)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        val (ticked, unticked) = choices.keys.partition { choices[it] == true }
        outState.putStringArray(KEY_TICKED, ticked.toTypedArray())
        outState.putStringArray(KEY_UNTICKED, unticked.toTypedArray())
    }

    private fun locating() = LocationUtils.checkLocationPermission(requireContext()) &&
        LocationUtils.areLocationServicesTurnedOn(requireContext())

    /** Not followed any more, or not for a while: the car may be elsewhere, which the screen says. */
    private fun isLastKnown(location: Location) = !locating() || ageMs(location) > LAST_KNOWN_MS

    private fun ageMs(location: Location) =
        (SystemClock.elapsedRealtimeNanos() - location.elapsedRealtimeNanos) / NANOS_PER_MS

    private fun showLocate() {
        locate.isVisible = !locating()
        val permitted = LocationUtils.checkLocationPermission(requireContext())
        locate.setText(if (permitted) R.string.volt_nearby_locate else R.string.volt_nearby_allow_location)
    }

    private fun turnOnLocation() {
        if (!LocationUtils.checkLocationPermission(requireContext())) {
            askLocation.launch(arrayOf(ACCESS_COARSE_LOCATION, ACCESS_FINE_LOCATION))
        } else {
            open(Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS))
        }
    }

    private fun open(settings: Intent) {
        try {
            startActivity(settings)
        } catch (_: ActivityNotFoundException) {
            // The message above already says what to turn on.
        }
    }

    override fun onStop() {
        main.removeCallbacks(tellAge)
        MwmApplication.from(requireContext()).locationHelper.removeListener(firstFix)
        super.onStop()
    }

    override fun onDestroy() {
        worker.shutdownNow()
        super.onDestroy()
    }

    private fun search(radius: NearbyRadius) {
        val location = MwmApplication.from(requireContext()).locationHelper.savedLocation
        showLocate()
        if (location == null) {
            // On a new phone the first fix takes a few seconds: said, then the search starts by itself.
            val proposed = withElsewhere(emptyList())
            select(proposed)
            show(
                getString(if (locating()) R.string.volt_nearby_locating else R.string.volt_nearby_no_location),
                proposed,
            )
            checkPacks(proposed)
            return
        }
        val center = GeoPoint(location.latitude, location.longitude)
        val token = ++generation
        show(getString(R.string.volt_nearby_searching), emptyList())
        worker.execute {
            val points = NearbyRegions.samplePoints(center, radius.km.toDouble())
            val ids = MapManager.nativeFindCountries(
                DoubleArray(points.size) { points[it].lat },
                DoubleArray(points.size) { points[it].lon },
            )
            val regions = NearbyRegions.rank(center, points, ids.toList())
            main.post {
                if (token != generation || !isAdded) return@post
                val found = withElsewhere(regions.map { candidate(it.id, it.distanceKm) })
                select(found)
                show(statusText(radius, found), found)
                checkPacks(found)
            }
        }
    }

    /**
     * The maps to propose wherever the phone is: those named by the invitation, and those on the phone to update, which
     * the figure on the menu counts. Never downloaded alone.
     */
    private fun withElsewhere(found: List<RegionCandidate>): List<RegionCandidate> {
        updates = VoltMapUpdates.outdated()
        val invited = TesterStore(requireContext()).departments.flatMap(DepartmentMaps::of)
        return found + (invited + updates - found.map { it.id }.toSet()).distinct()
            .map { candidate(it, Double.POSITIVE_INFINITY) }
    }

    private fun select(found: List<RegionCandidate>) {
        val offered = MapBatchPlanner.offer(found)
        selected.clear()
        // What the user paused only comes back when chosen again.
        selected += MapBatchPlanner.defaultSelection(offered.filterNot { paused(it.id) })
        for (c in offered) {
            val ticked = choices[c.id] ?: continue
            if (ticked) selected += c.id else selected -= c.id
        }
    }

    private fun checkPacks(found: List<RegionCandidate>) {
        val ids = found.map { it.id }.toSet()
        if (ids.isNotEmpty() && VoltDataManager.missingBytes(ids) == null) {
            VoltDataManager.check(requireContext(), ids)
        }
    }

    /** The same regions with their new state: neither the position nor the server is asked again. */
    private fun refreshRows() {
        if (candidates.isEmpty()) return
        val found = candidates.map { candidate(it.id, it.distanceKm) }
        selected.retainAll(MapBatchPlanner.offer(found).map { it.id }.toSet())
        show(statusText(savedRadius(), found), found)
    }

    /** Reads the region's state from the map storage; this runs on the main thread like the downloader. */
    private fun candidate(id: String, distanceKm: Double): RegionCandidate {
        val item = CountryItem.fill(id)
        val state = when (item.status) {
            CountryItem.STATUS_DOWNLOADABLE, CountryItem.STATUS_FAILED -> RegionState.ABSENT

            // UPDATABLE also covers a missing terrain layer; only a newer map counts as outdated here.
            CountryItem.STATUS_UPDATABLE ->
                if (MapManager.nativeHasLatestVersion(id)) RegionState.INSTALLED else RegionState.OUTDATED

            CountryItem.STATUS_PROGRESS, CountryItem.STATUS_ENQUEUED, CountryItem.STATUS_APPLYING ->
                RegionState.IN_QUEUE

            else -> RegionState.INSTALLED
        }
        val bytes = if (state == RegionState.ABSENT || state == RegionState.OUTDATED) {
            // Map and contour lines, like the downloader: a region without them shows as to update.
            MapManager.nativeGetDownloadSize(arrayOf(id), state == RegionState.ABSENT)
        } else {
            0L
        }
        return RegionCandidate(id, item.name ?: id, distanceKm, state, bytes)
    }

    private fun statusText(radius: NearbyRadius, all: List<RegionCandidate>): String {
        val location = MwmApplication.from(requireContext()).locationHelper.savedLocation
            ?: return status.text.toString()
        val found = all.filter { it.distanceKm.isFinite() }
        val old = location.takeIf(::isLastKnown)?.let {
            getString(R.string.volt_nearby_last_position, VoltBatteryUi.age(requireContext(), ageMs(it)))
        }
        val elsewhere = MapBatchPlanner.offer(all).count { it.distanceKm.isInfinite() && it.id in updates }
        val toUpdate = if (elsewhere == 0) {
            null
        } else {
            resources.getQuantityString(R.plurals.volt_nearby_elsewhere_updates, elsewhere, elsewhere)
        }
        return listOfNotNull(old, foundText(radius, found, MapBatchPlanner.offer(found)), toUpdate).joinToString("\n")
    }

    private fun foundText(radius: NearbyRadius, found: List<RegionCandidate>, offered: List<RegionCandidate>): String =
        when {
            found.isEmpty() -> getString(R.string.volt_nearby_none, radius.km)

            offered.isEmpty() && found.any { it.state == RegionState.IN_QUEUE } -> resources.getQuantityString(
                R.plurals.volt_nearby_coming,
                found.size,
                found.size,
                radius.km,
                found.count { it.state == RegionState.IN_QUEUE },
            )

            offered.isEmpty() -> resources.getQuantityString(
                R.plurals.volt_nearby_all_present,
                found.size,
                found.size,
                radius.km,
            )

            // Maps to update are on the phone too (campaign of 22/12: 37 maps to update showed "0 already").
            else -> resources.getQuantityString(
                R.plurals.volt_nearby_found,
                found.size,
                found.size,
                radius.km,
                found.count { it.state == RegionState.INSTALLED || it.state == RegionState.OUTDATED },
            )
        }

    private fun show(message: String, found: List<RegionCandidate>) {
        candidates = found
        status.text = message
        searchesShown = searches()
        list.removeAllViews()
        val inflater = LayoutInflater.from(requireContext())
        // A3: on this phone, in progress, then the regions offered for download, each under its own heading.
        for ((section, regions) in NearbySections.of(found)) {
            val header = inflater.inflate(R.layout.volt_nearby_section_header, list, false) as TextView
            header.setText(sectionTitle(section))
            list.addView(header)
            for (c in regions) list.addView(row(c))
        }
        refreshPlan()
    }

    private fun sectionTitle(section: NearbySection): Int = when (section) {
        NearbySection.ON_PHONE -> R.string.volt_garage_a45_maps_downloaded
        NearbySection.IN_PROGRESS -> R.string.volt_garage_a45_maps_queued
        NearbySection.TO_DOWNLOAD -> R.string.volt_garage_a45_maps_offered
    }

    private fun where(id: String, km: Double): String = when {
        km.isInfinite() && id in updates -> getString(R.string.volt_nearby_elsewhere)
        km.isInfinite() -> getString(R.string.volt_nearby_proposed)
        km.roundToInt() == 0 -> getString(R.string.volt_nearby_here)
        else -> getString(R.string.volt_nearby_km, km.roundToInt())
    }

    private fun row(c: RegionCandidate): View {
        val view = LayoutInflater.from(requireContext()).inflate(R.layout.volt_nearby_map_row, list, false)
        val where = where(c.id, c.distanceKm)
        val detail = when (c.state) {
            RegionState.ABSENT ->
                size(c.downloadBytes).let { if (paused(c.id)) getString(R.string.volt_nearby_paused, it) else it }

            RegionState.OUTDATED -> getString(R.string.volt_nearby_update, size(c.downloadBytes))

            RegionState.INSTALLED ->
                getString(searchOf(c)?.let(VoltOfflineCard::installedOf) ?: R.string.volt_nearby_installed)

            RegionState.IN_QUEUE -> getString(R.string.volt_nearby_queued)
        }
        view.findViewById<TextView>(R.id.volt_nearby_row_name).text = c.name
        view.findViewById<TextView>(R.id.volt_nearby_row_detail).text =
            getString(R.string.volt_garage_a45_maps_row, where, detail)
        val selectable = c.state == RegionState.ABSENT || c.state == RegionState.OUTDATED
        view.findViewById<View>(R.id.volt_nearby_row_done).visibility =
            if (c.state == RegionState.INSTALLED) View.VISIBLE else View.GONE
        val box = view.findViewById<MaterialCheckBox>(R.id.volt_nearby_row_check)
        if (selectable) {
            box.visibility = View.VISIBLE
            box.isChecked = c.id in selected
            box.contentDescription = getString(R.string.volt_nearby_row, c.name, where, detail)
            box.setOnCheckedChangeListener { _, checked ->
                if (checked) selected += c.id else selected -= c.id
                choices[c.id] = checked
                refreshPlan()
            }
            // The whole row toggles the box, as every settings row does.
            view.setOnClickListener { box.toggle() }
        } else {
            view.isClickable = false
            view.background = null
        }
        return view
    }

    private fun refreshPlan() {
        val free = File(Framework.nativeGetWritableDir()).usableSpace
        searchBytes = VoltDataManager.missingBytes(selected).takeIf { selected.isNotEmpty() } ?: 0L
        val p = MapBatchPlanner.plan(candidates, selected, free - searchBytes, network())
        plan = p
        download.isEnabled = p.canDownload
        download.text = if (p.selected.isEmpty()) {
            getString(R.string.volt_nearby_download_none)
        } else {
            resources.getQuantityString(
                R.plurals.volt_nearby_download,
                p.selected.size,
                p.selected.size,
                size(p.totalBytes + searchBytes),
            )
        }
        summary.visibility = if (p.selected.isEmpty()) View.GONE else View.VISIBLE
        summary.text = summaryText(p)
    }

    private fun summaryText(p: MapBatchPlan): String = when (p.blocker) {
        MapBatchPlan.Blocker.NOT_ENOUGH_SPACE ->
            getString(R.string.volt_nearby_no_space, size(MapBatchPlanner.FREE_SPACE_MARGIN_BYTES))

        MapBatchPlan.Blocker.OFFLINE -> getString(R.string.volt_nearby_offline)

        MapBatchPlan.Blocker.NOTHING_SELECTED, null -> {
            val base = getString(
                if (p.usesMobileData) R.string.volt_nearby_summary_mobile else R.string.volt_nearby_summary_wifi,
                size(p.totalBytes + searchBytes),
                size(p.freeBytesAfter.coerceAtLeast(0)),
            )
            listOfNotNull(
                base,
                searchText(p),
                getString(R.string.volt_nearby_over_limit_hint).takeIf { p.overLimits.isNotEmpty() },
            ).joinToString("\n")
        }
    }

    /** What the detailed search of the chosen regions will be, before the download. */
    private fun searchText(p: MapBatchPlan): String? {
        val without = VoltDataManager.withoutSearch(selected)
        val included = if (searchBytes > 0) getString(R.string.volt_offline_included, size(searchBytes)) else null
        return when {
            p.selected.isEmpty() -> null

            // Who has no access and only wants maps has not asked for anything else yet.
            VoltDataManager.state.lastError == VoltDataManager.ACCESS_DENIED ->
                getString(VoltOfflineCard.refusedText(requireContext()))
                    .takeIf { VoltTesters.whyRefused(requireContext()) != VoltTesters.FilesAccess.NONE }

            without == null -> null

            without == selected -> getString(R.string.volt_offline_search_none)

            without.isEmpty() -> included

            else -> listOfNotNull(
                included,
                getString(R.string.volt_offline_missing, VoltOfflineCard.names(without)),
            ).joinToString("\n")
        }
    }

    /** Past 10 maps or 1 GB the user confirms once more, with the numbers; storage and network rules still apply. */
    private fun confirmOverLimits(p: MapBatchPlan, onConfirm: () -> Unit) {
        if (p.overLimits.isEmpty()) {
            onConfirm()
            return
        }
        MaterialAlertDialogBuilder(requireContext(), R.style.MwmTheme_AlertDialog)
            .setTitle(R.string.volt_nearby_over_limit_title)
            .setMessage(
                getString(
                    R.string.volt_nearby_over_limit_message,
                    p.selected.size,
                    size(p.totalBytes),
                    MapBatchPlanner.MAX_REGIONS,
                    size(MapBatchPlanner.MAX_BYTES),
                ),
            )
            .setNegativeButton(R.string.cancel, null)
            .setPositiveButton(R.string.volt_nearby_over_limit_confirm) { _, _ -> onConfirm() }
            .show()
    }

    private fun startDownload() {
        val p = plan?.takeIf { it.canDownload } ?: return
        val context = requireContext()
        val absent = p.selected.filter { it.state == RegionState.ABSENT }.map { it.id }.toTypedArray()
        val outdated = p.selected.filter { it.state == RegionState.OUTDATED }.map { it.id }
        confirmOverLimits(p) {
            // Same checks as the downloader: free space, then the mobile data question when not on Wi-Fi.
            MapManagerHelper.warnOn3g(context, p.totalBytes + searchBytes) {
                if (absent.isNotEmpty()) MapManagerHelper.startDownload(context, absent, true)
                outdated.forEach { MapManagerHelper.startUpdate(context, it) }
                choices.clear()
                TesterStore(context).departments = emptyList() // asked for: the queue remembers them now
                if (activity?.intent?.getBooleanExtra(VoltNearbyMapsActivity.EXTRA_FIRST_RUN, false) == true) {
                    activity?.finish()
                } else {
                    (view as? ScrollView)?.smoothScrollTo(0, 0) // to the progress
                }
            }
        }
    }

    private fun network(): NetworkKind = when {
        ConnectionState.INSTANCE.isWifiConnected -> NetworkKind.WIFI
        ConnectionState.INSTANCE.isMobileConnected -> NetworkKind.MOBILE
        else -> NetworkKind.OFFLINE
    }

    private fun size(bytes: Long): String = StringUtils.getFileSizeString(requireContext(), bytes)

    private fun prefs() = PreferenceManager.getDefaultSharedPreferences(requireContext())

    private fun savedRadius(): NearbyRadius = NearbyRadius.ofKm(prefs().getInt(KEY_RADIUS, NearbyRadius.DEFAULT.km))

    private fun buttonFor(r: NearbyRadius): Int = when (r) {
        NearbyRadius.KM_25 -> R.id.volt_nearby_25
        NearbyRadius.KM_50 -> R.id.volt_nearby_50
        NearbyRadius.KM_100 -> R.id.volt_nearby_100
    }

    private fun radiusFor(id: Int): NearbyRadius = when (id) {
        R.id.volt_nearby_50 -> NearbyRadius.KM_50
        R.id.volt_nearby_100 -> NearbyRadius.KM_100
        else -> NearbyRadius.KM_25
    }

    private companion object {
        const val KEY_RADIUS = "volt_nearby_radius_km"
        const val KEY_TICKED = "ticked"
        const val KEY_UNTICKED = "unticked"
        const val LAST_KNOWN_MS = 10 * 60_000L
        const val AGE_REFRESH_MS = 10_000L
        const val NANOS_PER_MS = 1_000_000L
    }
}
