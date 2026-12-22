package fr.hexoria.volt.app

import android.content.Context
import android.os.Handler
import android.os.Looper
import androidx.annotation.MainThread
import fr.hexoria.volt.app.data.VoltLiveData
import fr.hexoria.volt.ev.fuel.FuelPrices
import fr.hexoria.volt.ev.fuel.FuelPricesCache
import java.io.File
import java.util.concurrent.Executors

/**
 * The fuel prices kept on the phone, read once in the background. The download installs a new file in [cache] then
 * calls [refresh] ([update]); without network the last valid file serves, with its age said on screen.
 */
object VoltFuelPrices {
    private const val DIR = "fuel-prices"

    /** The only country published so far (docs/volt/places/FUEL_DATA.md). */
    private const val COUNTRY = "FR"

    private val worker = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())
    private var asked = false
    private var prices: FuelPrices? = null

    /** The screen that asked last, told once when the file read changes. */
    private var waiting: (() -> Unit)? = null

    @JvmStatic
    fun cache(context: Context) = FuelPricesCache(File(context.filesDir, DIR))

    /**
     * Null while the file is being read, and when none was ever installed; [onChange] is then called once it is read,
     * as when newer prices or brands replace it.
     */
    @MainThread
    @JvmStatic
    @JvmOverloads
    fun current(context: Context, onChange: (() -> Unit)? = null): FuelPrices? {
        if (onChange != null) waiting = onChange
        if (!asked) refresh(context)
        update(context)
        return prices
    }

    /** Downloads newer prices when they are due, then uses them at once. */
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
                if (read == null) return@post
                prices = read
                waiting.also { waiting = null }?.invoke()
            }
        }
    }
}
