package fr.hexoria.volt.ev.toll

import fr.hexoria.volt.ev.RoutePoint
import fr.hexoria.volt.ev.cost.Money
import fr.hexoria.volt.ev.garage.CatalogEntry
import fr.hexoria.volt.ev.garage.TollClass
import fr.hexoria.volt.ev.garage.VehicleCatalog
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The shipped grids on real roads between towns ([ROUTES]), against the operators' published prices. */
class TollTariffFileTest {
    private val grid = TollTariffFile.parse(File("../../app/src/main/assets/volt/toll_tariffs.json").readText())!!
    private val pricer = TollPricer(grid)
    private val routes: Map<String, List<RoutePoint>> = File(ROUTES).readText().split("\n> ").drop(1).associate { r ->
        val lines = r.trim().lines()
        lines.first() to lines.drop(1).map { l ->
            val (lat, lon, dist) = l.split(' ').map(String::toDouble)
            RoutePoint(lat, lon, dist, timeS = l.substringAfterLast(' ').toDouble())
        }
    }

    private fun toll(route: String, c: TollClass? = TollClass.CLASS_1, at: TollMoment = MONDAY_8AM, now: Long = NOW) =
        pricer.estimate(routes.getValue(route), true, c, now) { at }

    private fun eur(route: String, c: TollClass = TollClass.CLASS_1, at: TollMoment = MONDAY_8AM): Double =
        (toll(route, c, at) as TollEstimate.Priced).eur

    @Test
    fun theGantriesOfTheA154RampsArePaidThereAndNotOnTheA13BesideThem() {
        assertEquals(2.4, eur("Rouen-Louviers"), EPS)
        assertEquals(3.0 + 4.5 + 6.3 + 4.2, eur("Paris-Caen") - 10.8, EPS)
    }

    @Test
    fun a29FromSaintSaensToLeHavreIsThePublishedPriceBothWays() {
        // Sapn grid of 1 February 2026, A29 Saint-Saëns (A28) to Le Havre (A131), classes 1 to 5.
        val published = listOf(9.5, 13.3, 18.6, 26.2, 5.6)
        for (route in listOf("SaintSaens-LeHavre", "LeHavre-SaintSaens")) {
            assertEquals(published, TollClass.entries.map { eur(route, it) })
        }
        // The same stretch inside whole routes computed by the engine of the app.
        for (route in listOf("Abbeville-LeHavre VoltNav", "LeHavre-Abbeville VoltNav")) {
            assertEquals(published, TollClass.entries.map { eur(route, it) })
        }
        val priced = toll("SaintSaens-LeHavre") as TollEstimate.Priced
        assertEquals(listOf("SAPN, grille des tarifs 2026 (01/02/2026)"), priced.sources)
    }

    /** Most of the catalogue has no height: the price was then unknown for every toll. */
    @Test
    fun aCatalogueCarWithoutHeightGetsThePriceOfTheA29() {
        val catalog = VehicleCatalog.parse(File("../../app/src/main/assets/volt/vehicle_catalog.json").readText())
        fun tollClass(entry: CatalogEntry) = VehicleCatalog.toVehicle(entry, "x").effectiveTollClass()?.value
        val konas = catalog.entries.filter { it.make == "Hyundai" && it.model == "Kona" && it.heightMm == null }
        assertTrue(konas.isNotEmpty())
        konas.forEach {
            val a29 = toll("Abbeville-LeHavre VoltNav", tollClass(it))
            assertEquals(it.id, 9.5, (a29 as? TollEstimate.Priced)?.eur ?: 0.0, EPS)
        }
        // A van the official list calls a car may be over 2 m: no class, so no price.
        val vans = catalog.entries.filter { it.model in listOf("Master", "Boxer", "Sprinter") && it.heightMm == null }
        assertTrue(vans.isNotEmpty())
        vans.forEach { assertNull(tollClass(it)) }
    }

    @Test
    fun theStretchesOfAWholeRouteAddUp() {
        // A14 at its normal price, then the four gantries of the A13: 10,80 + 18,00 without Incarville's ramp.
        assertEquals(28.8, eur("Paris-Caen"), EPS)
        // Closed stretch to Cannes, then the open barrier of Antibes.
        assertEquals(21.2, eur("Aix-Nice"), EPS)
        // Bridge of Normandy, then the A29 and the A13: one price for the two last ones.
        assertEquals(11.8, eur("LeHavre-Caen"), EPS)
        assertEquals(12.6, eur("Paris-Reims"), EPS)
        assertEquals(17.9, eur("Dijon-Lyon"), EPS)
        assertEquals(11.3, eur("Clermont-Montpellier"), EPS)
    }

    /** The car charges in the town, off the motorway: it pays up to that station, then from it. */
    @Test
    fun leavingAndComingBackByTheSameStationPaysBothStretches() {
        // Sanef grid: Chamant to Roye 8,80, Roye to Fresnes 8,50; 18,90 without leaving.
        assertEquals(17.3, eur("Paris-Roye-Lille"), EPS)
        // Abbeville Nord to Berck 4,10, Berck to Herquelingue 4,70.
        assertEquals(8.8, eur("Abbeville-Berck-Boulogne"), EPS)
    }

    @Test
    fun theHourAndTheSeasonAreFollowed() {
        val monday11 = MONDAY_8AM.copy(minute = 11 * 60)
        assertEquals(28.8 - 10.8 + 6.6, eur("Paris-Caen", at = monday11), EPS)
        // Bastille Day, whatever the weekday: no reduced price.
        assertEquals(28.8, eur("Paris-Caen", at = monday11.copy(month = 7, dayOfMonth = 14, day = 2)), EPS)
        assertEquals(13.8, eur("Clermont-Montpellier", at = MONDAY_8AM.copy(month = 7)), EPS)

        assertEquals(false, (toll("Lille-Paris") as TollEstimate.Priced).variesWithHour)
        val sunday17 = MONDAY_8AM.copy(day = 7, minute = 17 * 60)
        val varying = toll("Lille-Paris", at = sunday17) as TollEstimate.Priced
        assertTrue(varying.variesWithHour)
        assertEquals(18.9, varying.eur, EPS)
    }

    @Test
    fun whatIsNotKnownIsNeverFree() {
        // The way in at Chambéry has no station in the grids: a part of the price is missing, so all of it is.
        val partial = toll("Grenoble-Annecy")
        assertTrue("$partial", partial is TollEstimate.Partial)
        assertTrue(partial.money is Money.Unknown)
        assertEquals(TollEstimate.Unknown(TollEstimate.NO_CLASS), toll("Dijon-Lyon", c = null))
        // Before the day the grids apply from, they give nothing.
        assertEquals(TollEstimate.Unknown(TollEstimate.NO_TARIFF), toll("Dijon-Lyon", now = 0))

        val nowhere = listOf(RoutePoint(48.0, 2.0, 0.0, 0.0), RoutePoint(48.0, 2.1, 7_000.0, 300.0))
        fun off(tolled: Boolean?) = pricer.estimate(nowhere, tolled, TollClass.CLASS_1, NOW) { null }
        assertEquals(TollEstimate.NoToll, off(false))
        assertTrue(off(true) is TollEstimate.Unknown)
        assertTrue(off(null) is TollEstimate.Unknown)
    }

    @Test
    fun anotherLayoutOrAnUnreadableFileGivesNoGrid() {
        assertNull(TollTariffFile.parse("not json"))
        assertNull(TollTariffFile.parse("""{"version":1,"source":"x","tables":[]}"""))
        assertNotNull(
            TollTariffFile.parse(
                """{"version":2,"stations":[],"gates":[],"tables":[],"timed":[],"varies":[]}""",
            ),
        )
        assertTrue("${grid.stations.size}", grid.stations.size > 600)
    }

    private companion object {
        const val ROUTES = "src/test/resources/toll/routes.txt"
        const val EPS = 1e-9
        const val NOW = 1_780_000_000_000L // May 2026
        val MONDAY_8AM = TollMoment(2026, 11, 9, day = 1, minute = 8 * 60)
    }
}
