package app.organicmaps.bookmarks

import android.os.Bundle
import android.os.Looper
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import app.organicmaps.R
import app.organicmaps.sdk.bookmarks.data.BookmarkCategory
import app.organicmaps.sdk.bookmarks.data.BookmarkManager
import app.organicmaps.util.bottomsheet.MenuBottomSheetItem
import fr.hexoria.volt.app.VoltAppStartTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.shadows.ShadowDialog
import org.robolectric.util.ReflectionHelpers.ClassParameter.from
import org.robolectric.util.ReflectionHelpers.callConstructor

/** A list of saved places is deleted with all its content: only after a clear yes. */
@RunWith(RobolectricTestRunner::class)
@Config(
    sdk = [34],
    application = VoltAppStartTest.NoCoreApplication::class,
    instrumentedPackages = ["app.organicmaps.sdk"],
    shadows = [BookmarkCategoriesFragmentTest.Lists::class],
)
class BookmarkCategoriesFragmentTest {
    @Implements(BookmarkManager::class)
    class Lists {
        @Implementation
        fun getCategories(): List<BookmarkCategory> = listOf(category(1, "Holidays"), category(2, "Work"))

        @Implementation
        fun deleteCategory(id: Long) {
            deleted += id
        }

        private fun category(id: Long, name: String) = callConstructor(
            BookmarkCategory::class.java,
            from(Long::class.javaPrimitiveType, id),
            from(String::class.java, name),
            from(String::class.java, ""),
            from(String::class.java, ""),
            from(Int::class.javaPrimitiveType, 0),
            from(Int::class.javaPrimitiveType, 3),
            from(Int::class.javaPrimitiveType, 0),
            from(Boolean::class.javaPrimitiveType, true),
        )
    }

    class Screen : AppCompatActivity() {
        override fun onCreate(savedInstanceState: Bundle?) {
            setTheme(R.style.MwmTheme)
            super.onCreate(savedInstanceState)
            if (savedInstanceState != null) return
            supportFragmentManager.beginTransaction()
                .add(android.R.id.content, BookmarkCategoriesFragment()).commitNow()
        }
    }

    @After
    fun tearDown() = deleted.clear()

    @Test
    fun aListIsDeletedOnlyOnceConfirmed() {
        val screen = Robolectric.buildActivity(Screen::class.java).setup()
        askToDelete(screen.get())
        press(AlertDialog.BUTTON_NEGATIVE)
        assertEquals(emptyList<Long>(), deleted)

        askToDelete(screen.get())
        assertEquals(emptyList<Long>(), deleted)
        screen.recreate()
        press(AlertDialog.BUTTON_POSITIVE)
        assertEquals(listOf(2L), deleted)
    }

    /** The menu of the second list, then its last line. */
    private fun askToDelete(screen: AppCompatActivity) {
        val fragment = screen.supportFragmentManager.fragments.filterIsInstance<BookmarkCategoriesFragment>().single()
        fragment.javaClass.getDeclaredMethod("showBottomMenu", BookmarkCategory::class.java).run {
            isAccessible = true
            invoke(fragment, BookmarkManager.INSTANCE.categories[1])
        }
        val delete: MenuBottomSheetItem = fragment.getMenuBottomSheetItems("").last()
        assertEquals(R.string.delete, delete.titleRes)
        delete.onClickListener.onClick()
        shadowOf(Looper.getMainLooper()).idle()
    }

    private fun press(button: Int) {
        (ShadowDialog.getLatestDialog() as AlertDialog).getButton(button).performClick()
        shadowOf(Looper.getMainLooper()).idle()
    }

    private companion object {
        val deleted = mutableListOf<Long>()
    }
}
