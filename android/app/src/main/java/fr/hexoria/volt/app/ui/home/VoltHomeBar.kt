package fr.hexoria.volt.app.ui.home

import android.annotation.SuppressLint
import android.app.Activity
import android.content.res.Configuration
import android.view.GestureDetector
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import androidx.annotation.VisibleForTesting
import androidx.core.content.ContextCompat
import androidx.core.view.isVisible
import androidx.core.widget.ImageViewCompat
import androidx.fragment.app.Fragment
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ViewModelProvider
import app.organicmaps.MwmActivity
import app.organicmaps.MwmApplication
import app.organicmaps.R
import app.organicmaps.routing.RoutingPlanViewModel
import fr.hexoria.volt.app.VoltNearest
import fr.hexoria.volt.app.agenda.VoltAgenda
import fr.hexoria.volt.app.agenda.VoltAgendaRoute
import fr.hexoria.volt.app.agenda.VoltAgendaSection
import fr.hexoria.volt.app.maps.VoltNearbyMapsActivity
import fr.hexoria.volt.app.maps.VoltOfflineDownload
import fr.hexoria.volt.ev.VehicleDataProvider
import fr.hexoria.volt.ev.VoltVehicle
import fr.hexoria.volt.ev.agenda.Appointments
import fr.hexoria.volt.ev.packs.OfflineStatus
import fr.hexoria.volt.ev.packs.OfflineView
import fr.hexoria.volt.ev.packs.SearchPart
import fr.hexoria.volt.ev.places.ShortcutKind
import fr.hexoria.volt.ev.ui.HomeLayout
import kotlin.math.abs

/**
 * Collapsed level of the home sheet (UI 2.1), shown in place of the former bottom bar of the map.
 * "Where to?" opens the search sheet, the grid opens the Plus menu (both keep their former ids, so
 * MapButtonsController wires them), a swipe up or a tap on the handle opens [VoltHomeSheet].
 */
object VoltHomeBar {

    /** Binds the bar of a map buttons frame; no-op for the navigation layout, which has no bar. */
    @JvmStatic
    fun bind(frame: View, fragment: Fragment) {
        val bar = frame.findViewById<ViewGroup>(R.id.volt_home_bar) ?: return
        val searchButton = bar.findViewById<View>(R.id.btn_search)
        bar.findViewById<View>(R.id.volt_home_search).setOnClickListener { searchButton.performClick() }
        bar.findViewById<View>(R.id.volt_home_handle).setOnClickListener { openSheet(fragment) }
        val swipe = swipeUpDetector(bar) { openSheet(fragment) }
        listOf(R.id.volt_home_bar, R.id.volt_home_handle, R.id.volt_home_search).forEach {
            attachSwipe(bar.findViewById(it), swipe)
        }
        keepMapButtonsAbove(frame, bar)
        val activity = fragment.requireActivity()
        val placePage = ViewModelProvider(activity)[RoutingPlanViewModel::class.java].isPlacePageActive
        placePage.observe(fragment.viewLifecycleOwner) { hideUnderPlacePage(bar, it) }
        // The provider the listener was added to: a vehicle change may replace VoltVehicle.provider meanwhile.
        var listened: VehicleDataProvider? = null
        val vehicleListener = VehicleDataProvider.Listener { _, _ ->
            bar.post { fragment.activity?.let { VoltHomeVehicle.bind(bar, it) { refresh(bar, fragment) } } }
        }
        var download = VoltOfflineDownload.view?.run { status to search }
        val downloadListener = VoltOfflineDownload.Listener {
            val now = it?.run { status to search }
            if (now != download) {
                download = now
                bar.post { if (fragment.isAdded) refresh(bar, fragment) }
            }
        }
        val placesListener = { refresh(bar, fragment) }
        fragment.viewLifecycleOwner.lifecycle.addObserver(
            object : DefaultLifecycleObserver {
                override fun onResume(owner: LifecycleOwner) {
                    VoltPlaceStore.onChanged = placesListener
                    refresh(bar, fragment)
                    // The calendar may have changed while another app was in front.
                    val known = VoltAgenda.latest
                    VoltAgenda.load(activity) { if (it != known && fragment.isAdded) refresh(bar, fragment) }
                    listened = VoltVehicle.provider?.also { it.addListener(vehicleListener) }
                    VoltOfflineDownload.addListener(downloadListener)
                }

                override fun onPause(owner: LifecycleOwner) {
                    listened?.removeListener(vehicleListener)
                    listened = null
                    VoltOfflineDownload.removeListener(downloadListener)
                }

                override fun onDestroy(owner: LifecycleOwner) {
                    // The next bar may be there already, after a rotation.
                    if (VoltPlaceStore.onChanged === placesListener) VoltPlaceStore.onChanged = null
                }
            },
        )
    }

    /**
     * In portrait the place page takes the whole width, and a short one (the destination, on arrival) is lower than the
     * bar: it cut « Où va-t-on ? » in two. Invisible, not gone: the map buttons keep their place above the bar.
     */
    @VisibleForTesting
    fun hideUnderPlacePage(bar: View, placePageActive: Boolean) {
        val portrait = bar.resources.configuration.orientation != Configuration.ORIENTATION_LANDSCAPE
        bar.visibility = if (placePageActive && portrait) View.INVISIBLE else View.VISIBLE
    }

    private fun openSheet(fragment: Fragment) {
        if (fragment.isAdded) VoltHomeSheet.show(fragment.parentFragmentManager)
    }

    /**
     * The right map buttons stay above the bar, whose height follows the vehicle card and the font size. The former
     * fixed clearance is the minimum; a hidden bar (route planning) keeps it.
     */
    private fun keepMapButtonsAbove(frame: View, bar: View) {
        val buttons = frame.findViewById<View>(R.id.map_buttons_inner_right) ?: return
        val bottom = bar.parent as? View ?: return
        val minimum = frame.resources.getDimensionPixelSize(R.dimen.volt_home_bar_clearance)
        frame.viewTreeObserver.addOnGlobalLayoutListener {
            val wanted = if (bottom.isShown) maxOf(minimum, bottom.height) else minimum
            val params = buttons.layoutParams as? ViewGroup.MarginLayoutParams ?: return@addOnGlobalLayoutListener
            if (params.bottomMargin != wanted) {
                params.bottomMargin = wanted
                buttons.layoutParams = params
            }
        }
    }

    /**
     * Idle bar (Alpha 5): « Où va-t-on ? », the menu and the vehicle line, plus compact Home and Work chips only
     * once they are set (no distance: the sheet has room for it). Chargers, recents and setting a place are one swipe
     * up, in [VoltHomeSheet]. The fixed "My places" chip keeps its id for MapButtonsController but is hidden: My
     * places is in the menu.
     */
    fun refresh(bar: View, fragment: Fragment) {
        val chips = bar.findViewById<ViewGroup>(R.id.volt_home_chips) ?: return
        val activity = fragment.activity ?: return
        VoltHomeVehicle.bind(bar, activity) { refresh(bar, fragment) }
        val fixed = chips.findViewById<View>(R.id.btn_bookmarks)
        chips.removeAllViews()
        (unfinishedDownload(activity, VoltOfflineDownload.view) ?: nearbyMapsOffer(activity))?.let {
            chips.addView(chip(chips, it))
        }
        Appointments.soon(VoltAgenda.latest, System.currentTimeMillis())?.let { next ->
            val go = { (activity as? MwmActivity)?.let { VoltAgendaRoute.go(it, next) } }
            chips.addView(chip(chips, VoltAgendaSection.chip(activity, next) { go() }))
        }
        VoltNearest.kinds(activity).forEach { kind -> chips.addView(chip(chips, nearest(activity, kind))) }
        ShortcutKind.entries.forEach { kind ->
            val place = VoltPlaceStore.get(activity, kind) ?: return@forEach
            val compact = HomeShortcut(
                VoltPlaceShortcuts.icon(kind),
                VoltPlaceShortcuts.title(activity, kind),
                subtitle = null,
            ) { VoltPlaceShortcuts.routeTo(activity, place) }
            chips.addView(chip(chips, compact))
        }
        fixed?.let {
            it.isVisible = false
            chips.addView(it)
        }
        bar.findViewById<View>(R.id.volt_home_chips_scroll)?.isVisible = (0 until chips.childCount).any {
            chips.getChildAt(it).isVisible
        }
    }

    /**
     * Maps asked for and not all there yet, or their detailed search still held up by the network, the Wi-Fi or the
     * space: one tap leads to their progress, to go on with them or give them up.
     */
    internal fun unfinishedDownload(activity: Activity, view: OfflineView?): HomeShortcut? {
        val subtitle = when (view?.status) {
            null, OfflineStatus.READY -> return null

            OfflineStatus.MAPS_READY -> {
                if (view.search !in SEARCH_HELD_UP) return null
                R.string.volt_home_maps_search
            }

            OfflineStatus.RUNNING -> R.string.volt_home_maps_running

            OfflineStatus.PAUSED, OfflineStatus.INTERRUPTED, OfflineStatus.REFUSED -> R.string.volt_home_maps_left
        }
        return HomeShortcut(
            R.drawable.ic_volt_set_offline,
            activity.getString(R.string.volt_home_maps),
            activity.getString(subtitle),
            accentSubtitle = true,
        ) { activity.startActivity(VoltNearbyMapsActivity.intent(activity)) }
    }

    /**
     * First launch only: "Maps around you" leads the chips once the position is known, until the
     * user opens it (the screen also marks it offered). Nothing is downloaded without the screen.
     */
    private fun nearbyMapsOffer(activity: Activity): HomeShortcut? {
        if (!VoltNearbyMapsActivity.shouldOffer(activity)) return null
        if (MwmApplication.from(activity).locationHelper.savedLocation == null) return null
        return HomeShortcut(
            R.drawable.ic_volt_pin,
            activity.getString(R.string.volt_nearby_title),
            activity.getString(R.string.volt_home_nearby_offer),
            accentSubtitle = true,
        ) {
            VoltNearbyMapsActivity.markOffered(activity)
            activity.startActivity(VoltNearbyMapsActivity.intent(activity))
        }
    }

    /** « Nearest charger » or « nearest station »: three choices, ahead first when driving ([VoltNearest]). */
    private fun nearest(activity: Activity, kind: VoltNearest.Kind): HomeShortcut {
        val charger = kind == VoltNearest.Kind.CHARGER
        return HomeShortcut(
            if (charger) R.drawable.ic_volt_charging else R.drawable.ic_volt_a451_fuel,
            activity.getString(if (charger) R.string.volt_nearest_charger_chip else R.string.volt_nearest_fuel_chip),
            activity.getString(R.string.volt_nearest_chip_hint),
            energy = charger,
        ) { VoltNearest.show(activity, kind) }
    }

    internal fun chip(parent: ViewGroup, shortcut: HomeShortcut): View {
        val view = LayoutInflater.from(parent.context).inflate(R.layout.volt_home_chip, parent, false)
        val iconView = view.findViewById<ImageView>(R.id.volt_chip_icon)
        iconView.setImageResource(shortcut.icon)
        if (shortcut.energy) {
            ImageViewCompat.setImageTintList(
                iconView,
                ContextCompat.getColorStateList(view.context, R.color.volt_energy),
            )
        }
        val title = view.findViewById<TextView>(R.id.volt_chip_title)
        title.text = shortcut.title
        val subtitle = view.findViewById<TextView>(R.id.volt_chip_subtitle)
        // Room grows with the font so « Set address » or « < 0.1 km » is never cut.
        val config = parent.resources.configuration
        val maxText = (
            HomeLayout.chipTextMaxDp(config.fontScale, config.screenWidthDp) *
                parent.resources.displayMetrics.density
            ).toInt()
        title.maxWidth = maxText
        subtitle.maxWidth = maxText
        subtitle.isSingleLine = false
        subtitle.maxLines = 2
        subtitle.apply {
            text = shortcut.subtitle
            isVisible = !shortcut.subtitle.isNullOrEmpty()
            if (shortcut.accentSubtitle) setTextColor(ContextCompat.getColor(context, R.color.volt_brand))
        }
        view.contentDescription = shortcut.description
        view.setOnClickListener { shortcut.onClick() }
        shortcut.onLongClick?.let { longClick ->
            view.setOnLongClickListener {
                longClick()
                true
            }
        }
        return view
    }

    private fun swipeUpDetector(bar: View, onSwipeUp: () -> Unit): GestureDetector {
        val threshold = bar.resources.getDimension(R.dimen.volt_home_swipe_open)
        return GestureDetector(
            bar.context,
            object : GestureDetector.SimpleOnGestureListener() {
                override fun onFling(e1: MotionEvent?, e2: MotionEvent, velocityX: Float, velocityY: Float): Boolean {
                    val start = e1 ?: return false
                    val dy = e2.rawY - start.rawY
                    val dx = e2.rawX - start.rawX
                    if (dy < -threshold && abs(dy) > abs(dx)) {
                        onSwipeUp()
                        return true
                    }
                    return false
                }
            },
        )
    }

    // The listener only watches: returning false keeps the views' own clicks.
    @SuppressLint("ClickableViewAccessibility")
    private fun attachSwipe(view: View, detector: GestureDetector) {
        view.setOnTouchListener { _, event ->
            detector.onTouchEvent(event)
            false
        }
    }

    /** What the person can act on; without access, or without a file for the region, there is nothing to finish. */
    private val SEARCH_HELD_UP = setOf(SearchPart.UNREACHABLE, SearchPart.WAITING_WIFI, SearchPart.NO_SPACE)
}
