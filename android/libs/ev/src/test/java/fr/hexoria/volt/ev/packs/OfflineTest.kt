package fr.hexoria.volt.ev.packs

import java.io.IOException
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OfflineTest {
    @Test
    fun noHostNoRouteOrTimeoutMeanOffline() {
        assertTrue(Offline.means(UnknownHostException("Unable to resolve host \"example.org\"")))
        assertTrue(Offline.means(ConnectException("failed to connect")))
        assertTrue(Offline.means(SocketTimeoutException("timeout")))
    }

    @Test
    fun aWrappedCauseCounts() {
        assertTrue(Offline.means(IOException("download", UnknownHostException("no host"))))
    }

    @Test
    fun otherFailuresAreNotOffline() {
        assertFalse(Offline.means(IOException("HTTP 500")))
        assertFalse(Offline.means(IllegalStateException("bad manifest")))
        assertFalse(Offline.means(null))
    }
}
