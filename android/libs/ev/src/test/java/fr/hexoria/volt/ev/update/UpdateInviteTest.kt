package fr.hexoria.volt.ev.update

import java.net.URI
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

class UpdateInviteTest {

    private fun parse(link: String): UpdateInvite? {
        val u = URI(link)
        return UpdateInvite.parse(u.scheme, u.host, u.rawPath, u.rawFragment)
    }

    @Test
    fun aLinkRoundTripsWithAnyPrintablePassword() {
        val pw = "Ab3+/=&%#?xZq9!kLm2~_.-"
        val invite = UpdateInvite("guillaume", pw, UpdateChannel.BETA)
        val back = parse(invite.link())
        assertEquals(invite, back)
        assertEquals(
            UpdateInvite("lea.t", "0123456789abcdef", null),
            parse(UpdateInvite("lea.t", "0123456789abcdef", null).link()),
        )
    }

    @Test
    fun aLinkMadeByTheServerToolIsRead() {
        // tools/volt/updates_invite.py guillaume --channel beta --show-link (password from VOLT_UPDATES_PASS)
        val py = "https://volt.hexoria.fr/inscription-mises-a-jour" +
            "#v1&u=guillaume&p=Ab3%2B%2F%3D%26%25%23%3FxZq9%21kLm2~_.-&c=beta"
        assertEquals(UpdateInvite("guillaume", "Ab3+/=&%#?xZq9!kLm2~_.-", UpdateChannel.BETA), parse(py))
    }

    @Test
    fun thePasswordNeverShowsInToString() {
        assertFalse(UpdateInvite("guillaume", "0123456789abcdefSECRET", null).toString().contains("SECRET"))
    }

    @Test
    fun anythingElseIsRefusedAsAWhole() {
        val ok = "u=guillaume&p=0123456789abcdef"
        listOf(
            "http://volt.hexoria.fr/inscription-mises-a-jour#v1&$ok",
            "https://evil.example/inscription-mises-a-jour#v1&$ok",
            "https://volt.hexoria.fr/l/#v1&$ok",
            "https://volt.hexoria.fr/inscription-mises-a-jour#v2&$ok",
            "https://volt.hexoria.fr/inscription-mises-a-jour#v1&u=guillaume&p=short",
            "https://volt.hexoria.fr/inscription-mises-a-jour#v1&u=Guillaume&p=0123456789abcdef",
            "https://volt.hexoria.fr/inscription-mises-a-jour#v1&$ok&c=nightly",
            "https://volt.hexoria.fr/inscription-mises-a-jour#v1&$ok&x=1",
            "https://volt.hexoria.fr/inscription-mises-a-jour#v1&$ok&u=other",
            "https://volt.hexoria.fr/inscription-mises-a-jour#v1&u=guillaume&p=0123456789abcdef%20",
            "https://volt.hexoria.fr/inscription-mises-a-jour",
        ).forEach { assertNull(it, parse(it)) }
        val bad = "v1&u=guillaume&p=%zz23456789abcdef"
        assertNull(UpdateInvite.parse("https", UpdateInvite.HOST, UpdateInvite.PATH, bad))
        assertEquals("guillaume", parse("https://volt.hexoria.fr/inscription-mises-a-jour/#v1&$ok")?.login)
    }
}
