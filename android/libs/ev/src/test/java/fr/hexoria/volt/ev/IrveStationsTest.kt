package fr.hexoria.volt.ev

import org.junit.Assert.assertEquals
import org.junit.Test

class IrveStationsTest {
    private fun line(id: String, name: String) =
        listOf(id, "49.89410", "2.29570", "50", "C", "2", "Freshmile", name, "", "", "Amiens").joinToString("\t")

    @Test
    fun aStationThatItsOperatorHidesIsNeverOffered() {
        val pack = listOf(
            "# Volt IRVE pack v1",
            line("A", "[INVI] EES SIDEM ELECTRICTE Amiens"),
            line("B", "[invi]EES PLS"),
            line("C", "[PRIVEE] Dépôt"),
            line("D", "[TEST] Borne"),
            line("E", "[Alizé] Mairie"),
            line("F", "Parking Invictus"),
        ).joinToString("\n")
        val result = IrvePack.read(pack.byteInputStream())
        assertEquals(listOf("E", "F"), result.stations.map { it.id })
        assertEquals(0, result.brokenLines)
    }
}
