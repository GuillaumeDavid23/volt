package fr.hexoria.volt.ev.obd

import fr.hexoria.volt.ev.DataOrigin
import fr.hexoria.volt.ev.range.ConsumptionBasis
import fr.hexoria.volt.ev.range.EnergyBasis
import fr.hexoria.volt.ev.range.RangeEstimate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FieldRecordTest {
    @Test
    fun theFirstRealDriveFitsOneLine() {
        val now = 1_000_000L
        val readings = mapOf(
            Signal.SOC_DISPLAY to
                ObdReading(
                    Signal.SOC_DISPLAY,
                    38.0,
                    now - 4_000,
                    PidConfidence.CROSS_CHECKED,
                    DataOrigin.MEASURED,
                    "d410",
                ),
            Signal.AVAILABLE_ENERGY to
                ObdReading(
                    Signal.AVAILABLE_ENERGY,
                    13.52,
                    now - 30_000,
                    PidConfidence.SINGLE_SOURCE,
                    DataOrigin.MEASURED,
                    "d865",
                ),
        )
        val range =
            RangeEstimate(95.5, 79.6, 119.4, 13.52, EnergyBasis.MEASURED_ENERGY, ConsumptionBasis.MODEL_ONLY, 141.5)
        val row = FieldRecord.row(
            DashboardNote(now, 38.0, 80.0),
            readings,
            range,
            EnergyCheck.Result.COLLECTING,
            listOf(38),
        )
        val header = FieldRecord.HEADER.split(",")
        val cells = row.split(",")
        assertEquals(header.size, cells.size)
        fun cell(name: String) = cells[header.indexOf(name)]
        assertEquals("80.000", cell("dash_range_km"))
        assertEquals("13.520", cell("obd_available_energy"))
        assertEquals("30", cell("obd_available_energy_age_s"))
        assertEquals("MEASURED_ENERGY", cell("energy_basis"))
        assertEquals("", cell("dash_outside_c"))
        assertTrue(cell("obd_soh").isEmpty())
    }
}
