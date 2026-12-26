package fr.hexoria.volt.app

import app.organicmaps.R
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.xmlpull.v1.XmlPullParser

/** What leaves the phone with the backup of Android: said in the privacy policy and in GOOGLE_PLAY_DATA_SAFETY.md. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = VoltAppStartTest.NoCoreApplication::class)
class BackupRulesTest {
    private fun included(rules: Int): List<String> {
        val xml = RuntimeEnvironment.getApplication().resources.getXml(rules)
        val found = mutableListOf<String>()
        while (xml.next() != XmlPullParser.END_DOCUMENT) {
            if (xml.eventType == XmlPullParser.START_TAG && xml.name == "include") {
                found += xml.getAttributeValue(null, "domain") + ":" + xml.getAttributeValue(null, "path")
            }
        }
        return found
    }

    @Test
    fun onlyTheKeptPlacesAreBackedUp() {
        assertEquals(listOf("file:bookmarks/"), included(R.xml.backup_content))
        // The backup in the cloud, then the transfer from one phone to another.
        assertEquals(listOf("file:bookmarks/", "file:bookmarks/"), included(R.xml.backup_content_v31))
    }
}
