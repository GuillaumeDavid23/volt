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

    @Test
    fun chargersReservedToOthersAreLeftOut() {
        val reserved = listOf(
            "ORY EX - BAT (Réservé exclusivement aux taxis parisiens)",
            "CDGU - Parking PRO AB - Allée H (Réservé exclusivement aux Taxis et VTC)",
            "Aéroport de Lyon - Base Arrière Taxi",
            "CNPE CATTENOM - FARADAY 1 - SALARIES",
            "IKEA BORDEAUX - PARKING SALARIÉS",
            "Parking ouvert - salariés Hôpital Evreux",
            "IKEA REIMS - PARKING COLLABORATEURS",
            "ALPHA SECOM - BORNES EMPLOYÉES",
            "PARKING PERSONNEL - CENTRE HOSPITALIER REMIREMONT",
            "(Privé) Villeneuve-d'Ascq - le Tweed",
            "PLANIGY PAR ES / STRASBOURG - TRIUMPH INTERNATIONAL PARKING FLOTTE",
        )
        val open = listOf(
            "IKEA BREST - COLLABORATEURS & CLIENTS",
            "COZIGOU ETABLISSEMENT - PARKING RÉSERVÉ AUX EMPLOYÉS ET À LA CLIENTÈLE",
            "MOBIVE | La Flotte en Ré | Rue Jean Moulin",
            "Bump - Colis Prive - Tremblay-en-France",
            "IONITY GmbH IONITY La Réserve",
            "RESERVE AFRICAINE DE SIGEAN",
            "SAFRAN VELIZY (NON RESERVABLE)",
            "ENGIE Vianeo - Chaumousey - Réservoir de Bouzey",
            "PRIVAS - Place du Foiral",
            "Hôpital Privé d'Antony",
        )
        val pack = (reserved + open).mapIndexed { i, name -> line("S$i", name) }.joinToString("\n")
        val kept = IrvePack.read(pack.byteInputStream()).stations.map { it.id }
        assertEquals(open.indices.map { "S${it + reserved.size}" }, kept)
    }
}
