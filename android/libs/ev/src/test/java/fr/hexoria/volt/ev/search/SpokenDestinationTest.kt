package fr.hexoria.volt.ev.search

import fr.hexoria.volt.ev.places.ShortcutKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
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
            "Direction départementale", "À la bonne heure", "", "Cherche Midi", "Rue du Cherche Midi", "Une borne",
            "La Station", "Chargeur", "Trouville", "trouve", "Le Coin", "Un Dimanche à la Campagne",
        ).forEach { assertEquals(it, SpokenDestination.placeIn(it)) }
    }

    @Test
    fun `a request for what is near leaves what to look for`() {
        mapOf(
            "Trouve une borne près d'ici" to "borne de recharge",
            "trouve-moi une borne de recharge rapide" to "borne de recharge",
            "borne électrique la plus proche" to "borne de recharge",
            "cherche une station essence" to "station-service",
            "Va à la station-service la plus proche" to "station-service",
            "où est la gare de Lille" to "la gare de Lille",
            "je cherche un restaurant à proximité" to "restaurant",
            "Boulangerie près de moi" to "Boulangerie",
            "find a supermarket near me" to "supermarket",
        ).forEach { (spoken, place) -> assertEquals(place, SpokenDestination.placeIn(spoken)) }
    }

    @Test
    fun `home and work are the driver's own places`() {
        listOf(
            "Emmène-moi à la maison", "ramène-moi chez moi", "maison", "à la maison", "on rentre à la maison",
            "aller chez moi", "Domicile", "take me home", "navigate to home",
        ).forEach { assertEquals(it, ShortcutKind.HOME, SpokenDestination.shortcutIn(it)) }
        listOf("Va au travail", "travail", "emmène-moi au bureau", "aller à mon travail", "go to work")
            .forEach { assertEquals(it, ShortcutKind.WORK, SpokenDestination.shortcutIn(it)) }
        listOf(
            "Maison de la presse", "la maison du café", "chez Moïse", "bureau de poste", "Chartres", "aller", "",
            "Maisons-Alfort", "Maison Médicale",
        ).forEach { assertNull(it, SpokenDestination.shortcutIn(it)) }
    }
}
