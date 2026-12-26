package fr.hexoria.volt.app

import fr.hexoria.volt.app.ui.VoltTripSamples
import org.junit.Assert.assertEquals
import org.junit.Test

/** « +10 min » was said for a stop that made the trip 15 min longer (emulator, 26/12). */
class VoltTopUpTest {
    private val kept = VoltTripSamples.hesdinInput(kept = true).topUp!!
    private val min = 60.0

    @Test
    fun theTimeAddedIsTheOneOfTheRoutesBuilt() {
        VoltTopUp.builtWithoutStops("a", 44 * min)
        assertEquals("another trip", kept.extraS, VoltTopUp.extraS(kept, "b", 59 * min, 1), 0.0)
        assertEquals("not built yet", kept.extraS, VoltTopUp.extraS(kept, "a", null, 0), 0.0)
        assertEquals("several charges", kept.extraS, VoltTopUp.extraS(kept, "a", 80 * min, 2), 0.0)
        assertEquals("another road", kept.extraS, VoltTopUp.extraS(kept, "a", 45 * min, 1), 0.0)
        assertEquals(15 * min, VoltTopUp.extraS(kept, "a", 59 * min, 1), 0.0)
        // Skipped: the route shown is the direct one, the button still says what the stop costs.
        assertEquals(15 * min, VoltTopUp.extraS(kept.copy(kept = false), "a", 44 * min, 0), 0.0)
    }
}
