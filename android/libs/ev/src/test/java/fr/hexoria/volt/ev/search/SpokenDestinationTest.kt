package fr.hexoria.volt.ev.search

import org.junit.Assert.assertEquals
import org.junit.Test

class SpokenDestinationTest {
    @Test
    fun `a spoken order leaves the place`() {
        mapOf(
            "Emmène-moi à Abbeville" to "Abbeville",
            "emmène moi au Burger King" to "Burger King",
            "aller à la gare d'Amiens" to "la gare d'Amiens",
            "aller jusqu\u2019à Lille" to "Lille",
            "Navigue vers Boufflers" to "Boufflers",
            "itinéraire pour Le Touquet" to "Le Touquet",
            "je veux aller chez Décathlon" to "Décathlon",
            "navigate to Lille" to "Lille",
        ).forEach { (spoken, place) -> assertEquals(place, SpokenDestination.placeIn(spoken)) }
    }

    @Test
    fun `a place is never cut`() {
        listOf(
            "Abbeville", "Allery", "rue d'Aller", "Aller", "aller à", "Va Piano", "Go Sport", "Drive Leclerc",
            "Direction départementale", "À la bonne heure", "",
        ).forEach { assertEquals(it, SpokenDestination.placeIn(it)) }
    }
}
