package fr.hexoria.volt.app

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import fr.hexoria.volt.app.ui.VoltReplaceDialog
import fr.hexoria.volt.app.ui.VoltResumeSheet
import fr.hexoria.volt.app.ui.VoltRouteCost
import fr.hexoria.volt.app.ui.VoltTripSheetView
import fr.hexoria.volt.ev.ChargePlan
import fr.hexoria.volt.ev.ChargingStation
import fr.hexoria.volt.ev.Connector
import fr.hexoria.volt.ev.StationOnRoute
import fr.hexoria.volt.ev.cost.Money
import fr.hexoria.volt.ev.garage.Provenance
import fr.hexoria.volt.ev.trip.ResumeCard
import fr.hexoria.volt.ev.trip.ResumeLevel
import fr.hexoria.volt.ev.trip.SavedStop
import fr.hexoria.volt.ev.trip.StopReplacement
import fr.hexoria.volt.ev.trip.TripSnapshot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Alpha 4 campaign 1, app side: the resume card's line (A6) and a « Remplacer » choice (A2). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "fr-rFR")
class VoltCampagne1Test {
    private val context: Application = ApplicationProvider.getApplicationContext()

    private fun snapshot(km: Double?, seconds: Double?) = TripSnapshot(
        TripSnapshot.Status.DRIVING,
        SavedStop(49.9, 2.3, "Amiens"),
        emptyList(),
        null,
        "car",
        null,
        null,
        null,
        null,
        null,
        km,
        seconds,
        0L,
    )

    @Test
    fun resumeCardShowsHoursAndMinutesLikeTheTripSheet() {
        // Campaign: « Reste 61 km et 57 min » from the router's drive alone, « 1:04 » style elsewhere.
        fun left(km: Double?, seconds: Double?) =
            VoltResumeSheet.left(context, ResumeCard.of(snapshot(km, seconds), ResumeLevel.Asked(null, null), false))
        assertEquals("Reste 61 km · 1\u00A0h\u00A004", left(61.0, 3840.0))
        assertEquals("Reste 61 km · 57\u00A0min", left(61.0, 57 * 60.0))
        assertEquals("Reste 61 km", left(61.0, null))
        assertNull(left(null, null))
    }

    private fun choice(keepsOthers: Boolean, extraS: Double, eur: Double?, detourKm: Double, by: String = "Ionity") =
        StopReplacement.Choice(
            StationOnRoute(
                ChargingStation(
                    "x",
                    "Aire de Longué",
                    0.0,
                    0.0,
                    350.0,
                    setOf(Connector.CCS),
                    network = by,
                    source = "t",
                ),
                120.0,
                detourKm,
            ),
            ChargePlan(true, emptyList(), 20.0, 0.0, 0.0),
            keepsOthers,
            0.0,
            extraS,
            eur?.let { Money.Known(it, Provenance.ESTIMATED) } ?: Money.unknown("price"),
            0.0,
        )

    @Test
    fun aReplacementLineSaysTimeCostDetourAndWhetherTheRestIsReplanned() {
        val euros = VoltRouteCost.euros(context, 12.4)
        val threeMin = VoltTripSheetView.duration(context, 180.0)
        assertEquals(
            "Aire de Longué · Ionity · 350 kW\n+$threeMin · ≈ $euros · détour 2 km",
            VoltReplaceDialog.line(context, choice(true, 180.0, 12.4, 2.2)),
        )
        assertEquals(
            "Aire de Longué · Ionity · 350 kW\nmême durée · les arrêts suivants sont replanifiés",
            VoltReplaceDialog.line(context, choice(false, 20.0, null, 0.3)),
        )
    }

    @Test
    fun aTeslaChargerSaysWhatAnotherMakeNeeds() {
        val open = "déclarée ouverte à toutes les marques, avec l’app Tesla"
        assertTrue(VoltReplaceDialog.line(context, choice(true, 20.0, null, 0.0, "Tesla")).endsWith(open))
    }
}
