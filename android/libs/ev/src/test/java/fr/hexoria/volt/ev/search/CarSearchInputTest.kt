package fr.hexoria.volt.ev.search

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CarSearchInputTest {
    @Test
    fun `refresh waits until the driver stops speaking`() {
        val input = CarSearchInput()
        assertEquals(0, input.refreshDelayMs(0))
        assertTrue(input.onTextChanged("gare", 100))
        assertEquals(1000, input.refreshDelayMs(100))
        assertTrue(input.onTextChanged("gare d'Amiens", 900))
        assertEquals(1000, input.refreshDelayMs(900))
        assertEquals(1, input.refreshDelayMs(1899))
        assertEquals(0, input.refreshDelayMs(1900))
    }

    @Test
    fun `a submitted text is shown at once`() {
        val input = CarSearchInput()
        input.onTextChanged("gare", 100)
        input.onSubmitted("gare d'Amiens", 200)
        assertEquals("gare d'Amiens", input.text)
        assertEquals(0, input.refreshDelayMs(200))
    }

    @Test
    fun `the host emptying its field after a dictation keeps the text`() {
        val input = CarSearchInput()
        input.onSubmitted("Abbeville", 1000)
        assertFalse(input.onTextChanged("", 1100))
        assertEquals("Abbeville", input.text)
        assertEquals(0, input.refreshDelayMs(1100))
    }

    @Test
    fun `a final text sent after the submit survives the host emptying its field`() {
        val input = CarSearchInput()
        input.onSubmitted("gare de", 1000)
        assertTrue(input.onTextChanged("gare de Lille", 1200))
        assertFalse(input.onTextChanged("", 1300))
        assertEquals("gare de Lille", input.text)
    }

    @Test
    fun `the driver can still clear the search`() {
        val input = CarSearchInput()
        input.onSubmitted("Abbeville", 1000)
        assertTrue(input.onTextChanged("", 2500))
        assertEquals("", input.text)
    }

    @Test
    fun `erasing the last typed letter clears at once`() {
        val input = CarSearchInput()
        input.onTextChanged("a", 1000)
        assertTrue(input.onTextChanged("", 1100))
        assertEquals("", input.text)
    }

    @Test
    fun `a blank submit keeps the text received before`() {
        val input = CarSearchInput()
        input.onTextChanged("Abbeville", 1000)
        input.onSubmitted("", 1200)
        assertEquals("Abbeville", input.text)
    }

    @Test
    fun `the text already shown is not a new input`() {
        val input = CarSearchInput("Abbeville")
        assertFalse(input.onTextChanged("Abbeville", 100))
        assertEquals(0, input.refreshDelayMs(100))
    }
}
