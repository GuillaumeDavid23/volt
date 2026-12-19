package fr.hexoria.volt.app.update

import fr.hexoria.volt.ev.update.ReleaseNotes
import fr.hexoria.volt.ev.update.UpdateRelease
import org.junit.Assert.assertEquals
import org.junit.Test

class ReleaseCodecTest {
    @Test
    fun theOfferedReleaseIsStoredAndReadBackUnchanged() {
        val r = UpdateRelease(
            versionCode = 30507718,
            versionName = "4.5.2 « routage »",
            commit = "36b94db2",
            size = 198714924,
            sha256 = "c67ca560a34c273ec93333a96303eb6a4702e2c4f7f527bf650b0a60b7367c74",
            url = "https://volt.hexoria.fr/updates/v1/apk/VoltNav-30507718-36b94db2-arm64.apk",
            minSdk = 23,
            abis = listOf("arm64-v8a"),
            minInstalledVersionCode = 30507000,
            publishedAt = "2026-12-19T15:00:00Z",
            notes = mapOf(
                "fr" to ReleaseNotes("Routage \"naturel\"", listOf("Demi-tours\\brèches", "OBD2\nreconnexion")),
            ),
            critical = true,
        )
        assertEquals(r, ReleaseCodec.decode(ReleaseCodec.encode(r)))
    }
}
