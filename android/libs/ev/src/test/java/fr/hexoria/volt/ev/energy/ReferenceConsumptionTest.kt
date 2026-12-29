package fr.hexoria.volt.ev.energy

import fr.hexoria.volt.ev.RouteSegment
import fr.hexoria.volt.ev.VehicleProfile
import kotlin.math.abs
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Precision of the physics model against published consumption figures, per car, speed and temperature
 * (docs/volt/vehicles/KONA_SX2_48.md and PEUGEOT_E208_2020.md, sources and conditions there). Nothing here is fitted:
 * the model and its parameters are the shipped ones, and a gap outside the tolerance is documented, never tuned away.
 *
 * Every route is SYNTHETIC: one flat 10 km segment at a constant speed, no wind, dry road, cabin already warm. All
 * figures are battery side: ev-database's real-range consumption is the usable capacity divided by its range, Bjørn
 * Nyland's is his measured usable capacity divided by the range, fdrive.cz reads the car's trip computer.
 */
class ReferenceConsumptionTest {
    /** One published figure: [measured] on a road, or an ESTIMATE from the publisher's own model (ev-database). */
    private data class Reference(
        val label: String,
        val profile: VehicleProfile,
        val params: VehicleEnergyParams,
        val tempC: Double,
        val speedKmh: Double,
        val whKm: Double,
        val measured: Boolean,
        val tolerance: ClosedFloatingPointRange<Double> = -TOLERANCE..TOLERANCE,
    )

    private val e208 = VehicleProfile.PEUGEOT_E208_2020
    private val e208Params = EnergyParamsCatalog.forProfile(e208)
    private val kona = VehicleProfile.HYUNDAI_KONA_SX2_48
    private val konaParams = EnergyParamsCatalog.forProfile(kona)

    /** Kona 65 kWh (same body, ev-database car 1830: 1773 kg): measured from 90 to 130 km/h. */
    private val kona65Params = konaParams.copy(massKg = KONA_65_MASS_KG)

    private val references = listOf(
        // ev-database car 1168 (e-208 MY20-21): modelled, 110 km/h, 23 °C without A/C / −10 °C with heating.
        Reference("e-208 ev-database highway mild", e208, e208Params, 23.0, 110.0, 189.0, measured = false),
        Reference("e-208 ev-database highway cold", e208, e208Params, -10.0, 110.0, 244.0, measured = false),
        // Bjørn Nyland, e-208 GT, May 2020, about 15 °C: 45 kWh used over 292 km (90 km/h) and 187 km (120 km/h).
        Reference("e-208 Nyland 90 km/h", e208, e208Params, 15.0, 90.0, 154.0, measured = true),
        Reference("e-208 Nyland 120 km/h", e208, e208Params, 15.0, 120.0, 241.0, measured = true),
        // bevolt.com (Automobile Propre), Supertest of the e-208 46 kWh, September 2022, 22 °C, no wind.
        Reference("e-208 Supertest 110 km/h", e208, e208Params, 22.0, 110.0, 171.0, measured = true),
        Reference("e-208 Supertest 130 km/h", e208, e208Params, 22.0, 130.0, 221.0, measured = true),
        // largus.fr, e-208 46.2 kWh, 2022, between 10 and 30 °C.
        Reference("e-208 L'Argus 130 km/h", e208, e208Params, 20.0, 130.0, 233.0, measured = true),
        // fdrive.cz, e-208 GT, winter 2020-21, about −2 °C, both directions averaged, trip computer.
        Reference("e-208 fdrive 90 km/h −2 °C", e208, e208Params, -2.0, 90.0, 204.0, measured = true),
        Reference("e-208 fdrive 110 km/h −2 °C", e208, e208Params, -2.0, 110.0, 240.0, measured = true),
        Reference("e-208 fdrive 130 km/h −2 °C", e208, e208Params, -2.0, 130.0, 296.0, measured = true),
        // ev-database car 1829 (Kona 48 kWh MY24-25): modelled, same conditions as for the e-208.
        Reference("Kona 48 ev-database highway mild", kona, konaParams, 23.0, 110.0, 179.0, measured = false),
        Reference("Kona 48 ev-database highway cold", kona, konaParams, -10.0, 110.0, 236.0, measured = false),
        // caradisiac.com, Kona 48 kWh 2023, 16 °C, hardly any wind: the only road test found of this very version.
        Reference("Kona 48 Caradisiac 120 km/h", kona, konaParams, 16.0, 120.0, 210.0, measured = true),
        Reference("Kona 48 Caradisiac 130 km/h", kona, konaParams, 16.0, 130.0, 230.0, measured = true),
        // fdrive.cz, Kona 65 kWh 2023, 19-inch wheels, about 12 °C, both directions averaged, trip computer.
        // KNOWN GAP at 90 km/h: the model is +14 % (cautious side), documented in KONA_SX2_48.md §4.
        Reference(
            "Kona 65 fdrive 90 km/h",
            kona,
            kona65Params,
            12.0,
            90.0,
            146.5,
            measured = true,
            tolerance = -TOLERANCE..KONA_90_KNOWN_GAP,
        ),
        Reference("Kona 65 fdrive 110 km/h", kona, kona65Params, 12.0, 110.0, 181.5, measured = true),
        Reference("Kona 65 fdrive 130 km/h", kona, kona65Params, 12.0, 130.0, 218.5, measured = true),
    )

    private fun whKm(profile: VehicleProfile, params: VehicleEnergyParams, tempC: Double, speedKmh: Double): Double {
        val estimator = EnergyFixtures.physics(
            profile,
            EnergyEnvironment(measuredOutsideC = tempC, cabinCold = false),
            params,
        )
        val segment = RouteSegment(SEGMENT_KM, speedKmh)
        return estimator.segmentKwh(segment) * WH_PER_KWH / SEGMENT_KM
    }

    private fun deviation(r: Reference) = whKm(r.profile, r.params, r.tempC, r.speedKmh) / r.whKm - 1

    @Test
    fun everyComparableReferenceIsWithinItsDocumentedBand() {
        val failures = references.mapNotNull { r ->
            val d = deviation(r)
            if (d in r.tolerance) null else "${r.label}: ${"%+.1f".format(d * 100)} % outside ${r.tolerance}"
        }
        assertTrue(failures.joinToString("\n"), failures.isEmpty())
    }

    /** Without the documented exception, everything but the Kona 90 km/h case holds ±12 %. */
    @Test
    fun onlyTheDocumentedCaseNeedsAWiderBand() {
        val wide = references.filter { abs(deviation(it)) > TOLERANCE }.map { it.label }
        assertTrue("$wide", wide == listOf("Kona 65 fdrive 90 km/h"))
    }

    /** The ev-database highway figures are the closest comparison (same speed, same temperatures): ±6 %. */
    @Test
    fun evDatabaseHighwayFiguresAreMetClosely() {
        references.filter { !it.measured }.forEach {
            assertTrue("${it.label}: ${deviation(it)}", abs(deviation(it)) < EV_DATABASE_TOLERANCE)
        }
    }

    /**
     * The Kona 90 km/h gap shrinks with a heat pump (the trim fdrive drove probably had one) but stays positive:
     * the resistive heater is part of it, not all of it.
     */
    @Test
    fun theKonaGapAt90IsPartlyTheCautiousHeater() {
        val r = references.single { it.label == "Kona 65 fdrive 90 km/h" }
        val resistive = whKm(kona, kona65Params, r.tempC, r.speedKmh)
        val heatPump = whKm(kona, kona65Params.copy(heater = HeaterKind.HEAT_PUMP), r.tempC, r.speedKmh)
        assertTrue(heatPump < resistive)
        assertTrue("heat pump ${heatPump / r.whKm - 1}", heatPump / r.whKm - 1 in 0.0..TOLERANCE)
    }

    /** Orderings the references all show: faster costs more, colder costs more, for both cars. */
    @Test
    fun consumptionGrowsWithSpeedAndCold() {
        listOf(e208 to e208Params, kona to konaParams).forEach { (profile, params) ->
            listOf(-10.0, -2.0, 12.0, 23.0).forEach { t ->
                val v90 = whKm(profile, params, t, 90.0)
                val v110 = whKm(profile, params, t, 110.0)
                val v130 = whKm(profile, params, t, 130.0)
                assertTrue("${profile.id} $t °C", v90 < v110 && v110 < v130)
            }
            listOf(90.0, 110.0, 130.0).forEach { v ->
                val cold = whKm(profile, params, -10.0, v)
                val winter = whKm(profile, params, -2.0, v)
                val mild = whKm(profile, params, 23.0, v)
                assertTrue("${profile.id} $v km/h", cold > winter && winter > mild)
            }
        }
    }

    /** Cold over mild at 110 km/h: ev-database gives +29 % (e-208) and +32 % (Kona); the model must not be flat. */
    @Test
    fun theColdPenaltyAtHighwaySpeedIsOfTheRightSize() {
        listOf(e208 to e208Params, kona to konaParams).forEach { (profile, params) ->
            val ratio = whKm(profile, params, -10.0, 110.0) / whKm(profile, params, 23.0, 110.0)
            assertTrue("${profile.id}: $ratio", ratio in 1.2..1.5)
        }
    }

    private companion object {
        const val SEGMENT_KM = 10.0
        const val WH_PER_KWH = 1000.0
        const val TOLERANCE = 0.12
        const val EV_DATABASE_TOLERANCE = 0.06
        const val KONA_90_KNOWN_GAP = 0.18
        const val KONA_65_MASS_KG = 1773.0
    }
}
