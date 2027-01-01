package app.organicmaps.downloader

import android.os.Bundle
import androidx.activity.OnBackPressedCallback
import app.organicmaps.sdk.downloader.CountryItem
import java.util.Stack
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mockito.CALLS_REAL_METHODS
import org.mockito.Mockito.mock
import org.mockito.Mockito.mockStatic
import org.mockito.Mockito.withSettings
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** « My maps » opened on a folder, then made again by the switch to the night (screen review of Alpha 6.1). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class DownloaderFolderTest {
    private val back = object : OnBackPressedCallback(false) {
        override fun handleOnBackPressed() = Unit
    }

    private fun adapter(): DownloaderAdapter =
        mock(DownloaderAdapter::class.java, withSettings().defaultAnswer(CALLS_REAL_METHODS)).also {
            set(it, "mPath", Stack<Any>())
            set(it, "mBackPressedCallback", back)
            set(it, "mMyMapsMode", true)
        }

    private fun set(adapter: DownloaderAdapter, name: String, value: Any) =
        DownloaderAdapter::class.java.getDeclaredField(name).run {
            isAccessible = true
            set(adapter, value)
        }

    @Test
    fun theOpenFolderComesBack() = mockStatic(CountryItem::class.java).use { items ->
        items.`when`<CountryItem> { CountryItem.fill("France") }.thenReturn(CountryItem("France"))
        val first = Bundle().apply {
            putParcelableArrayList(
                "path",
                arrayListOf(
                    Bundle().apply {
                        putString("id", "France")
                        putBoolean("my_maps", true)
                        putInt("position", 3)
                        putInt("offset", -12)
                    },
                ),
            )
            putBoolean("my_maps", true)
        }
        val saved = Bundle()
        adapter().apply {
            restoreFolder(first)
            saveFolder(saved)
        }
        val again = adapter().apply { restoreFolder(saved) }

        assertTrue(again.canGoUpwards())
        assertTrue(again.isMyMapsMode)
        assertEquals("France", again.currentRootId)
        assertTrue(back.isEnabled)
        val level = saved.getParcelableArrayList("path", Bundle::class.java)!!.single()
        assertEquals(3, level.getInt("position"))
        assertEquals(-12, level.getInt("offset"))
    }

    @Test
    fun aFreshScreenStaysAtTheTop() {
        val adapter = adapter().apply { restoreFolder(Bundle()) }
        assertFalse(adapter.canGoUpwards())
        assertTrue(adapter.isMyMapsMode)
    }
}
