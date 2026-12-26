package fr.hexoria.volt.app.ui

import android.widget.TextView
import androidx.annotation.StringRes
import androidx.core.content.ContextCompat
import androidx.core.view.isVisible
import app.organicmaps.R
import app.organicmaps.sdk.Router
import app.organicmaps.sdk.routing.RoutingOptions
import fr.hexoria.volt.app.VoltRouteAvoids
import fr.hexoria.volt.app.VoltRouteSearch

/** The way to the route comparison, or why there is none: others are searched, or no other one was found. */
object VoltCompareLine {
    /** What to say with a single route, null for nothing (a trip whose other routes are not looked for). */
    @StringRes
    fun alone(): Int? = when {
        VoltRouteSearch.isSearching() -> R.string.volt_drive_routes_searching
        !VoltRouteSearch.foundNone() -> null
        avoids() -> R.string.volt_drive_routes_none_options
        else -> R.string.volt_drive_routes_none
    }

    private fun avoids(): Boolean =
        VoltRouteAvoids.current().isNotEmpty() || RoutingOptions.hasAnyOptions(Router.Vehicle)

    fun bind(line: TextView, routes: Int, @StringRes alone: Int?, onCompare: () -> Unit) {
        val ctx = line.context
        val compare = routes > 1
        line.isVisible = compare || alone != null
        line.isEnabled = compare
        line.text = when {
            compare -> ctx.getString(R.string.volt_drive_routes_compare, routes)
            else -> alone?.let { ctx.getString(it) }
        }
        val color = if (compare) R.color.volt_brand else R.color.volt_on_surface_secondary
        line.setTextColor(ContextCompat.getColor(ctx, color))
        line.setOnClickListener { onCompare() }
    }
}
