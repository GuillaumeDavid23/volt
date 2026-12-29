package fr.hexoria.volt.ev.energy

import fr.hexoria.volt.ev.RouteSegment
import fr.hexoria.volt.ev.energy.EnergyFixtures.E208
import fr.hexoria.volt.ev.energy.EnergyFixtures.at
import fr.hexoria.volt.ev.energy.EnergyFixtures.straight
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** SYNTHETIC situations: the physics engine's behaviour, not road measurements. */
class PhysicsEnergyModelTest {
    private val model = PhysicsEnergyModel(EnergyParamsCatalog.PEUGEOT_E208_2020)

    private fun whKm(tempC: Double, speedKmh: Double) = at(tempC).segmentKwh(RouteSegment(100.0, speedKmh)) * 10

    @Test
    fun contributionsAddUpToTheTotal() {
        val conditions = SegmentConditions(3.0, windSpeedMps = 6.0, windFromDeg = 0.0, precipitationMmH = 1.0)
        for (climb in listOf(-80.0, -5.0, 0.0, 40.0)) {
            for (speed in listOf(30.0, 80.0, 130.0)) {
                val c = model.segment(RouteSegment(1.0, speed, climb, headingDeg = 0.0, startS = 0.0), conditions)
                val parts = c.asMap().values.sum()
                assertEquals(c.totalWh, parts, 1e-9)
            }
        }
    }

    /**
     * Not fitted: the e-208 parameters come from ev-database (mass, heat pump) and evkx (Cd, frontal area); the
     * model must land near ev-database's own real-world highway figures (110 km/h): 189 Wh/km mild, 244 cold.
     */
    @Test
    fun e208HighwayIsNearEvDatabaseWithoutFitting() {
        val mild = whKm(20.0, 110.0)
        val cold = whKm(-10.0, 110.0)
        assertEquals(189.0, mild, 189.0 * 0.08)
        assertEquals(244.0, cold, 244.0 * 0.12)
    }

    @Test
    fun winterCostsMoreThroughAirTyresBatteryAndHeating() {
        val mild = at(20.0).contributions(RouteSegment(50.0, 80.0))
        val winter = at(-5.0).contributions(RouteSegment(50.0, 80.0))
        assertTrue(winter.totalWh > mild.totalWh * 1.2)
        assertTrue(winter.tempWh > 0 && mild.tempWh < 1.0)
        assertTrue(winter.auxWh > mild.auxWh * 3)
        assertEquals(mild.speedWh, winter.speedWh, 1e-6) // the reference part does not move with temperature
    }

    @Test
    fun motorway130CostsFarMoreThan110() {
        assertTrue(whKm(10.0, 130.0) > whKm(10.0, 110.0) * 1.2)
    }

    @Test
    fun urbanDrivingPaysForItsStopsButStaysCheapPerKm() {
        val urban = at(15.0).contributions(RouteSegment(10.0, 30.0))
        assertTrue(urban.urbanWh > 0 && urban.regenWh < 0)
        assertTrue(urban.totalWh / 10 < whKm(15.0, 110.0))
    }

    @Test
    fun hillsCostMoreThanTheyGiveBack() {
        val est = at(15.0)
        val up = straight(10, 80.0, climbPerKm = 30.0).segments
        val down = straight(10, 80.0, climbPerKm = -30.0).segments
        val flat = straight(10, 80.0).segments
        val hilly = est.routeKwh(up) + est.routeKwh(down)
        assertTrue(hilly > 2 * est.routeKwh(flat))
        assertTrue(est.routeKwh(down) < est.routeKwh(flat))
        val c = down.map { est.contributions(it) }.reduce { a, b -> a + b }
        assertTrue(c.regenWh < 0 && c.elevationWh == 0.0)
    }

    @Test
    fun headwindCostsAndTailwindHelps() {
        val northbound = straight(20, 110.0).segments
        val calm = EnergyFixtures.physics(env = EnergyEnvironment(measuredOutsideC = 10.0, cabinCold = false))
        // Wind from the north (0°): a headwind northbound. A forecast lies on the route.
        val wind = WeatherPoint(48.1, 2.0, 0L, 10.0, 10.0, 0.0, 0.0, 0L)
        val windy = calm.withEnvironment(
            EnergyEnvironment(weather = WeatherField(listOf(wind), 0L), departureMs = 0L, cabinCold = false),
        )
        val southbound = straight(20, 110.0, north = false).segments
        assertTrue(windy.routeKwh(northbound) > calm.routeKwh(northbound) * 1.1)
        assertTrue(windy.routeKwh(southbound) < calm.routeKwh(southbound))
    }

    @Test
    fun rainAndSnowAddRollingResistance() {
        val dry = model.segment(RouteSegment(10.0, 80.0), SegmentConditions(5.0))
        val wet = model.segment(RouteSegment(10.0, 80.0), SegmentConditions(5.0, precipitationMmH = 2.0))
        val snow = model.segment(RouteSegment(10.0, 80.0), SegmentConditions(0.0, precipitationMmH = 2.0, snow = true))
        assertTrue(wet.weatherWh > 0 && dry.weatherWh == 0.0)
        assertTrue(snow.weatherWh > wet.weatherWh)
    }

    /** bevolt.com: 39 to 41 Wh/km more in a heavy rain at 110 km/h, on three cars heavier than this one. */
    @Test
    fun aHeavyRainCostsWhatTheRoadTestsMeasured() {
        fun rain(mm: Double) =
            model.segment(RouteSegment(1.0, 110.0), SegmentConditions(15.0, precipitationMmH = mm)).weatherWh
        assertEquals(40.0, rain(8.0), 6.0)
        assertEquals(rain(8.0), rain(30.0), 1e-9)
        assertTrue(rain(0.0) == 0.0 && rain(0.5) > 0 && rain(0.5) < rain(3.0) && rain(3.0) < rain(8.0))
    }

    @Test
    fun aColdBatteryLosesMoreAndRegeneratesLess() {
        val warm = model.segment(RouteSegment(5.0, 70.0, -60.0), SegmentConditions(5.0, batteryTempC = 25.0))
        val cold = model.segment(RouteSegment(5.0, 70.0, -60.0), SegmentConditions(5.0, batteryTempC = -5.0))
        assertTrue(cold.totalWh > warm.totalWh)
    }

    @Test
    fun theCabinWarmUpIsCountedOnceAtTheStartOfATrip() {
        val first = RouteSegment(1.0, 50.0, startS = 0.0)
        val later = RouteSegment(1.0, 50.0, startS = 60.0)
        val cold = at(3.0, cabinCold = true)
        assertTrue(cold.segmentKwh(first) > cold.segmentKwh(later) + 0.1)
        assertEquals(at(3.0).segmentKwh(first), at(3.0).segmentKwh(later), 1e-9) // trip already under way
    }

    @Test
    fun aHeatPumpNeedsLessThanAResistiveHeater() {
        val resistive = PhysicsEnergyModel(EnergyParamsCatalog.PEUGEOT_E208_2020.copy(heater = HeaterKind.RESISTIVE))
        val pump = PhysicsEnergyModel(EnergyParamsCatalog.PEUGEOT_E208_2020.copy(heater = HeaterKind.HEAT_PUMP))
        assertTrue(resistive.hvacKw(0.0) > pump.hvacKw(0.0) * 1.5)
        // Unknown heater (the e-208 catalogue entry: sources disagree): the mean electric power of the two.
        assertEquals((resistive.hvacKw(0.0) + pump.hvacKw(0.0)) / 2, model.hvacKw(0.0), 1e-9)
        assertEquals(0.0, model.hvacKw(20.0), 0.0)
        assertTrue(model.hvacKw(32.0) > 0) // air conditioning
    }

    @Test
    fun anUnknownVehicleGetsClassDefaultsMarkedAsSuch() {
        val generic = EnergyParamsCatalog.forProfile(fr.hexoria.volt.ev.VehicleProfile.GENERIC_EV)
        assertEquals(ParamOrigin.CLASS_DEFAULT, generic.origin)
        assertEquals(ParamOrigin.PUBLISHED, EnergyParamsCatalog.forProfile(E208).origin)
        // Class defaults err on the high side.
        val e208 = EnergyFixtures.physics(E208).segmentKwh(RouteSegment(100.0, 90.0))
        val asGeneric = EnergyFixtures.physics(E208, params = EnergyParamsCatalog.classDefault(E208.massKg))
            .segmentKwh(RouteSegment(100.0, 90.0))
        assertTrue(asGeneric > e208)
    }
}
