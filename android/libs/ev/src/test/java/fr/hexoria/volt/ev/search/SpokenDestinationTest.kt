package fr.hexoria.volt.ev.search

import org.junit.Assert.assertEquals
import org.junit.Test

class SpokenDestinationTest {
    @Test
    fun `a spoken order leaves the place`() {
        mapOf(
            "Emmène-moi à Chartres" to "Chartres",
            "emmène moi au Burger King" to "Burger King",
            "aller à la gare d'Orléans" to "la gare d'Orléans",
            "aller jusqu\u2019à Lille" to "Lille",
            "Navigue vers Vierzon" to "Vierzon",
            "itinéraire pour Le Touquet" to "Le Touquet",
            "je veux aller chez Décathlon" to "Décathlon",
            "navigate to Lille" to "Lille",
        ).forEach { (spoken, place) -> assertEquals(place, SpokenDestination.placeIn(spoken)) }
    }

    @Test
    fun `a place is never cut`() {
        listOf(
            "Chartres", "Allerey", "rue d'Aller", "Aller", "aller à", "Va Piano", "Go Sport", "Drive Leclerc",
            "Direction départementale", "À la bonne heure", "",
        ).forEach { assertEquals(it, SpokenDestination.placeIn(it)) }
    }
}
