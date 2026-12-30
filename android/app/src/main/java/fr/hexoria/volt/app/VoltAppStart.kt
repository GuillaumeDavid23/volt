package fr.hexoria.volt.app

import android.app.Application
import app.organicmaps.BuildConfig
import app.organicmaps.sdk.Router
import fr.hexoria.volt.app.diagnostics.VoltDiagnostics
import fr.hexoria.volt.app.diagnostics.VoltFreezeLog
import fr.hexoria.volt.app.notification.VoltChargeNotification
import fr.hexoria.volt.app.places.VoltPlacesStore
import fr.hexoria.volt.app.radar.SpeedAssistCenter
import fr.hexoria.volt.app.smart.VoltSmart
import fr.hexoria.volt.app.tables.VoltTables
import fr.hexoria.volt.app.telemetry.VoltTelemetryHost
import fr.hexoria.volt.app.testers.VoltTesters
import fr.hexoria.volt.app.ui.VoltRouteVehicle
import fr.hexoria.volt.app.ui.home.VoltPlaceStore
import fr.hexoria.volt.app.voice.VoltNavVoice
import fr.hexoria.volt.ev.VoltVehicle
import fr.hexoria.volt.ev.places.PlaceShortcutProvider
import fr.hexoria.volt.ev.places.PlaceShortcutSource
import java.util.EnumSet

/**
 * VoltNav hooks of [app.organicmaps.MwmApplication], split by whether the native core exists.
 *
 * Application.onCreate runs before the splash screen creates the core (initOrganicMaps): a native call made
 * there aborts the process on `CHECK(p)` in checked_ptr.cpp (Alpha 2 crash at every start). Anything that
 * calls the core goes in [onCoreReady]. VoltAppStartTest runs [beforeCore] without the native library.
 */
object VoltAppStart {
    /** From Application.onCreate: pure Kotlin/Java setup and listeners only, no native call. */
    @JvmStatic
    fun beforeCore(app: Application) {
        // Android's default agent names the phone model: no server needs it (docs/volt/GOOGLE_PLAY_DATA_SAFETY.md).
        System.setProperty("http.agent", "VoltNav/${BuildConfig.VERSION_NAME}")
        // An electric car navigator: not on foot, by bike, by bus, nor as the crow flies (Guillaume, 27/12).
        Router.offer(EnumSet.of(Router.Vehicle))
        VoltTables.start(app) // before anything reads a table
        VoltSetup.start(app)
        VoltRouteCharging.init(app)
        VoltMapChargers.init(app)
        VoltChargeTariffs.init(app)
        VoltMealBreak.init(app)
        VoltTripPrep.init(app)
        VoltChargeAvailability.init(app)
        VoltTripResume.init(app)
        VoltCarPosition.init(app)
        VoltVehicle.charging = { VoltChargeShown.now(app, it) }
        VoltChargeNotification.refresh(app)
        VoltPlanningCamera.init()
        VoltGuidanceSignal.init(app)
        VoltRouteChanges.init(app)
        VoltRouteSearch.init()
        VoltEconomyRoute.init(app)
        VoltDriveRoutes.init(app)
        VoltSmart.init(app)
        VoltRouteVehicle.init(app)
        fr.hexoria.volt.app.ui.VoltTripFeedback.init(app)
        VoltNavVoice.init(app)
        // Android Auto reads Home and Work through libs/ev, without depending on the app module.
        PlaceShortcutProvider.source = PlaceShortcutSource { VoltPlaceStore.get(app, it) }
        fr.hexoria.volt.app.traffic.TrafficCenter.applyDefault(app)
        VoltTesters.schedule(app)
        VoltTables.schedule(app)
        VoltTelemetryHost.init(app) // before the crash handler, so a crash can carry the last events
        VoltDiagnostics.install(app)
        VoltLifecycle.install(app) // memory pressure: frees what no guidance needs (VoltNav Natural)
    }

    /** Once the maps are ready (MapsReadiness), on the main thread: the core can be called. */
    @JvmStatic
    fun onCoreReady(app: Application) {
        VehicleAppearanceStore.apply(app)
        VoltGarage.onCoreReady(app)
        VoltPlacesStore.loadInBackground(app)
        SpeedAssistCenter.disableCoreCameraWarnings(app)
        VoltTelemetryHost.onCoreReady(app)
        VoltFuelPrices.update(app)
        fr.hexoria.volt.app.traffic.TrafficCenter.warmUp(app)
        VoltMapChargers.onCoreReady()
        if (BuildConfig.DEBUG) VoltFreezeLog.start()
    }
}
