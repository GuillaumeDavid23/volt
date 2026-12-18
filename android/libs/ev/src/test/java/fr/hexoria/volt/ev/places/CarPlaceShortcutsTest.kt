package fr.hexoria.volt.ev.places

import fr.hexoria.volt.ev.places.CarHomeTile.BOOKMARKS
import fr.hexoria.volt.ev.places.CarHomeTile.CATEGORIES
import fr.hexoria.volt.ev.places.CarHomeTile.HOME
import fr.hexoria.volt.ev.places.CarHomeTile.SEARCH
import fr.hexoria.volt.ev.places.CarHomeTile.SETTINGS
import fr.hexoria.volt.ev.places.CarHomeTile.WORK
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CarPlaceShortcutsTest {
    @After
    fun reset() {
        PlaceShortcutProvider.source = null
    }

    @Test
    fun placesComeFirstWhenThereIsRoom() {
        assertEquals(
            listOf(HOME, WORK, SEARCH, CATEGORIES, BOOKMARKS, SETTINGS),
            CarHomeGrid.tiles(homeSet = true, workSet = true, maxItems = 6),
        )
        // Not set: still shown as a hint while the host allows six tiles.
        assertEquals(
            listOf(HOME, WORK, SEARCH, CATEGORIES, BOOKMARKS, SETTINGS),
            CarHomeGrid.tiles(homeSet = false, workSet = false, maxItems = 6),
        )
    }

    @Test
    fun smallGridDropsUnsetPlacesThenCategories() {
        assertEquals(
            listOf(HOME, SEARCH, CATEGORIES, BOOKMARKS, SETTINGS),
            CarHomeGrid.tiles(homeSet = true, workSet = false, maxItems = 5),
        )
        assertEquals(
            listOf(SEARCH, CATEGORIES, BOOKMARKS, SETTINGS),
            CarHomeGrid.tiles(homeSet = false, workSet = false, maxItems = 4),
        )
        assertEquals(
            listOf(HOME, WORK, SEARCH, BOOKMARKS, SETTINGS),
            CarHomeGrid.tiles(homeSet = true, workSet = true, maxItems = 5),
        )
        assertEquals(
            listOf(HOME, WORK, SEARCH, SETTINGS),
            CarHomeGrid.tiles(homeSet = true, workSet = true, maxItems = 4),
        )
    }

    @Test
    fun searchAndSettingsAlwaysStay() {
        assertEquals(listOf(SEARCH, SETTINGS), CarHomeGrid.tiles(homeSet = true, workSet = true, maxItems = 1))
    }

    @Test
    fun providerReadsTheInjectedSource() {
        assertNull(PlaceShortcutProvider.get(ShortcutKind.HOME))
        val home = PlaceShortcut(ShortcutKind.HOME, "Maison", 49.89, 2.30)
        PlaceShortcutProvider.source = PlaceShortcutSource { if (it == ShortcutKind.HOME) home else null }
        assertEquals(home, PlaceShortcutProvider.get(ShortcutKind.HOME))
        assertNull(PlaceShortcutProvider.get(ShortcutKind.WORK))
    }

    @Test
    fun brokenSourceReadsAsNotSet() {
        PlaceShortcutProvider.source = PlaceShortcutSource { error("prefs unavailable") }
        assertNull(PlaceShortcutProvider.get(ShortcutKind.HOME))
    }
}
