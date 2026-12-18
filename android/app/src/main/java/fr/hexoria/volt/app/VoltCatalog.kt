package fr.hexoria.volt.app

import android.content.Context
import android.os.SystemClock
import android.util.Log
import fr.hexoria.volt.ev.garage.VehicleCatalog

/** The open vehicle catalogue shipped in the APK (assets/volt/vehicle_catalog.json), read once on first use. */
object VoltCatalog {
    private const val TAG = "VoltCatalog"

    @Volatile
    private var cached: VehicleCatalog? = null

    /** Reads the catalogue (about 0.4 MB) the first time: call it off the main thread when possible. */
    @JvmStatic
    fun get(context: Context): VehicleCatalog = cached ?: synchronized(this) {
        cached ?: load(context).also { cached = it }
    }

    private fun load(context: Context): VehicleCatalog {
        val start = SystemClock.elapsedRealtime()
        val catalog = runCatching {
            context.assets.open("volt/${VehicleCatalog.FILE_NAME}").bufferedReader().use { it.readText() }
        }.map(VehicleCatalog::parse).getOrElse { VehicleCatalog(emptyList()) }
        Log.i(TAG, "${catalog.entries.size} vehicles read in ${SystemClock.elapsedRealtime() - start} ms")
        return catalog
    }
}
