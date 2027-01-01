package fr.hexoria.volt.app.maps

import android.graphics.Bitmap
import android.widget.LinearLayout
import android.widget.ScrollView
import androidx.appcompat.app.AppCompatActivity
import app.organicmaps.R
import app.organicmaps.sdk.downloader.MapManager
import fr.hexoria.volt.app.VoltAppStartTest
import fr.hexoria.volt.app.ui.VoltScreenshots
import fr.hexoria.volt.ev.packs.MapPart
import fr.hexoria.volt.ev.packs.OfflineRegion
import fr.hexoria.volt.ev.packs.OfflineStatus
import fr.hexoria.volt.ev.packs.OfflineView
import fr.hexoria.volt.ev.packs.SearchPart
import java.io.File
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.ArgumentMatchers.anyString
import org.mockito.MockedStatic
import org.mockito.Mockito.mockStatic
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Every state of the download card must lay out; pictures are written only when VOLT_SCREENSHOTS_DIR is set. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(
    sdk = [34],
    application = VoltAppStartTest.NoCoreApplication::class,
    instrumentedPackages = ["app.organicmaps.sdk"],
)
class VoltOfflineCardScreenshots {
    private val views = listOf(
        view(OfflineStatus.RUNNING, SearchPart.DOWNLOADING),
        view(OfflineStatus.PAUSED, SearchPart.DOWNLOADING),
        view(OfflineStatus.INTERRUPTED, SearchPart.UNREACHABLE),
        view(OfflineStatus.INTERRUPTED, SearchPart.DENIED).copy(
            regions = listOf(
                OfflineRegion("Somme", MapPart.NOT_WRITTEN, SearchPart.DENIED),
                OfflineRegion("Oise", MapPart.INSTALLED, SearchPart.DENIED),
            ),
        ),
        view(OfflineStatus.MAPS_READY, SearchPart.WAITING_WIFI, 2),
        view(OfflineStatus.READY, SearchPart.READY, 2),
        view(OfflineStatus.READY, SearchPart.DENIED, 2),
        view(OfflineStatus.RUNNING, SearchPart.WAITING_WIFI, 2).copy(
            regions = listOf(
                OfflineRegion("Somme", MapPart.INSTALLED, SearchPart.READY),
                OfflineRegion("Pas-de-Calais", MapPart.ACTIVE, SearchPart.CHECKING),
                OfflineRegion("Oise", MapPart.MISSING, SearchPart.CHECKING, paused = true),
                OfflineRegion("Aisne", MapPart.INSTALLED, SearchPart.WAITING_WIFI),
            ),
        ),
    )

    private fun view(status: OfflineStatus, search: SearchPart, ready: Int = 1) =
        OfflineView(status, 45_000_000, 98_000_000, ready, 2, search)

    private lateinit var core: MockedStatic<MapManager>

    @Before
    fun names() {
        core = mockStatic(MapManager::class.java)
        core.`when`<String> { MapManager.nativeGetName(anyString()) }.thenAnswer { it.getArgument<String>(0) }
    }

    @After
    fun stop() = core.close()

    @Test
    fun day() = capture("notnight", 412, 1f)

    @Test
    fun night() = capture("night", 412, 1f)

    @Test
    fun smallScreenAndDoubleFont() = capture("notnight", 320, 2f)

    private fun capture(theme: String, width: Int, font: Float) {
        RuntimeEnvironment.setQualifiers("fr-rFR-w${width}dp-h${(1300 * font).toInt()}dp-port-$theme-xhdpi")
        RuntimeEnvironment.setFontScale(font)
        val controller = Robolectric.buildActivity(AppCompatActivity::class.java)
        controller.get().setTheme(R.style.MwmTheme)
        val a = controller.setup().get()
        val list = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL }
        a.setContentView(ScrollView(a).apply { addView(list) })
        for (v in views) {
            val card = VoltOfflineCard(a).apply { setBackgroundResource(R.drawable.bg_volt_section) }
            val space = a.resources.getDimensionPixelSize(R.dimen.volt_space_l)
            card.setPadding(space, space, space, space)
            list.addView(card, LinearLayout.LayoutParams(-1, -2).apply { setMargins(space, space, space, 0) })
            card.show(v)
        }
        val bitmap = VoltScreenshots.capture(a.window.decorView)
        System.getenv("VOLT_SCREENSHOTS_DIR")?.let { dir ->
            val file = File(dir, "offline/card-$width-$theme.png").also { it.parentFile?.mkdirs() }
            file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
        bitmap.recycle()
    }
}
