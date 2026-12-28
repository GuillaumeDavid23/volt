package fr.hexoria.volt.ev.ask

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DriverQuestionBoardTest {
    private val board = DriverQuestionBoard()

    @Test
    fun oneQuestionAtATimeTheMostUsefulFirst() {
        val answers = mutableListOf<DriverAnswer>()
        board.ask(DriverQuestion.ChargeThere("Lille")) { answers += it }
        board.ask(DriverQuestion.ConfirmLevel(58)) { answers += it }
        assertEquals(DriverQuestion.ConfirmLevel(58), board.current)
        assertTrue(board.answer("confirm-level", DriverAnswer.Level(55.0)))
        assertEquals(DriverQuestion.ChargeThere("Lille"), board.current)
        assertTrue(board.answer("charge-there", DriverAnswer.Unknown))
        assertNull(board.current)
        assertEquals(listOf(DriverAnswer.Level(55.0), DriverAnswer.Unknown), answers)
    }

    @Test
    fun answeredOnOneScreenItLeavesTheOther() {
        var answers = 0
        var changes = 0
        board.addListener { changes++ }
        board.ask(DriverQuestion.ConfirmLevel(58)) { answers++ }
        board.ask(DriverQuestion.ConfirmLevel(58)) { answers++ }
        assertEquals("the same question again redraws nothing", 1, changes)
        assertTrue(board.answer("confirm-level", DriverAnswer.Yes))
        assertFalse(board.answer("confirm-level", DriverAnswer.No))
        assertEquals(1, answers)
        assertEquals(2, changes)
    }

    @Test
    fun aWithdrawnQuestionTakesNoAnswer() {
        board.ask(DriverQuestion.LevelAfterCharge(20)) { error("withdrawn") }
        board.withdraw("level-after-charge")
        assertNull(board.current)
        assertFalse(board.answer("level-after-charge", DriverAnswer.Level(80.0)))
    }

    @Test
    fun anAnswerMayAskTheNextQuestion() {
        board.ask(DriverQuestion.LevelAfterCharge(20)) { board.ask(DriverQuestion.ConfirmLevel(20)) {} }
        board.answer("level-after-charge", DriverAnswer.No)
        assertEquals(DriverQuestion.ConfirmLevel(20), board.current)
    }

    @Test
    fun aLevelToTypeWaitsForTheCarToStandStill() {
        var changes = 0
        board.addListener { changes++ }
        board.standing = false
        board.ask(DriverQuestion.LevelAfterCharge(20)) {}
        assertNull(board.current)
        val filled = DriverQuestion.FuelFilled
        board.ask(filled) {}
        assertEquals("one tap is enough for this one", filled, board.current)
        board.answer(filled.id, DriverAnswer.Yes)
        assertNull(board.current)
        val before = changes
        board.standing = true
        assertEquals(DriverQuestion.LevelAfterCharge(20), board.current)
        board.standing = true
        assertEquals("told once", before + 1, changes)
        board.standing = false
        assertNull("it drives on without an answer", board.current)
    }

    @Test
    fun aQuestionStaysOpenUntilItIsAnsweredOrGone() {
        board.open("check-level")
        assertFalse("nothing asked", board.isOpen("check-level"))
        board.ask(DriverQuestion.CheckLevel(54)) {}
        board.open("check-level")
        board.ask(DriverQuestion.CheckLevel(53)) {}
        assertTrue("new figure, same list", board.isOpen("check-level"))
        board.answer("check-level", DriverAnswer.Correct(-2))
        assertFalse(board.isOpen("check-level"))
        board.ask(DriverQuestion.CheckLevel(51)) {}
        board.open("check-level")
        board.withdraw("check-level")
        assertFalse(board.isOpen("check-level"))
    }
}
