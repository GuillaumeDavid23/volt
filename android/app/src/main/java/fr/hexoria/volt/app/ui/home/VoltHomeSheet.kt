package fr.hexoria.volt.app.ui.home

import android.app.Dialog
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.Space
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.core.view.isVisible
import androidx.core.widget.ImageViewCompat
import androidx.fragment.app.FragmentManager
import app.organicmaps.MwmActivity
import app.organicmaps.R
import app.organicmaps.sdk.bookmarks.data.BookmarkManager
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.bottomsheet.BottomSheetDialogFragment
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import fr.hexoria.volt.app.agenda.VoltAgenda
import fr.hexoria.volt.app.agenda.VoltAgendaRoute
import fr.hexoria.volt.app.agenda.VoltAgendaSection
import fr.hexoria.volt.app.trips.VoltSavedTrips
import fr.hexoria.volt.app.trips.VoltSavedTripsActivity
import fr.hexoria.volt.ev.VehicleDataProvider
import fr.hexoria.volt.ev.VoltVehicle
import fr.hexoria.volt.ev.places.ShortcutKind
import fr.hexoria.volt.ev.ui.HomeLayout

/**
 * Half and full levels of the home sheet (UI 2.1). It opens at half height over the map; drag up for the full
 * level, down to go back to the collapsed bar. Every entry opens an existing screen: no new data source.
 */
class VoltHomeSheet : BottomSheetDialogFragment() {
    private var listened: VehicleDataProvider? = null
    private val calendarPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        VoltAgenda.onAnswer(requireContext(), granted)
        view?.let(::bindAgenda)
    }
    private val vehicleListener = VehicleDataProvider.Listener { _, _ ->
        view?.let { v -> v.post { if (isAdded) bindVehicle(v) } }
    }

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View =
        inflater.inflate(R.layout.volt_home_sheet, container, false)

    override fun onCreateDialog(savedInstanceState: Bundle?): Dialog {
        val dialog = super.onCreateDialog(savedInstanceState) as BottomSheetDialog
        dialog.setOnShowListener {
            dialog.findViewById<View>(com.google.android.material.R.id.design_bottom_sheet)?.let {
                it.layoutParams.height = ViewGroup.LayoutParams.MATCH_PARENT
                it.requestLayout()
            }
            with(dialog.behavior) {
                isFitToContents = false
                halfExpandedRatio = HALF_RATIO
                skipCollapsed = true
                state = BottomSheetBehavior.STATE_HALF_EXPANDED
            }
        }
        return dialog
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        val activity = requireActivity()
        view.findViewById<View>(R.id.volt_sheet_search).setOnClickListener {
            dismiss()
            VoltHomeActions.openSearch(activity)
        }
        view.findViewById<View>(R.id.volt_sheet_more).setOnClickListener {
            dismiss()
            activity.findViewById<View>(R.id.menu_button)?.performClick()
        }
        view.findViewById<View>(R.id.volt_sheet_places_all).setOnClickListener {
            dismiss()
            VoltHomeActions.openMyPlaces(activity)
        }
        bindVehicle(view)
        bindTiles(view.findViewById(R.id.volt_sheet_tiles))
        bindTrips(view)
        bindRecents(view)
        bindPlaces(view)
    }

    override fun onStart() {
        super.onStart()
        // The level may be typed on a form older than this sheet, kept when the phone was turned.
        listened = VoltVehicle.provider?.also { it.addListener(vehicleListener) }
        // Also back from the calendar or from the settings of the phone.
        view?.let(::bindAgenda)
    }

    override fun onStop() {
        listened?.removeListener(vehicleListener)
        listened = null
        super.onStop()
    }

    private fun bindVehicle(view: View) {
        VoltHomeVehicle.bind(view, requireActivity()) { if (isAdded) bindVehicle(view) }
    }

    private fun bindTiles(tiles: ViewGroup) {
        val activity = requireActivity()
        tiles.removeAllViews()
        val shortcuts = mutableListOf<HomeShortcut>()
        ShortcutKind.entries.forEach { kind ->
            shortcuts += VoltPlaceShortcuts.shortcut(activity, kind) { if (isAdded) bindTiles(tiles) }
        }
        val chargers = HomeShortcut(
            R.drawable.ic_volt_charging,
            getString(R.string.volt_home_chargers),
            getString(R.string.volt_home_chargers_nearby),
            energy = true,
        ) { VoltHomeActions.searchChargers(activity) }
        shortcuts += chargers
        shortcuts += HomeShortcut(R.drawable.ic_volt_star, getString(R.string.volt_my_places), null) {
            VoltHomeActions.openMyPlaces(activity)
        }
        layoutTiles(tiles, shortcuts) { row, shortcut -> addTile(row, shortcut) }
    }

    private fun addTile(tiles: ViewGroup, shortcut: HomeShortcut) {
        val tile = layoutInflater.inflate(R.layout.volt_home_tile, tiles, false)
        val iconView = tile.findViewById<ImageView>(R.id.volt_tile_icon)
        iconView.setImageResource(shortcut.icon)
        if (shortcut.energy) {
            ImageViewCompat.setImageTintList(
                iconView,
                ContextCompat.getColorStateList(tile.context, R.color.volt_energy),
            )
        }
        tile.findViewById<TextView>(R.id.volt_tile_title).text = shortcut.title
        tile.findViewById<TextView>(R.id.volt_tile_subtitle).apply {
            text = shortcut.subtitle
            isVisible = !shortcut.subtitle.isNullOrEmpty()
            if (shortcut.accentSubtitle) setTextColor(ContextCompat.getColor(context, R.color.volt_brand))
        }
        tile.contentDescription = shortcut.description
        tile.setOnClickListener {
            // Setting a place opens a dialog over the sheet; routing closes it.
            if (!shortcut.accentSubtitle) dismiss()
            shortcut.onClick()
        }
        shortcut.onLongClick?.let { longClick ->
            tile.setOnLongClickListener {
                longClick()
                true
            }
        }
        if (tiles.childCount > 0) {
            (tile.layoutParams as ViewGroup.MarginLayoutParams).marginStart =
                resources.getDimensionPixelSize(R.dimen.volt_space_s)
        }
        tiles.addView(tile)
    }

    /** The next appointments of the phone's calendar that have a place, one touch from being prepared. */
    private fun bindAgenda(view: View) {
        val activity = requireActivity()
        VoltAgenda.load(activity) { appointments ->
            if (this.view !== view) return@load
            VoltAgendaSection.bind(
                view,
                appointments,
                onAllow = ::askCalendar,
                onHide = {
                    VoltAgenda.setOn(activity, false)
                    bindAgenda(view)
                },
            ) {
                dismiss()
                (activity as? MwmActivity)?.let { map -> VoltAgendaRoute.go(map, it) }
            }
        }
    }

    /** Android no longer asks after two refusals: the settings of the app are then the only way. */
    private fun askCalendar() {
        val mayAsk = shouldShowRequestPermissionRationale(VoltAgenda.PERMISSION)
        if (mayAsk || !VoltAgenda.wasRefused(requireContext())) {
            calendarPermission.launch(VoltAgenda.PERMISSION)
            return
        }
        val app = Uri.fromParts("package", requireContext().packageName, null)
        startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, app))
    }

    /** The latest saved trips, one touch from being prepared; no section without any. */
    private fun bindTrips(view: View) {
        val activity = requireActivity()
        val list = view.findViewById<ViewGroup>(R.id.volt_sheet_trips)
        val trips = VoltSavedTrips.list(activity).trips.take(MAX_TRIPS)
        list.removeAllViews()
        trips.forEach { trip ->
            val row = layoutInflater.inflate(R.layout.volt_home_row, list, false)
            row.findViewById<ImageView>(R.id.volt_row_icon).setImageResource(R.drawable.ic_volt_route)
            row.findViewById<TextView>(R.id.volt_row_title).text = trip.name
            row.setOnClickListener {
                dismiss()
                VoltSavedTrips.openFrom(activity, trip)
            }
            list.addView(row)
        }
        list.isVisible = trips.isNotEmpty()
        view.findViewById<View>(R.id.volt_sheet_trips_header).isVisible = trips.isNotEmpty()
        view.findViewById<View>(R.id.volt_sheet_trips_all).setOnClickListener {
            dismiss()
            startActivity(VoltSavedTripsActivity.intent(activity))
        }
    }

    private fun bindRecents(view: View) {
        val activity = requireActivity()
        val list = view.findViewById<ViewGroup>(R.id.volt_sheet_recent)
        val recents = VoltRecents.load(MAX_RECENTS)
        list.removeAllViews()
        recents.forEach { query ->
            val row = layoutInflater.inflate(R.layout.volt_home_row, list, false)
            row.findViewById<TextView>(R.id.volt_row_title).text = query
            row.setOnClickListener {
                dismiss()
                VoltHomeActions.openSearch(activity, query)
            }
            list.addView(row)
        }
        // No section at all without recent searches: no placeholder text (A3 hybrid).
        list.isVisible = recents.isNotEmpty()
        view.findViewById<View>(R.id.volt_sheet_recent_header).isVisible = recents.isNotEmpty()
        view.findViewById<View>(R.id.volt_sheet_recent_clear).apply {
            isVisible = recents.isNotEmpty()
            setOnClickListener {
                MaterialAlertDialogBuilder(activity)
                    .setTitle(R.string.volt_home_clear_recent_title)
                    .setNegativeButton(R.string.cancel, null)
                    .setPositiveButton(R.string.volt_home_clear) { _, _ ->
                        VoltRecents.clear()
                        bindRecents(view)
                    }
                    .show()
            }
        }
    }

    private fun bindPlaces(view: View) {
        val activity = requireActivity()
        val cards = view.findViewById<ViewGroup>(R.id.volt_sheet_places)
        val categories = BookmarkManager.INSTANCE.categories
        cards.removeAllViews()
        categories.forEach { category ->
            val card = layoutInflater.inflate(R.layout.volt_home_list_card, cards, false)
            card.findViewById<TextView>(R.id.volt_list_title).text = category.name
            card.findViewById<TextView>(R.id.volt_list_subtitle).text =
                listCount(category.bookmarksCount, category.tracksCount)
            card.setOnClickListener {
                dismiss()
                VoltHomeActions.openList(activity, category)
            }
            cards.addView(card)
        }
        cards.isVisible = categories.isNotEmpty()
        view.findViewById<View>(R.id.volt_sheet_places_empty).isVisible = categories.isEmpty()
    }

    private fun listCount(bookmarks: Int, tracks: Int): String {
        val places = resources.getQuantityString(R.plurals.volt_home_places_count, bookmarks, bookmarks)
        if (tracks == 0) return places
        return places + " · " + resources.getQuantityString(R.plurals.volt_home_tracks_count, tracks, tracks)
    }

    companion object {
        const val TAG = "VoltHomeSheet"

        /**
         * Shortcut tiles in rows of four, or two when four would break words (narrow screen, large font): the same
         * tiles, never cut ([HomeLayout.tileColumns]).
         */
        internal fun layoutTiles(
            tiles: ViewGroup,
            shortcuts: List<HomeShortcut>,
            addTile: (ViewGroup, HomeShortcut) -> Unit,
        ) {
            val res = tiles.resources
            val config = res.configuration
            val padding = 2 * res.getDimension(R.dimen.volt_space_l) / res.displayMetrics.density
            val columns = HomeLayout.tileColumns(config.fontScale, (config.screenWidthDp - padding).toInt())
            shortcuts.chunked(columns).forEachIndexed { i, chunk ->
                val row = LinearLayout(tiles.context).apply { orientation = LinearLayout.HORIZONTAL }
                chunk.forEach { addTile(row, it) }
                // A short last row keeps the tile width of the others.
                repeat(columns - chunk.size) {
                    row.addView(
                        Space(tiles.context),
                        LinearLayout.LayoutParams(0, 0, 1f).apply {
                            marginStart = res.getDimensionPixelSize(R.dimen.volt_space_s)
                        },
                    )
                }
                val params = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                )
                if (i > 0) params.topMargin = res.getDimensionPixelSize(R.dimen.volt_space_s)
                tiles.addView(row, params)
            }
        }
        private const val HALF_RATIO = 0.55f
        private const val MAX_RECENTS = 6
        private const val MAX_TRIPS = 3

        @JvmStatic
        fun show(fragmentManager: FragmentManager) {
            if (fragmentManager.findFragmentByTag(TAG) == null && !fragmentManager.isStateSaved) {
                VoltHomeSheet().show(fragmentManager, TAG)
            }
        }
    }
}
