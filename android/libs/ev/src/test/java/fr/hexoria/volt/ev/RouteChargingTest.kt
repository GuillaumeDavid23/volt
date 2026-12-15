package fr.hexoria.volt.ev

import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.GZIPOutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

class RouteChargingTest {
    private val profile = VehicleProfile.PEUGEOT_E208_2020

    private val pack = """
        # Volt IRVE pack v1
        # Licence Ouverte / Open Licence 2.0 (Etalab)
        FRAAA1	47.00000	2.00000	150	CT	4	IONITY	Aire A	1	0,39 €/kWh
        FRAAA2	47.50000	2.00500	50	T	2		Parking B		
        FRAAA3	48.00000	2.00000	22	T	2	NET	Mairie	0	
        broken line
    """.trimIndent()

    private fun gzip(text: String): ByteArray {
        val out = ByteArrayOutputStream()
        GZIPOutputStream(out).use { it.write(text.toByteArray()) }
        return out.toByteArray()
    }

    /** Straight route due north along lon 2.0, 1 point per km, 100 km/h, flat. */
    private fun northRoute(km: Int) = (0..km).map {
        RoutePoint(47.0 + it / Geo.KM_PER_DEGREE_LAT, 2.0, it * 1000.0, it * 36.0, 100.0)
    }

    @Test
    fun packParsesStationsAndHeader() {
        val result = IrvePack.readGzip(gzip(pack).inputStream())
        assertEquals(2, result.header.size)
        assertEquals(3, result.stations.size)
        val a = result.stations[0]
        assertEquals(setOf(Connector.CCS, Connector.TYPE2), a.connectors)
        assertEquals(150.0, a.maxPowerKw, 0.0)
        assertEquals(true, a.cardPayment)
        assertEquals("IONITY", a.network)
        val b = result.stations[1]
        assertNull(b.network)
        assertNull(b.cardPayment)
        assertNull(b.pricing)
        // Never claims real-time state from static open data.
        assertTrue(result.stations.all { it.availability == Availability.UNKNOWN })
    }

    @Test
    fun gridFindsOnlyStationsInRadius() {
        val index = GridStationIndex(IrvePack.read(pack.byteInputStream()).stations)
        assertEquals(listOf("FRAAA1"), index.stationsNear(47.0, 2.01, 2.0).map { it.id })
        assertEquals(3, index.stationsNear(47.5, 2.0, 60.0).size)
        assertTrue(index.stationsNear(45.0, 5.0, 10.0).isEmpty())
    }

    @Test
    fun corridorBuildsSegmentsAndPlacesStations() {
        val corridor = RouteCorridor(northRoute(120))
        assertEquals(120.0, corridor.lengthKm, 1e-6)
        assertEquals(120.0, corridor.segments.sumOf { it.lengthKm }, 1e-6)
        assertEquals(100.0, corridor.segments[0].speedKmh, 1e-6)
        val index = GridStationIndex(IrvePack.read(pack.byteInputStream()).stations)
        val along = corridor.stationsAlong(index, corridorKm = 3.0)
        assertEquals(listOf("FRAAA1", "FRAAA2", "FRAAA3"), along.map { it.station.id })
        assertEquals(0.0, along[0].routeKm, 0.6)
        assertEquals(55.7, along[1].routeKm, 0.6)
        // AAA2 is 0.38 km east of the road; 1 km sampling adds up to 0.5 km along it: the detour errs long.
        assertTrue(along[1].detourKm in 2 * 0.38 * 1.3..2 * 0.63 * 1.3)
    }

    @Test
    fun corridorDensifiesSparsePointsAndUsesAltitude() {
        val corridor = RouteCorridor(
            listOf(
                RoutePoint(47.0, 2.0, 0.0, 0.0, 100.0),
                RoutePoint(47.0 + 10 / Geo.KM_PER_DEGREE_LAT, 2.0, 10_000.0, 360.0, 300.0),
            ),
        )
        assertEquals(10, corridor.segments.size)
        assertEquals(200.0, corridor.segments.sumOf { it.elevationDeltaM }, 1e-6)
        // A station 5 km along a 10 km straight with only two junctions is still found.
        val mid =
            ChargingStation("m", "m", 47.0 + 5 / Geo.KM_PER_DEGREE_LAT, 2.0, 100.0, setOf(Connector.CCS), source = "t")
        val along = corridor.stationsAlong({ lat, lon, r ->
            listOf(mid).filter {
                Geo.distanceKm(lat, lon, it.lat, it.lon) <=
                    r
            }
        }, 0.5)
        assertEquals(5.0, along.single().routeKm, 0.01)
    }

    @Test
    fun fromFlatReadsRouterArrayAndUnknownAltitude() {
        val flat = doubleArrayOf(47.0, 2.0, 0.0, 0.0, Double.NaN, 47.01, 2.0, 1112.0, 40.0, Double.NaN)
        val corridor = RouteCorridor.fromFlat(flat)!!
        assertEquals(1.112, corridor.lengthKm, 1e-9)
        assertEquals(0.0, corridor.segments.single().elevationDeltaM, 0.0)
        assertNull(RouteCorridor.fromFlat(DoubleArray(5)))
    }

    @Test
    fun plannerOnCorridorPicksFastStationOnLongTrip() {
        val stations = (1..9).map {
            ChargingStation(
                "s$it",
                "s$it",
                47.0 + it * 50 / Geo.KM_PER_DEGREE_LAT,
                2.0,
                100.0,
                setOf(Connector.CCS),
                source = "t",
            )
        }
        val corridor = RouteCorridor(northRoute(500))
        val estimator = EnergyConsumptionEstimator(profile)
        val plan = EVRoutePlanner(profile, estimator).plan(
            corridor.segments,
            80.0,
            corridor.stationsAlong(GridStationIndex(stations)),
        )
        assertTrue(plan.feasible)
        assertTrue(plan.stops.isNotEmpty())
        assertTrue(plan.arrivalSocPercent >= 15.0)
        plan.stops.forEach { assertTrue(it.arrivalSocPercent >= 10.0) }
    }

    private fun reading(soc: Double, origin: DataOrigin = DataOrigin.MEASURED) = BatteryState(soc, 0L, origin)

    @Test
    fun monitorLearnsFromMeasuredLegsOnly() {
        val segments = List(100) { RouteSegment(1.0, 90.0) }
        // Model predicts 16 kWh/100 km at 90 km/h; car really used 20 kWh = 43.2 % of 46.3 kWh.
        val estimator = EnergyConsumptionEstimator(profile)
        val monitor = TripEnergyMonitor(segments, estimator, profile.usableCapacityKwh)
        monitor.onReading(reading(80.0), 0.0)
        monitor.onReading(reading(80.0 - 20 / 46.3 * 100), 100.0)
        monitor.finish()
        assertEquals(1, monitor.learnedLegs)
        assertTrue(estimator.correctionFactor > 1.0)

        val untouched = EnergyConsumptionEstimator(profile)
        val sim = TripEnergyMonitor(segments, untouched, profile.usableCapacityKwh)
        sim.onReading(reading(80.0, DataOrigin.SIMULATED), 0.0)
        sim.onReading(reading(40.0, DataOrigin.SIMULATED), 100.0)
        sim.finish()
        assertEquals(1.0, untouched.correctionFactor, 0.0)
    }

    @Test
    fun monitorSplitsLegsAtChargingStop() {
        val segments = List(200) { RouteSegment(1.0, 90.0) }
        val estimator = EnergyConsumptionEstimator(profile)
        val monitor = TripEnergyMonitor(segments, estimator, profile.usableCapacityKwh)
        val perKm = 0.16 / 46.3 * 100
        monitor.onReading(reading(90.0), 0.0)
        monitor.onReading(reading(90.0 - 100 * perKm), 100.0)
        monitor.onReading(reading(80.0), 100.0) // charged
        monitor.onReading(reading(80.0 - 100 * perKm), 200.0)
        monitor.finish()
        assertEquals(2, monitor.learnedLegs)
        // Consumption matched the model: the factor stays at 1.
        assertEquals(1.0, estimator.correctionFactor, 0.02)
    }

    @Test
    fun bundledPackParses() {
        val file = File("../../app/src/main/assets/volt/irve_stations.pack")
        assumeTrue("pack not found from ${File(".").absolutePath}", file.exists())
        val pack = file.inputStream().use { IrvePack.readGzip(it) }
        assertTrue(pack.header.any { it.contains("Licence Ouverte") })
        assertTrue(pack.stations.size > 40_000)
        val fastCcs = pack.stations.count { it.maxPowerKw >= 40 && Connector.CCS in it.connectors }
        assertTrue("fast CCS: $fastCcs", fastCcs > 5_000)
    }

    @Test
    fun parisMarseilleWithBundledPackIsFeasibleAndFast() {
        val file = File("../../app/src/main/assets/volt/irve_stations.pack")
        assumeTrue(file.exists())
        val index = GridStationIndex(file.inputStream().use { IrvePack.readGzip(it) }.stations)
        // Straight lines Paris -> Lyon -> Marseille, 1 point per 100 m, 120 km/h: about 800 km of motorway.
        val waypoints = listOf(48.85 to 2.35, 45.76 to 4.84, 43.30 to 5.37)
        val points = ArrayList<RoutePoint>()
        var dist = 0.0
        for ((a, b) in waypoints.zipWithNext()) {
            val legKm = Geo.distanceKm(a.first, a.second, b.first, b.second)
            val n = (legKm * 10).toInt()
            for (i in 0 until n) {
                val t = i.toDouble() / n
                points.add(
                    RoutePoint(
                        a.first + (b.first - a.first) * t,
                        a.second + (b.second - a.second) * t,
                        dist + legKm * t * 1000,
                        (dist + legKm * t * 1000) / 1000 / 120 * 3600,
                    ),
                )
            }
            dist += legKm * 1000
        }
        points.add(RoutePoint(43.30, 5.37, dist, dist / 1000 / 120 * 3600))
        val started = System.nanoTime()
        val corridor = RouteCorridor(points)
        val candidates = corridor.stationsAlong(index)
        val plan = EVRoutePlanner(
            profile,
            EnergyConsumptionEstimator(profile),
        ).plan(corridor.segments, 90.0, candidates)
        val seconds = (System.nanoTime() - started) / 1e9
        println(
            "Paris-Marseille: ${candidates.size} candidates, ${plan.stops.size} stops, ${seconds}s, " +
                plan.stops.joinToString { stop ->
                    val km = stop.stationOnRoute.routeKm.toInt()
                    val soc = "${stop.arrivalSocPercent.toInt()}->${stop.departureSocPercent.toInt()}"
                    "${stop.stationOnRoute.station.name} @$km km $soc"
                },
        )
        assertTrue(plan.feasible)
        assertTrue(plan.stops.size in 2..6)
        assertTrue("planning took $seconds s", seconds < 20)
    }
}
