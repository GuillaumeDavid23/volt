package fr.hexoria.volt.app.data

import app.organicmaps.BuildConfig
import app.organicmaps.sdk.maplayer.isolines.IsolinesManager

/**
 * Contour lines and relief shading need terrain files (.twm) that only Organic Maps serves today. A build with the
 * VoltNav map server neither offers nor draws them until VoltNav produces its own terrain (Alpha 6). Routing and the
 * energy model are unaffected: they read the altitudes stored inside the maps, never the terrain files.
 */
object VoltTerrain {
    /** True when the contour-lines layer may be offered (only builds still on Organic Maps servers). */
    @JvmStatic
    fun offered(): Boolean = BuildConfig.VOLT_MAPS_BASE_URL.isEmpty()

    /** Turns off a layer left on by an older version, so nothing asks for terrain files. */
    @JvmStatic
    fun applyAtStart() {
        if (!offered() && IsolinesManager.isEnabled()) IsolinesManager.setEnabled(false)
    }
}
