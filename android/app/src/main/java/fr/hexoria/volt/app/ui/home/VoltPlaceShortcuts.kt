package fr.hexoria.volt.app.ui.home

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.text.format.DateFormat
import android.view.View
import android.widget.Toast
import androidx.core.view.isVisible
import app.organicmaps.MwmActivity
import app.organicmaps.MwmApplication
import app.organicmaps.R
import app.organicmaps.sdk.Framework
import app.organicmaps.sdk.bookmarks.data.MapObject
import app.organicmaps.sdk.routing.RoutingController
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import fr.hexoria.volt.app.VoltAvoidAreas
import fr.hexoria.volt.app.VoltGarage
import fr.hexoria.volt.app.VoltUsualCharge
import fr.hexoria.volt.app.ui.VoltStayDialog
import fr.hexoria.volt.ev.places.PlaceShortcut
import fr.hexoria.volt.ev.places.ShortcutDistance
import fr.hexoria.volt.ev.places.ShortcutKind
import java.util.Date

/** Home and Work shortcuts: labels, route, and how to set them (current position or a place card). */
object VoltPlaceShortcuts {
    fun title(context: Context, kind: ShortcutKind): String = context.getString(
        when (kind) {
            ShortcutKind.HOME -> R.string.volt_place_home
            ShortcutKind.WORK -> R.string.volt_place_work
        },
    )

    fun icon(kind: ShortcutKind): Int = when (kind) {
        ShortcutKind.HOME -> R.drawable.ic_volt_home
        ShortcutKind.WORK -> R.drawable.ic_volt_work
    }

    /**
     * Approximate distance (a straight line) from the last known position, marked « ≈ », or the place name when the
     * position is unknown. Never a driving time or distance: the home sheet has not computed any route.
     */
    fun subtitle(context: Context, place: PlaceShortcut?): String {
        if (place == null) return context.getString(R.string.volt_home_place_set_address)
        val here = MwmApplication.from(context).locationHelper.savedLocation
        val km = here?.let { place.straightLineKmFrom(it.latitude, it.longitude) }
        val label = ShortcutDistance.label(km) ?: return place.name
        return context.getString(R.string.volt_home_place_straight, label)
    }

    internal fun shortcut(activity: Activity, kind: ShortcutKind, onChanged: () -> Unit): HomeShortcut {
        val place = VoltPlaceStore.get(activity, kind)
        return HomeShortcut(
            icon(kind),
            title(activity, kind),
            subtitle(activity, place),
            accentSubtitle = place == null,
            onLongClick = place?.let { { edit(activity, kind, onChanged) } },
        ) {
            if (place == null) choose(activity, kind, onChanged) else routeTo(activity, place)
        }
    }

    const val EXTRA_ROUTE_TO = "fr.hexoria.volt.ROUTE_TO"
    const val EXTRA_OPEN_SEARCH = "fr.hexoria.volt.OPEN_SEARCH"

    fun mapIntent(context: Context): Intent =
        Intent(context, MwmActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP)

    /** Route from the current position; from another screen, the map opens first. */
    fun routeTo(activity: Activity, place: PlaceShortcut) {
        if (activity is MwmActivity) {
            activity.startLocationToPoint(destination(activity, place))
        } else {
            activity.startActivity(mapIntent(activity).putExtra(EXTRA_ROUTE_TO, place.kind.key))
        }
    }

    /** Named « Domicile » or « Travail »: the name kept is an address, or a date when there was none. */
    internal fun destination(context: Context, place: PlaceShortcut): MapObject =
        MapObject.createMapObject(MapObject.API_POINT, title(context, place.kind), "", place.lat, place.lon)

    /** Requests of My places to the map. Returns true when the intent was one of them. */
    @JvmStatic
    fun handleIntent(activity: MwmActivity, intent: Intent): Boolean {
        if (intent.getBooleanExtra(EXTRA_OPEN_SEARCH, false)) {
            activity.showSearch("")
            return true
        }
        val key = intent.getStringExtra(EXTRA_ROUTE_TO) ?: return false
        val kind = ShortcutKind.entries.firstOrNull { it.key == key } ?: return true
        VoltPlaceStore.get(activity, kind)?.let { routeTo(activity, it) }
        return true
    }

    /** Not set yet: the current position, or a hint to pick the place from its card. */
    fun choose(activity: Activity, kind: ShortcutKind, onChanged: () -> Unit) {
        val here = MwmApplication.from(activity).locationHelper.savedLocation
        val builder = MaterialAlertDialogBuilder(activity)
            .setTitle(activity.getString(R.string.volt_place_set_title, title(activity, kind)))
            .setMessage(activity.getString(R.string.volt_place_set_hint, title(activity, kind)))
            .setNegativeButton(R.string.cancel, null)
        if (here != null) {
            builder.setPositiveButton(R.string.volt_place_use_position) { _, _ ->
                save(
                    activity,
                    kind,
                    positionName(activity, here.latitude, here.longitude),
                    here.latitude,
                    here.longitude,
                )
                onChanged()
            }
        }
        builder.show()
    }

    private fun edit(activity: Activity, kind: ShortcutKind, onChanged: () -> Unit) {
        MaterialAlertDialogBuilder(activity)
            .setTitle(title(activity, kind))
            .setItems(
                arrayOf(
                    activity.getString(R.string.volt_place_change),
                    activity.getString(R.string.volt_place_charge),
                    activity.getString(R.string.volt_place_clear),
                ),
            ) { _, which ->
                when (which) {
                    0 -> choose(activity, kind, onChanged)

                    1 -> askCharge(activity, kind)

                    else -> {
                        VoltPlaceStore.clear(activity, kind)
                        VoltUsualCharge.set(activity, kind, null)
                        onChanged()
                    }
                }
            }
            .show()
    }

    fun save(context: Context, kind: ShortcutKind, name: String, lat: Double, lon: Double) {
        if (!PlaceShortcut.isValidPosition(lat, lon)) return
        VoltPlaceStore.set(context, PlaceShortcut(kind, name.ifBlank { title(context, kind) }, lat, lon))
        Toast.makeText(context, context.getString(R.string.volt_place_saved, title(context, kind)), Toast.LENGTH_SHORT)
            .show()
        if (VoltGarage.selected(context)?.toEnergyProfile() != null) askCharge(context, kind)
    }

    /** « Rechargez-vous la voiture ici ? »: how fast, or not at all. */
    private fun askCharge(context: Context, kind: ShortcutKind) {
        val now = VoltUsualCharge.kw(context, kind)
        val names = listOf(context.getString(R.string.volt_place_charge_none)) +
            CHARGE_KW.map { context.getString(R.string.volt_place_charge_kw, VoltStayDialog.kw(context, it)) }
        MaterialAlertDialogBuilder(context)
            .setTitle(context.getString(R.string.volt_place_charge_title, title(context, kind)))
            .setSingleChoiceItems(names.toTypedArray(), CHARGE_KW.indexOfFirst { it == now?.toFloat() } + 1) { d, i ->
                VoltUsualCharge.set(context, kind, CHARGE_KW.getOrNull(i - 1)?.toDouble())
                d.dismiss()
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun positionName(context: Context, lat: Double, lon: Double): String {
        val address = runCatching { Framework.nativeGetAddress(lat, lon) }.getOrNull()
        if (!address.isNullOrBlank()) return address
        return context.getString(R.string.volt_place_position_of, DateFormat.getDateFormat(context).format(Date()))
    }

    /** From 130 % fonts, Home and Work get a full row each so their labels are never cut. */
    internal fun stackForLargeFont(row: View) {
        val buttons = row.findViewById<android.widget.LinearLayout>(R.id.volt_place_save_row)
        val large = row.resources.configuration.fontScale >= LARGE_FONT
        buttons.orientation =
            if (large) android.widget.LinearLayout.VERTICAL else android.widget.LinearLayout.HORIZONTAL
        val gap = row.resources.getDimensionPixelSize(R.dimen.volt_space_s)
        listOf(R.id.volt_place_set_home, R.id.volt_place_set_work, R.id.volt_place_avoid).forEachIndexed { i, id ->
            val button = buttons.findViewById<com.google.android.material.button.MaterialButton>(id)
            // Large fonts: full-width rows, icon before the label; otherwise tiles, icon above.
            button.iconGravity = if (large) {
                com.google.android.material.button.MaterialButton.ICON_GRAVITY_TEXT_START
            } else {
                com.google.android.material.button.MaterialButton.ICON_GRAVITY_TOP
            }
            button.minHeight = row.resources.getDimensionPixelSize(
                if (large) R.dimen.volt_fin2place_row_min else R.dimen.volt_fin2place_tile_min,
            )
            button.layoutParams = android.widget.LinearLayout.LayoutParams(
                if (large) android.view.ViewGroup.LayoutParams.MATCH_PARENT else 0,
                // Side by side, tiles share the height of the tallest one (two-line label).
                if (large) {
                    android.view.ViewGroup.LayoutParams.WRAP_CONTENT
                } else {
                    android.view.ViewGroup.LayoutParams.MATCH_PARENT
                },
                if (large) 0f else 1f,
            ).apply {
                if (i > 0) if (large) topMargin = gap else marginStart = gap
            }
        }
    }

    /** Household socket, reinforced socket, then the common wall boxes. */
    private val CHARGE_KW = listOf(2.3f, 3.7f, 7.4f, 11f, 22f)

    private const val LARGE_FONT = 1.3f

    /** "Set as Home / Work" row of the place page; hidden for tracks and the track being recorded. */
    @JvmStatic
    fun bindPlacePage(row: View?, mapObject: MapObject?) {
        if (row == null) return
        row.isVisible = mapObject != null && !mapObject.isTrack && !mapObject.isTrackRecording
        if (mapObject == null || !row.isVisible) return
        val name = mapObject.title.ifBlank { mapObject.subtitle }
        row.findViewById<View>(R.id.volt_place_set_home).setOnClickListener {
            save(it.context, ShortcutKind.HOME, name, mapObject.lat, mapObject.lon)
        }
        row.findViewById<View>(R.id.volt_place_set_work).setOnClickListener {
            save(it.context, ShortcutKind.WORK, name, mapObject.lat, mapObject.lon)
        }
        stackForLargeFont(row)
        // Not while driving: a new area only rebuilds a planned route, never the one being followed.
        row.findViewById<View>(R.id.volt_place_avoid).isVisible = !RoutingController.get().isNavigating
        row.findViewById<View>(R.id.volt_place_avoid).setOnClickListener {
            avoid(it.context, name, mapObject.lat, mapObject.lon)
        }
    }

    private fun avoid(context: Context, name: String, lat: Double, lon: Double) {
        VoltAvoidAreas.addCircle(lat, lon, AVOID_RADIUS_M, name, strict = true, expiresAtMs = null) ?: return
        Toast.makeText(context, context.getString(R.string.volt_place_avoid_added, name), Toast.LENGTH_LONG).show()
    }

    private const val AVOID_RADIUS_M = 1000.0
}
