package fr.hexoria.volt.app.ui

import android.app.Application
import android.view.LayoutInflater
import android.widget.TextView
import androidx.appcompat.view.ContextThemeWrapper
import app.organicmaps.R
import fr.hexoria.volt.ev.ChargingStation
import fr.hexoria.volt.ev.Connector
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** « 6 points » of a 120 kW station of which 4 give 22 kW sent drivers to two fast points thinking there were six. */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35], qualifiers = "fr")
class VoltChargerPointsTest {
    private val ctx = ContextThemeWrapper(RuntimeEnvironment.getApplication(), R.style.MwmTheme)

    private fun station(points: Int?, fast: Int?) = ChargingStation(
        id = "S",
        name = "S",
        lat = 45.0,
        lon = 5.0,
        maxPowerKw = 120.0,
        connectors = setOf(Connector.CCS, Connector.TYPE2),
        pointCount = points,
        source = "IRVE",
        fastPointCount = fast,
    )

    @Test
    fun theFastPointsAreToldApartOnlyWhenThereAreSlowerOnes() {
        assertEquals("6, dont 2 de 50 kW ou plus", VoltChargerCard.points(ctx, station(6, 2)))
        assertEquals("6", VoltChargerCard.points(ctx, station(6, 6)))
        // A pack downloaded before the count existed.
        assertEquals("6", VoltChargerCard.points(ctx, station(6, null)))
        assertNull(VoltChargerCard.points(ctx, station(null, 2)))
    }

    @Test
    fun thePlacePageTellsThemUnderTheCount() {
        val card = LayoutInflater.from(ctx).inflate(R.layout.volt_place_charger, null)
        VoltChargerSample.render(card)
        val label = card.findViewById<TextView>(R.id.volt_charger_points_label).text
        assertEquals("Points de charge, dont 2 de 50 kW ou plus", label.toString())
    }
}
