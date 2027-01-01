package fr.hexoria.volt.ev

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AddressTownTest {
    @Test
    fun bothPublishedShapesGiveTheTown() {
        assertEquals("Le Port-Marly", AddressTown.of("8 Avenue de Saint-Germain 78560 Le Port-Marly"))
        assertEquals("Paris", AddressTown.of("37 Rue la Boétie, 75008 Paris"))
        assertEquals("Saint-Dizier", AddressTown.of("Rue de la Tambourine, Saint-Dizier 52100 France"))
        assertEquals("Mouaze", AddressTown.of("1 rue de l'Illet (Arrêt Multimodal), 35250 Mouaze"))
        assertEquals("GENESTON", AddressTown.of("2 Place de la Madeleine 44140 GENESTON (44)"))
        assertEquals("Lille", AddressTown.of("Gare, 59000 Lille Cedex 9"))
        assertEquals("Salles", AddressTown.of("4 rue X, 33770 Salles, France"))
    }

    @Test
    fun anythingElseIsNotGuessed() {
        for (address in listOf(
            "",
            "Place du Champ de Foire",
            "18 chemin de croisette 62118",
            "75008 Rue la Boétie",
            "33000 France",
            "203 Herbesthaler Straße, 4700 Eupen",
        )) {
            assertNull(address, AddressTown.of(address))
        }
    }

    @Test
    fun textDecodedTwiceIsRepaired() {
        assertEquals("Saiguède", AddressTown.repaired("Saigu\u00c3\u00a8de"))
        assertEquals("École", AddressTown.repaired("\u00c3\u0089cole"))
        assertEquals("Ardèche", AddressTown.repaired("Ard\u00c3\u0083\u00c2\u00a8che"))
        assertEquals("SÃO", AddressTown.repaired("SÃO"))
        assertEquals("Saiguède", AddressTown.repaired("Saiguède"))
    }
}
