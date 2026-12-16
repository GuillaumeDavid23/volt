package fr.hexoria.volt.app

import android.app.Application
import fr.hexoria.volt.app.voice.VoltNavVoice

/**
 * VoltNav hooks of [app.organicmaps.MwmApplication], split by whether the native core exists.
 *
 * Application.onCreate runs before the splash screen creates the core (initOrganicMaps): a native call made
 * there aborts the process on `CHECK(p)` in checked_ptr.cpp (crash at every start found in Alpha 2).
 * Anything that calls the core goes in [onCoreReady]. VoltAppStartTest runs [beforeCore] without the native library.
 */
object VoltAppStart {
    /** From Application.onCreate: pure Kotlin/Java setup and listeners only, no native call. */
    @JvmStatic
    fun beforeCore(app: Application) {
        VoltSetup.start(app)
        VoltRouteCharging.init(app)
        VoltNavVoice.init(app)
    }

    /** Once the maps are ready (MapsReadiness), on the main thread: the core can be called. */
    @JvmStatic
    fun onCoreReady(app: Application) {
        VehicleAppearanceStore.apply(app)
        VoltSetup.disableCoreCameraWarnings(app)
    }
}
