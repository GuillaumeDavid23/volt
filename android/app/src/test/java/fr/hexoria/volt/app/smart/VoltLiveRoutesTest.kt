package fr.hexoria.volt.app.smart

import app.organicmaps.sdk.Framework
import app.organicmaps.sdk.routing.RoutingController
import fr.hexoria.volt.app.VoltAppStartTest
import fr.hexoria.volt.app.VoltQuestionText
import fr.hexoria.volt.app.VoltTripResume
import fr.hexoria.volt.ev.ask.DriverAnswer
import fr.hexoria.volt.ev.ask.DriverNotice
import fr.hexoria.volt.ev.ask.DriverQuestion
import fr.hexoria.volt.ev.ask.DriverQuestions
import fr.hexoria.volt.ev.smart.LiveRoute
import fr.hexoria.volt.ev.smart.LiveTopic
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.ArgumentMatchers.anyInt
import org.mockito.MockedStatic
import org.mockito.Mockito.mock
import org.mockito.Mockito.mockStatic
import org.mockito.Mockito.never
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** Another route became faster on the way: asked once it lasts, and only a yes changes the route. */
@RunWith(RobolectricTestRunner::class)
@Config(
    sdk = [34],
    qualifiers = "fr",
    application = VoltAppStartTest.NoCoreApplication::class,
    instrumentedPackages = ["app.organicmaps.sdk"],
)
class VoltLiveRoutesTest {
    private val app get() = RuntimeEnvironment.getApplication()
    private val mocks = mutableListOf<MockedStatic<*>>()
    private lateinit var core: MockedStatic<Framework>
    private val told = mutableListOf<DriverNotice>()
    private val listen: (DriverNotice) -> Unit = { told += it }
    private val faster = LiveRoute(1, LiveTopic.FASTER_ROUTE, 720.0, null, 900.0, false, 12.0)

    @Before
    fun setUp() {
        mockStatic(RoutingController::class.java).also { mocks += it }
            .`when`<RoutingController> { RoutingController.get() }.thenReturn(mock(RoutingController::class.java))
        core = mockStatic(Framework::class.java).also { mocks += it }
        VoltLiveAdvice.tripId = { "trip" }
        VoltLiveAdvice.reset()
        VoltLiveRoutes.forgetForTests()
        DriverQuestions.board.addNoticeListener(listen)
    }

    @After
    fun tearDown() {
        VoltLiveRoutes.forgetForTests()
        VoltLiveAdvice.tripId = VoltTripResume::liveTripId
        VoltLiveAdvice.reset()
        DriverQuestions.board.removeNoticeListener(listen)
        mocks.forEach { it.close() }
    }

    private fun asked() = DriverQuestions.board.current as? DriverQuestion.OtherRoute

    private fun engineTakes(taken: Boolean) {
        core.`when`<Boolean> { Framework.nativeFollowVoltVariant(1) }.thenReturn(taken)
    }

    private fun askNow() {
        VoltLiveRoutes.propose(app, listOf(faster), 0)
        assertNull("a gain that may not last", asked())
        VoltLiveRoutes.propose(app, listOf(faster), HELD_MS)
        assertEquals(1, asked()?.route?.variant)
    }

    @Test
    fun aYesTakesTheRoute() {
        engineTakes(true)
        askNow()
        val question = requireNotNull(asked())
        assertEquals("Autre itinéraire : 12\u00a0min de moins", VoltQuestionText.title(app, question))
        core.verify({ Framework.nativeFollowVoltVariant(anyInt()) }, never())
        DriverQuestions.board.answer(question.id, DriverAnswer.Yes)
        core.verify { Framework.nativeFollowVoltVariant(1) }
        assertEquals(listOf(DriverNotice.CHANGING_ROUTE), told)
    }

    @Test
    fun aRouteTheEngineCannotTakeIsSaid() {
        engineTakes(false)
        askNow()
        DriverQuestions.board.answer("other-route", DriverAnswer.Yes)
        assertEquals(listOf(DriverNotice.ROUTE_NOT_CHANGED), told)
    }

    @Test
    fun aNoIsKept() {
        askNow()
        DriverQuestions.board.answer("other-route", DriverAnswer.No)
        VoltLiveRoutes.propose(app, listOf(faster), HELD_MS + 60 * 60_000L)
        VoltLiveRoutes.propose(app, listOf(faster), 2 * HELD_MS + 60 * 60_000L)
        assertNull(asked())
        assertTrue(told.isEmpty())
        core.verify({ Framework.nativeFollowVoltVariant(anyInt()) }, never())
    }

    @Test
    fun theQuestionGoesWhenTheGainDoes() {
        askNow()
        VoltLiveRoutes.propose(app, emptyList(), HELD_MS + 10_000)
        assertNull(asked())
    }

    private companion object {
        const val HELD_MS = 100_000L
    }
}
