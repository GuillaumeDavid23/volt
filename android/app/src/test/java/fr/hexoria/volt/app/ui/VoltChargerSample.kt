package fr.hexoria.volt.app.ui

import android.view.View
import fr.hexoria.volt.ev.ChargerSummary
import fr.hexoria.volt.ev.ChargingStation
import fr.hexoria.volt.ev.Connector
import fr.hexoria.volt.ev.GridStationIndex

/** Sample charging site for the screenshots: the nearest station and a neighbour 40 m away. */
object VoltChargerSample {
    private const val LAT = 48.2671
    private const val LON = 2.6939

    @JvmStatic
    fun summary(): ChargerSummary = ChargerSummary.near(
        GridStationIndex(
            listOf(
                station("FRIONE1", 150.0, setOf(Connector.CCS), 4, "0,49 €/kWh"),
                station("FRIZI1", 22.0, setOf(Connector.TYPE2), 2, null).copy(network = "Izivia", lat = LAT + 0.00036),
            ),
        ),
        LAT,
        LON,
    )!!

    @JvmStatic
    fun render(card: View) {
        card.visibility = View.VISIBLE
        VoltChargerCard.render(card, summary(), "12/12/2026")
    }

    private fun station(id: String, kw: Double, connectors: Set<Connector>, points: Int, price: String?) =
        ChargingStation(
            id = id,
            name = "Ionity Aire de Nemours",
            lat = LAT,
            lon = LON,
            maxPowerKw = kw,
            connectors = connectors,
            pointCount = points,
            network = "Ionity",
            pricing = price,
            cardPayment = true,
            source = "IRVE",
            fastPointCount = if (kw >= ChargingStation.FAST_KW) minOf(points, 2) else 0,
        )
}
