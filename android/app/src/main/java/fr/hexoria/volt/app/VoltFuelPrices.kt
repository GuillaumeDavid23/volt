package fr.hexoria.volt.app

import android.content.Context
import android.os.Handler
import android.os.Looper
import androidx.annotation.MainThread
import app.organicmaps.MwmApplication
import fr.hexoria.volt.app.data.VoltLiveData
import fr.hexoria.volt.ev.fuel.FuelCode
import fr.hexoria.volt.ev.fuel.FuelPrices
import fr.hexoria.volt.ev.fuel.FuelPricesCache
import fr.hexoria.volt.ev.garage.FuelType
import java.io.File
import java.util.concurrent.Executors
import kotlin.math.floor

/**
 * The fuel prices kept on the phone, read once in the background. The download installs a new file in [cache] then
 * calls [refresh] ([update]); without network the last valid file serves, with its age said on screen.
 */
object VoltFuelPrices {
    private const val DIR = "fuel-prices"

    /** The only country published so far (docs/volt/places/FUEL_DATA.md). */
    private const val COUNTRY = "FR"

    /** Screens that may wait at once for the first prices (route cost, fuel plan, guidance). */
    private const val MAX_WAITING = 8
    private const val USUAL_GRID = 20.0
    private const val MS_PER_S = 1000L

    private val worker = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())
    private var asked = false
    private var prices: FuelPrices? = null
    private val waiting = mutableListOf<() -> Unit>()

    /** Changes each time a prices or brands file is read again: plans built on an older one are redone. */
    @Volatile
    var version = 0
        private set

    /** No prices file on the phone, once it was looked for: no station can be named. */
    @get:MainThread
    val missing: Boolean get() = version > 0 && prices == null

    /** The prices already read, without looking for any. */
    @get:MainThread
    val loaded: FuelPrices? get() = prices

    private var usualFor: List<Any>? = null
    private var usual: Double? = null

    /** What a litre of [fuel] usually costs around the car; null without a position or enough recent prices. */
    @MainThread
    fun usual(context: Context, fuel: FuelType): Double? {
        val known = prices ?: return null
        val here = (context.applicationContext as? MwmApplication)?.locationHelper?.savedLocation ?: return null
        // About 5 km: worked out again only when the car has gone further, or the prices changed.
        val key = listOf(version, fuel, floor(here.latitude * USUAL_GRID), floor(here.longitude * USUAL_GRID))
        if (key != usualFor) {
            usualFor = key
            val nowS = System.currentTimeMillis() / MS_PER_S
            usual = known.typicalNear(here.latitude, here.longitude, FuelCode.of(fuel), nowS)
        }
        return usual
    }

    @JvmStatic
    fun cache(context: Context) = FuelPricesCache(File(context.filesDir, DIR))

    /**
     * Null while the file is being read, and when none was ever installed. [onLoaded] runs once on the main thread
     * when a read finishes while null was returned, so an open screen shows the prices as soon as they are there.
     */
    @MainThread
    @JvmStatic
    @JvmOverloads
    fun current(context: Context, onLoaded: (() -> Unit)? = null): FuelPrices? {
        if (!asked) refresh(context)
        update(context)
        if (prices == null && onLoaded != null) {
            waiting += onLoaded
            // A screen redrawn while no file exists asks again each time: only the latest requests are kept.
            while (waiting.size > MAX_WAITING) waiting.removeAt(0)
        }
        return prices
    }

    /** Downloads newer prices or brands when they are due, then uses them at once. */
    fun update(context: Context) = VoltLiveData.refreshFuelIfDue(context) { outcome ->
        if (outcome is VoltLiveData.Outcome.Updated) refresh(context)
    }

    /** Reads the installed file again. Any thread. */
    @JvmStatic
    fun refresh(context: Context) {
        val app = context.applicationContext
        asked = true
        worker.execute {
            val read = cache(app).load(COUNTRY)
            main.post {
                prices = read ?: prices
                version++
                if (prices != null) {
                    val ready = waiting.toList()
                    waiting.clear()
                    ready.forEach { it() }
                }
            }
        }
    }
}
