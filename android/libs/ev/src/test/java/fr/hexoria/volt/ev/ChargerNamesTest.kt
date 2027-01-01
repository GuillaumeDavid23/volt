package fr.hexoria.volt.ev

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ChargerNamesTest {
    @Test
    fun anOperatorWrittenTwiceIsSaidOnce() {
        assertEquals("IONITY Troyes Sud", ChargerNames.readable("IONITY GmbH IONITY Troyes Sud", "IONITY"))
    }

    @Test
    fun identifiersBecomeTheNetwork() {
        // Campaign 3: the operator without its country (« Lidl France » was shown as a name).
        assertEquals("Lidl", ChargerNames.readable("LFR3108EVCP02", "Lidl France"))
        assertEquals("Tohmo", ChargerNames.readable("Tohmo/83989879-7b90-4f9a-92b8-570ba48ec927", "Tohmo"))
        assertEquals("Ionity", ChargerNames.readable("FR*ION*E12345", "Ionity"))
        assertNull(ChargerNames.readable("LFR3108EVCP02", null))
        assertNull(ChargerNames.readable("  ", " "))
    }

    @Test
    fun realNamesStayReadable() {
        assertEquals("Norauto - Tours St Cyr sur Loire", ChargerNames.readable("NORAUTO - TOURS ST CYR SUR LOIRE", "X"))
        assertEquals("Aire de Garnache A10", ChargerNames.readable(" Aire de Garnache A10 ", null))
        assertEquals("Ionity", ChargerNames.readable("IONITY", null))
        assertEquals("Ionity", ChargerNames.readable("LFR3108EVCP02", "IONITY"))
    }

    @Test
    fun capitalsBecomeOrdinaryCase() {
        assertEquals("Ionity Aire de Bapaume", ChargerNames.tidy("IONITY AIRE DE BAPAUME"))
        assertEquals("Izivia", ChargerNames.tidy("IZIVIA"))
        assertEquals("TotalEnergies Saintes", ChargerNames.tidy("TOTALENERGIES SAINTES"))
        assertEquals("Aire de l'Orée de Sologne", ChargerNames.tidy("AIRE DE L'ORÉE DE SOLOGNE"))
        assertEquals("L'Isle-Adam", ChargerNames.tidy("L'ISLE-ADAM"))
        assertEquals("Saint-Jean-d'Angély", ChargerNames.tidy("SAINT-JEAN-D'ANGÉLY"))
    }

    @Test
    fun acronymsAndCodesStay() {
        assertEquals("SDE80 Amiens", ChargerNames.tidy("SDE80 AMIENS"))
        assertEquals("TE Parking ZI Nord", ChargerNames.tidy("TE PARKING ZI NORD"))
        assertEquals("Aire A10", ChargerNames.tidy("AIRE A10"))
    }

    @Test
    fun mixedCaseIsLeftAsWritten() {
        assertEquals("Fastned Niort", ChargerNames.tidy("Fastned Niort"))
        assertEquals("eborn Lidl", ChargerNames.tidy("eborn Lidl"))
        assertEquals("123", ChargerNames.tidy("123"))
    }

    @Test
    fun operatorAndReferenceIsAnIdentifier() {
        // A4 (Alpha 4 campaign): « Zunder/294918 » shown as the charger name.
        assertTrue(ChargerNames.isIdentifier("Zunder/294918"))
        assertEquals("Zunder", ChargerNames.readable("Zunder/294918", "Zunder"))
        assertEquals("Aire de Risle/Charentonne", ChargerNames.readable("Aire de Risle/Charentonne", "Zunder"))
    }

    /** Campaign of 25/12: the reference has no three digits in a row, or none, and was shown as the name. */
    @Test
    fun aReferenceInCapitalsIsAnIdentifierToo() {
        val refs = listOf("Freshmile France/LMKDW1I5H1PVCJ", "Freshmile France/DXDFXN")
        for (ref in refs) {
            assertTrue(ref, ChargerNames.isIdentifier(ref))
            assertEquals("Freshmile", ChargerNames.readable(ref, "Freshmile France"))
            assertEquals("Freshmile — Givors", ChargerNames.readable(ref, null, "GIVORS"))
            assertEquals("Freshmile", ChargerNames.readable(ref, "692"))
        }
        assertEquals("Tohmo", ChargerNames.readable("Tohmo/83989879-7b90-4f9a-92b8-570ba48ec927", null))
        assertEquals("SDE2A — Laon", ChargerNames.readable("SDE2A/6a39420a7c69ecdbaa594a7c", "SDE2A", "LAON"))
        // The row names its operator: what follows the slash is its reference, even in small letters.
        assertEquals("Freshmile", ChargerNames.readable("Freshmile France/durfort", "Freshmile France"))
        // An operator code is no operator name.
        assertNull(ChargerNames.readable("FR*Y55/2071950804335448065", "FR*Y55"))
        // Names with a slash that say something stay.
        val places =
            listOf("Parking Nord/Sud", "Lidl/P2", "Mairie/Place de la Gare", "Saint-Laurent - Chapelle/INTERMARCHE")
        places.forEach {
            assertEquals(it, ChargerNames.readable(it, "X"))
        }
    }

    /** A stop called « Xyz » is not found from the road. */
    @Test
    fun initialsGiveWayToTheOperatorAndTheTown() {
        assertEquals("Opérateur — Chagny", ChargerNames.readable("XYZ", "Opérateur", "CHAGNY"))
        assertEquals("a town of three letters", "Pau", ChargerNames.readable("PAU", "ALDI", "PAU"))
        assertEquals("no town to tell", "EU", ChargerNames.readable("EU", "LIDL"))
    }

    private fun zunder(id: String, name: String, network: String? = "Zunder", lat: Double = 49.13872) =
        ChargingStation(id, name, lat, 0.57877, 150.0, setOf(Connector.CCS), network = network, source = "irve")

    @Test
    fun aSiteKeepsOneNameWhateverRowThePlannerPicks() {
        // Two IRVE rows for one site: ESZUNP… « Zunder/294918 » and FRZUNP… « Aire de Risle et Charentonne ».
        val named = ChargerNames.withSiteNames(
            listOf(zunder("ESZUNP1", "Zunder/294918"), zunder("FRZUNP1", "Aire de Risle et Charentonne")),
        )
        assertEquals(listOf("ESZUNP1", "FRZUNP1"), named.map { it.id })
        assertEquals(listOf("Aire de Risle et Charentonne"), named.map { it.name }.distinct())
    }

    @Test
    fun anotherNetworkOrSiteKeepsItsOwnName() {
        val named = ChargerNames.withSiteNames(
            listOf(
                zunder("A", "Zunder/294918"),
                zunder("B", "Aire de Risle et Charentonne", network = "Ionity"),
                zunder("C", "Zunder/111222"),
                zunder("D", "Aire voisine", lat = 49.2),
            ),
        )
        assertEquals(
            listOf("Zunder/294918", "Aire de Risle et Charentonne", "Zunder/111222", "Aire voisine"),
            named.map { it.name },
        )
    }

    /** Campaign 3 (Royan): « Lidl France » and « Le Mans, France » shown as names, « 692 » as an operator. */
    @Test
    fun operatorAndTownWhenTheNameSaysNothing() {
        assertEquals("Lidl — Alençon", ChargerNames.readable("LFR0710EVCP02", "Lidl France", "ALENÇON"))
        assertEquals("Tesla — Le Mans", ChargerNames.readable("Le Mans, France", "Tesla"))
        assertEquals("Le Mans", ChargerNames.readable("Le Mans, France", null))
        // The name already carries the operator: no repetition.
        assertEquals(
            "SIGEIF - 28 bis Avenue Henri Barbusse, 92220 Bagneux",
            ChargerNames.readable("SIGEIF - 28 bis Avenue Henri Barbusse, 92220 Bagneux, France", "SIGEIF"),
        )
        // A real name is kept, the town is not added.
        assertEquals(
            "Relais la Dentelle d'Alencon",
            ChargerNames.readable("Relais la Dentelle d'Alencon", "X", "Alençon"),
        )
    }

    /** Emulated car of 28/12: the alert showed « IZIVIA FAST - McDonald's - VILLE LE M… ». */
    @Test
    fun theCarLeavesOutTheTownWrittenAfterTheName() {
        fun brief(name: String, town: String?, network: String? = null) =
            ChargerNames.brief(zunder("A", name, network).copy(town = town))
        val name = "IZIVIA FAST - McDonald's - VILLE LE MARCLET"
        assertEquals("IZIVIA FAST - McDonald's", brief(name, "Ville-le-Marclet"))
        assertEquals("Lidl", brief("LFR0710EVCP02", "ALENÇON", "Lidl France"))
        assertEquals("another town", name, brief(name, "Flixecourt"))
        assertEquals("no town known", name, brief(name, null))
        assertEquals("only the town", "Saumur", brief("Saumur", "Saumur"))
        assertNull(brief("LFR3108EVCP02", null))
    }

    @Test
    fun operatorsAreReadable() {
        assertNull(ChargerNames.operator("692"))
        assertNull(ChargerNames.operator(" "))
        assertEquals("Lidl", ChargerNames.operator("Lidl France"))
        assertEquals("Ionity", ChargerNames.operator("IONITY GMBH"))
        assertEquals("TotalEnergies Charge Rapide", ChargerNames.operator("TotalEnergies Charge Rapide"))
        assertEquals("France", ChargerNames.operator("France"))
    }

    @Test
    fun aNumericNetworkTakesTheBrandOfTheName() {
        assertEquals("IZIVIA FAST", ChargerNames.network("692", "IZIVIA FAST - McDonald's - Saumur"))
        assertNull(ChargerNames.network("692", "Station sans marque"))
        assertNull(ChargerNames.network("", null))
        assertEquals("Tesla", ChargerNames.network("Tesla", "Le Mans, France"))
        val row = "FRIZFPFAST164\t47.26510\t-0.09212\t150\tCT\t6\t692\tIZIVIA FAST - McDonald's - Saumur\t0\t"
        assertEquals("IZIVIA FAST", IrvePack.parse(row)!!.network)
        assertEquals("Saumur", IrvePack.parse("$row\tSaumur")!!.town)
    }
}
