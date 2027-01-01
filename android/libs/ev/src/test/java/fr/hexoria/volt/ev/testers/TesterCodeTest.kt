package fr.hexoria.volt.ev.testers

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TesterCodeTest {
    @Test
    fun typedPastedOrScanned() {
        val code = "0123456789AB"
        listOf("0123-4567-89ab", " o123 4567 89AB", "OI23-4567-89AB", "https://volt.hexoria.fr/invitation#0123456789AB")
            .forEach { assertEquals(it, code, TesterCode.normalize(it)) }
        assertEquals(code, TesterCode.fromLink("https", "volt.hexoria.fr", "/invitation/", code))
        assertEquals("0123-4567-89AB", TesterCode.show(code))
    }

    @Test
    fun theLinkNamesTheMapsToo() {
        val link = "https://volt.hexoria.fr/invitation#0123456789AB.80.2a.99.80.62.59.60.02"
        assertEquals("0123456789AB", TesterCode.normalize(link))
        assertEquals(listOf("80", "2A", "62", "59", "60"), TesterCode.departments(link))
        assertEquals(listOf("80"), TesterCode.departments("0123456789AB.80"))
        listOf(null, "", "0123-4567-89AB", "0123456789AB.").forEach {
            assertEquals(emptyList<String>(), TesterCode.departments(it))
        }
    }

    @Test
    fun anythingElseIsRefused() {
        listOf(null, "", "0123-4567-89A", "0123-4567-89AU", "0123-4567-89ABC").forEach {
            assertNull(TesterCode.normalize(it))
        }
        assertNull(TesterCode.fromLink("http", "volt.hexoria.fr", "/invitation", "0123456789AB"))
        assertNull(TesterCode.fromLink("https", "volt.hexoria.fr.example.com", "/invitation", "0123456789AB"))
        assertNull(TesterCode.fromLink("https", "volt.hexoria.fr", "/l/", "0123456789AB"))
    }
}
