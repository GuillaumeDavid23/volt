package fr.hexoria.volt.ev.ask

import fr.hexoria.volt.ev.charge.ChargeNeed
import fr.hexoria.volt.ev.charge.ChargeProposal

/**
 * One simple question VoltNav asks the driver, with the answers it takes. The logic decides when to ask and what an
 * answer does; the phone, Android Auto (and CarPlay) only show it and send the answer back ([DriverQuestionBoard]).
 */
sealed interface DriverQuestion {
    /** Stable while the same thing is asked: a new version of the figures keeps the id. */
    val id: String

    /** Lower first when several wait. */
    val rank: Int

    /** The buttons, the main one first. */
    val choices: List<DriverChoice>

    /** « Ajouter l'arrêt | Continuer »: [DriverAnswer.Yes] adds the stop, [DriverAnswer.No] goes on without. */
    data class AddCharge(val proposal: ChargeProposal) : DriverQuestion {
        override val id = "add-charge"
        override val rank = if (proposal.need == ChargeNeed.BREAKDOWN) 0 else 2
        override val choices =
            listOfNotNull(DriverChoice.ADD_STOP.takeIf { proposal.first != null }, DriverChoice.GO_ON)
    }

    /** « Votre batterie est-elle toujours à 58 % ? »: [DriverAnswer.Yes], or the right [DriverAnswer.Level]. */
    data class ConfirmLevel(val percent: Int) : DriverQuestion {
        override val id = "confirm-level"
        override val rank = 1
        override val choices = listOf(DriverChoice.YES, DriverChoice.ENTER_LEVEL)
    }

    /** After a probable charge, no measure: [DriverAnswer.Level], or [DriverAnswer.No] (not charged). */
    data class LevelAfterCharge(val beforePercent: Int) : DriverQuestion {
        override val id = "level-after-charge"
        override val rank = 1
        override val choices = listOf(DriverChoice.ENTER_LEVEL, DriverChoice.NO)
    }

    /** « Pouvez-vous recharger sur place ? »: yes, no or [DriverAnswer.Unknown]. [place] is the destination's name. */
    data class ChargeThere(val place: String?) : DriverQuestion {
        override val id = "charge-there"
        override val rank = 3
        override val choices = listOf(DriverChoice.YES, DriverChoice.NO, DriverChoice.DO_NOT_KNOW)
    }
}

/**
 * One button of a question. [answer] is what a tap answers; null for [ENTER_LEVEL], where the screen first asks for
 * the level then answers [DriverAnswer.Level]. [whileDriving] false: offered only when the car stands still.
 */
enum class DriverChoice(val answer: DriverAnswer?, val whileDriving: Boolean) {
    ADD_STOP(DriverAnswer.Yes, true),
    GO_ON(DriverAnswer.No, true),
    YES(DriverAnswer.Yes, true),
    NO(DriverAnswer.No, true),
    DO_NOT_KNOW(DriverAnswer.Unknown, true),
    ENTER_LEVEL(null, false),
}

sealed interface DriverAnswer {
    data object Yes : DriverAnswer

    data object No : DriverAnswer

    data object Unknown : DriverAnswer

    /** A battery level the driver gives. */
    data class Level(val percent: Double) : DriverAnswer
}

/**
 * The question waiting for the driver, one at a time, shared by every screen: answered on one, it leaves the others.
 * Main thread only.
 */
class DriverQuestionBoard {
    private class Waiting(val question: DriverQuestion, val onAnswer: (DriverAnswer) -> Unit)

    private val waiting = LinkedHashMap<String, Waiting>()
    private val listeners = LinkedHashSet<() -> Unit>()

    /** What to show now, or null. */
    val current: DriverQuestion? get() = waiting.values.minByOrNull { it.question.rank }?.question

    /** Asks [question], or refreshes it when the same one waits. */
    fun ask(question: DriverQuestion, onAnswer: (DriverAnswer) -> Unit) {
        val same = waiting[question.id]?.question == question
        waiting[question.id] = Waiting(question, onAnswer)
        if (!same) changed()
    }

    /** The driver answered the question [id]; false when it no longer waits (answered elsewhere, out of date). */
    fun answer(id: String, answer: DriverAnswer): Boolean {
        val asked = waiting.remove(id) ?: return false
        changed()
        asked.onAnswer(answer)
        return true
    }

    /** The question [id] makes no sense any more. */
    fun withdraw(id: String) {
        if (waiting.remove(id) != null) changed()
    }

    fun addListener(l: () -> Unit) {
        listeners += l
    }

    fun removeListener(l: () -> Unit) {
        listeners -= l
    }

    private fun changed() = listeners.toList().forEach { it() }
}

/** The app's board. */
object DriverQuestions {
    @JvmField
    val board = DriverQuestionBoard()
}
