package fr.hexoria.volt.ev.ask

import fr.hexoria.volt.ev.charge.ChargeNeed
import fr.hexoria.volt.ev.charge.ChargeProposal
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class QuestionAlertTest {
    private var now = 1_000L
    private val board = DriverQuestionBoard()
    private val alert = QuestionAlert(board) { now }

    private fun ask(arrival: Double, need: ChargeNeed = ChargeNeed.COMFORT) =
        board.ask(DriverQuestion.AddCharge(ChargeProposal(need, arrival, false, emptyList(), null, 0.0))) {}

    private fun withdraw() = board.withdraw("add-charge")

    @Test
    fun nothingToShowWithoutAQuestion() = assertEquals(0, alert.timeLeftMs())

    @Test
    fun newFiguresKeepTheTimeLeft() {
        ask(8.0)
        assertEquals(30_000, alert.timeLeftMs())
        now += 20_000
        ask(7.0)
        assertEquals(10_000, alert.timeLeftMs())
        now += 60_000
        ask(6.0)
        assertEquals(0, alert.timeLeftMs())
    }

    @Test
    fun aRouteCalculatedAgainDoesNotBringBackAClosedAlert() {
        ask(8.0)
        alert.timeLeftMs()
        alert.closed("add-charge")
        repeat(20) {
            withdraw()
            now += 20_000
            ask(8.0)
            assertEquals(0, alert.timeLeftMs())
        }
    }

    @Test
    fun aRiskComesBackOnceEvenIfItWavers() {
        ask(8.0)
        alert.timeLeftMs()
        alert.closed("add-charge")
        ask(3.0, ChargeNeed.BREAKDOWN)
        assertEquals(30_000, alert.timeLeftMs())
        alert.closed("add-charge")
        ask(6.0)
        assertEquals(0, alert.timeLeftMs())
        ask(3.0, ChargeNeed.BREAKDOWN)
        assertEquals(0, alert.timeLeftMs())
    }

    @Test
    fun askedAgainAfterARefusalIsANewQuestion() {
        ask(8.0)
        alert.timeLeftMs()
        assertTrue(board.answer("add-charge", DriverAnswer.No))
        assertEquals(0, alert.timeLeftMs())
        now += 60_000
        ask(5.0)
        assertEquals(30_000, alert.timeLeftMs())
    }

    @Test
    fun aLongAbsenceIsANewSituation() {
        ask(8.0)
        alert.timeLeftMs()
        now += 60_000
        withdraw()
        now += QuestionAlert.FORGOTTEN_MS
        ask(8.0)
        assertEquals(30_000, alert.timeLeftMs())
    }

    @Test
    fun anotherTripRightAfterHasItsOwnAlert() {
        ask(8.0)
        alert.timeLeftMs()
        now += 60_000
        withdraw()
        alert.forget("add-charge")
        now += 60_000
        ask(8.0)
        assertEquals(30_000, alert.timeLeftMs())
    }

    @Test
    fun aQuestionWaitingForLongIsNotAnAbsence() {
        ask(8.0)
        alert.timeLeftMs()
        now += 2 * QuestionAlert.FORGOTTEN_MS
        ask(7.0)
        assertEquals(0, alert.timeLeftMs())
    }

    @Test
    fun onlyTheRiskNotToArriveIsCritical() {
        ask(8.0)
        assertFalse(board.current!!.critical)
        ask(3.0, ChargeNeed.BREAKDOWN)
        assertTrue(board.current!!.critical)
        listOf(DriverQuestion.ConfirmLevel(5), DriverQuestion.LevelAfterCharge(5), DriverQuestion.ChargeThere(null))
            .forEach { assertFalse(it.critical) }
    }
}
