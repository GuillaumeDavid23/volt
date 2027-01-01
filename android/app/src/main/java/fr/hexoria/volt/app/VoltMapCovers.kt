package fr.hexoria.volt.app

import android.app.Activity
import android.content.ContextWrapper
import android.graphics.Rect
import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.ViewTreeObserver
import app.organicmaps.MwmApplication
import app.organicmaps.R
import app.organicmaps.sdk.Framework
import fr.hexoria.volt.app.ui.VoltMapAttributionView

/**
 * Tells the map engine which parts of the map are under the attribution and the map buttons, so that no name and no
 * icon of the map is drawn there. Lives with the attribution, which is on the map of the phone in every mode.
 */
object VoltMapCovers {
    /** The panels slide with the buttons: the map is told once they rest. */
    private const val REST_MS = 120L

    private val BUTTONS = listOf(
        R.id.layers_button,
        R.id.search_button_frame,
        R.id.btn_search,
        R.id.zoom_buttons_container,
        R.id.volt_whole_trip,
        R.id.my_position,
    )

    private val main by lazy { Handler(Looper.getMainLooper()) }
    private var follower: Follower? = null
    private var told = emptyList<Rect>()

    /** Engine call, replaced by JVM tests. */
    internal var tell: (IntArray) -> Unit = { Framework.nativeSetScreenObstacles(it) }

    fun attach(credit: View) {
        follower?.stop()
        follower = Follower(credit).also { it.start() }
    }

    /** The screen goes away: the map may be shown without its buttons, in the car for example. */
    fun detach(credit: View) {
        val gone = follower?.takeIf { it.credit === credit } ?: return
        gone.stop()
        follower = null
        // Created again at once, at a day or night change for example: names would come under the buttons meanwhile.
        if (!isChanging(credit)) send(emptyList())
    }

    private fun isChanging(view: View): Boolean =
        generateSequence(view.context) { (it as? ContextWrapper)?.baseContext }
            .firstNotNullOfOrNull { it as? Activity }?.isChangingConfigurations == true

    /** In pixels of the map; none before the map is laid out. */
    internal fun of(root: View): List<Rect> {
        val map = root.findViewById<View>(R.id.map)?.takeIf { it.width > 0 && it.height > 0 } ?: return emptyList()
        val on = VoltMapArea.box(map)
        val credit = shown(root, R.id.volt_map_attribution)?.let { VoltMapArea.pill(it) }
        val buttons = BUTTONS.mapNotNull { shown(root, it) }.map { VoltMapArea.box(it) }
        return (listOfNotNull(credit) + buttons).filter { it.intersect(on) }.onEach { it.offset(-on.left, -on.top) }
    }

    private fun shown(root: View, id: Int): View? =
        root.findViewById<View>(id)?.takeIf { it.isShown && it.width > 0 && it.height > 0 }

    private fun send(covers: List<Rect>) {
        if (covers == told) return
        told = covers
        tell(covers.flatMap { listOf(it.left, it.top, it.right, it.bottom) }.toIntArray())
    }

    private class Follower(val credit: View) :
        ViewTreeObserver.OnPreDrawListener,
        Runnable {
        private val observer = credit.viewTreeObserver
        private var seen = emptyList<Rect>()

        fun start() = observer.addOnPreDrawListener(this)

        fun stop() {
            main.removeCallbacks(this)
            (if (observer.isAlive) observer else credit.viewTreeObserver).removeOnPreDrawListener(this)
        }

        override fun onPreDraw(): Boolean {
            (credit as? VoltMapAttributionView)?.settle()
            val covers = of(credit.rootView)
            if (covers != seen) {
                seen = covers
                main.removeCallbacks(this)
                main.postDelayed(this, REST_MS)
            }
            return true
        }

        override fun run() {
            val app = credit.context.applicationContext as? MwmApplication
            send(if (app?.displayManager?.isCarDisplayUsed == true) emptyList() else seen)
        }
    }
}
