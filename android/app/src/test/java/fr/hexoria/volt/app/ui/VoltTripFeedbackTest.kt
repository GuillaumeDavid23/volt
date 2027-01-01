package fr.hexoria.volt.app.ui

import android.widget.EditText
import androidx.appcompat.app.AppCompatActivity
import app.organicmaps.R
import app.organicmaps.sdk.routing.RoutingController
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.button.MaterialButtonToggleGroup
import com.google.android.material.chip.Chip
import com.google.android.material.chip.ChipGroup
import fr.hexoria.volt.app.VoltAppStartTest
import fr.hexoria.volt.ev.feedback.TripTopic
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.MockedStatic
import org.mockito.Mockito.mock
import org.mockito.Mockito.mockStatic
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDialog

@RunWith(RobolectricTestRunner::class)
@Config(
    sdk = [34],
    application = VoltAppStartTest.NoCoreApplication::class,
    instrumentedPackages = ["app.organicmaps.sdk"],
)
class VoltTripFeedbackTest {
    private lateinit var routing: MockedStatic<RoutingController>

    @Before
    fun setUp() {
        val idle = mock(RoutingController::class.java)
        routing = mockStatic(RoutingController::class.java)
        routing.`when`<RoutingController> { RoutingController.get() }.thenReturn(idle)
        RuntimeEnvironment.getApplication().registerActivityLifecycleCallbacks(VoltTripFeedback.screens)
    }

    @After
    fun tearDown() {
        RuntimeEnvironment.getApplication().unregisterActivityLifecycleCallbacks(VoltTripFeedback.screens)
        routing.close()
    }

    private fun sheet() = ShadowDialog.getLatestDialog() as BottomSheetDialog

    private fun topic(sheet: BottomSheetDialog, topic: TripTopic): Chip =
        sheet.findViewById<ChipGroup>(R.id.volt_feedback_topics)!!.findViewWithTag(topic)

    @Test
    fun turningThePhoneKeepsTheAnswer() {
        val screen = Robolectric.buildActivity(AppCompatActivity::class.java)
        screen.get().setTheme(R.style.MwmTheme)
        screen.setup()
        VoltTripFeedback.endedForTests(startMs = 0, endMs = 600_000)
        VoltTripFeedback.maybeShow(screen.get())
        val first = sheet()
        first.findViewById<MaterialButtonToggleGroup>(R.id.volt_feedback_rating)!!.check(R.id.volt_feedback_bad)
        topic(first, TripTopic.ROUTE).isChecked = true
        first.findViewById<EditText>(R.id.volt_feedback_comment)!!.setText("Un détour")

        screen.recreate()
        assertFalse("the old sheet is closed", first.isShowing)
        screen.get().setTheme(R.style.MwmTheme)
        VoltTripFeedback.maybeShow(screen.get())
        val second = sheet()
        assertNotSame(first, second)
        assertEquals(
            R.id.volt_feedback_bad,
            second.findViewById<MaterialButtonToggleGroup>(R.id.volt_feedback_rating)!!.checkedButtonId,
        )
        assertTrue(topic(second, TripTopic.ROUTE).isChecked)
        assertFalse(topic(second, TripTopic.BATTERY).isChecked)
        assertEquals("Un détour", second.findViewById<EditText>(R.id.volt_feedback_comment)!!.text.toString())

        second.dismiss()
        ShadowDialog.reset()
        VoltTripFeedback.maybeShow(screen.get())
        assertNull("asked once", ShadowDialog.getLatestDialog())
    }
}
