package fr.hexoria.volt.ev.search

import org.junit.Assert.assertEquals
import org.junit.Test

class SearchResultIconTest {
    private val carChargers = listOf("Borne de recharge", "Borne de recharge pour voitures")

    @Test
    fun carChargersGetTheHexagonalBadge() {
        assertEquals(SearchResultIcon.CHARGER, SearchResultIcon.of("Borne de recharge", carChargers))
        assertEquals(SearchResultIcon.CHARGER, SearchResultIcon.of(" borne de recharge pour voitures ", carChargers))
    }

    @Test
    fun otherResultsGetThePin() {
        assertEquals(SearchResultIcon.PLACE, SearchResultIcon.of("Ville", carChargers))
        assertEquals(SearchResultIcon.PLACE, SearchResultIcon.of("Borne de recharge pour vélos", carChargers))
        assertEquals(SearchResultIcon.PLACE, SearchResultIcon.of("", carChargers))
        assertEquals(SearchResultIcon.PLACE, SearchResultIcon.of(null, carChargers))
    }

    @Test
    fun aPlacesPackDescriptionMentioningChargingIsNotACharger() {
        // Places pack results carry "category • sources • to be checked" as their type.
        assertEquals(
            SearchResultIcon.PLACE,
            SearchResultIcon.of("Garage • Overture • à vérifier", carChargers),
        )
    }
}
