package fr.hexoria.volt.ev.ask

import fr.hexoria.volt.ev.charge.ChargeNeed
import fr.hexoria.volt.ev.charge.ChargeProposal
import fr.hexoria.volt.ev.charge.ChargeSwap
import fr.hexoria.volt.ev.charge.SpareCharge
import fr.hexoria.volt.ev.refuel.FuelNeed
import fr.hexoria.volt.ev.refuel.FuelProposal
import fr.hexoria.volt.ev.smart.LiveRoute
import fr.hexoria.volt.ev.trip.MealPause

/**
 * One simple question VoltNav asks the driver, with the answers it takes. The logic decides when to ask and what an
 * answer does; the phone, Android Auto (and CarPlay) only show it and send the answer back ([DriverQuestionBoard]).
 */
sealed interface DriverQuestion {
    /** Stable while the same thing is asked: a new version of the figures keeps the id. */
    val id: String

    /** Lower first when several wait; 0 only when the car may not arrive. */
    val rank: Int

    /** The car may not arrive: never shown like a mere advice. */
    val critical: Boolean get() = rank == 0

    /** The buttons, the main one first. */
    val choices: List<DriverChoice>

    /** Takes a look at the dashboard and a level to type: it waits for the car to stand still, on every screen. */
    val needsStop: Boolean get() = choices.any { !it.whileDriving }

    /** « Ajouter l'arrêt | Continuer »: [DriverAnswer.Yes] adds the stop, [DriverAnswer.No] goes on without. */
    data class AddCharge(val proposal: ChargeProposal) : DriverQuestion {
        override val id = "add-charge"
        override val rank = if (proposal.need == ChargeNeed.BREAKDOWN) 0 else 2
        override val choices =
            listOfNotNull(DriverChoice.ADD_STOP.takeIf { proposal.first != null }, DriverChoice.GO_ON)
    }

    /** « Retirer l'arrêt | Garder »: the next charge is no longer needed. The trip goes well either way. */
    data class DropCharge(val spare: SpareCharge) : DriverQuestion {
        override val id = "drop-charge"
        override val rank = 3
        override val choices = listOf(DriverChoice.REMOVE_STOP, DriverChoice.KEEP_STOP)
    }

    /** « Remplacer | Garder »: the next charger is reported out of service, and another one can take its place. */
    data class ReplaceCharge(val swap: ChargeSwap) : DriverQuestion {
        override val id = "replace-charge"
        override val rank = 1
        override val choices = listOf(DriverChoice.REPLACE_STOP, DriverChoice.KEEP_STOP)
    }

    /** [AddCharge] for a fuel station. An economy is never critical, whatever the price. */
    data class AddFuel(val proposal: FuelProposal) : DriverQuestion {
        override val id = "add-fuel"
        override val rank = if (proposal.need == FuelNeed.BREAKDOWN) 0 else 2
        override val choices =
            listOfNotNull(DriverChoice.ADD_STOP.takeIf { proposal.choice != null }, DriverChoice.GO_ON)
    }

    /** « Avez-vous fait le plein ? », once past a fuel stop: nothing else tells what is in the tank now. */
    data object FuelFilled : DriverQuestion {
        override val id = "fuel-filled"
        override val rank = 1
        override val choices = listOf(DriverChoice.YES, DriverChoice.NO)
    }

    /** « Votre batterie est-elle toujours à 58 % ? »: [DriverAnswer.Yes], or the right [DriverAnswer.Level]. */
    data class ConfirmLevel(val percent: Int) : DriverQuestion {
        override val id = "confirm-level"
        override val rank = 1
        override val choices = listOf(DriverChoice.YES, DriverChoice.ENTER_LEVEL)
    }

    /**
     * « Batterie : environ 54 % ? » on a long road ([fr.hexoria.volt.ev.trip.RoadLevelCheck]): [DriverAnswer.Yes], or
     * one tap for the points to add or take off. Nothing to type, so it is asked on the move.
     */
    data class CheckLevel(val percent: Int) : DriverQuestion {
        override val id = "check-level"
        override val rank = 4
        override val choices = listOf(DriverChoice.YES, DriverChoice.CORRECT)

        /** What [DriverChoice.CORRECT] offers, shown at once where there is room for it. */
        val corrections =
            listOf(DriverChoice.LESS_5, DriverChoice.LESS_2, DriverChoice.MORE_2, DriverChoice.MORE_5)

        /** The same as tiles, that go by three. */
        val tiles = listOf(DriverChoice.LESS_10) + corrections + DriverChoice.MORE_10

        /** The level the driver gives with [answer], null when it is no answer to this question. */
        fun levelOf(answer: DriverAnswer): Double? = when (answer) {
            is DriverAnswer.Yes -> percent.toDouble()
            is DriverAnswer.Correct -> (percent + answer.points).coerceIn(0, 100).toDouble()
            else -> null
        }
    }

    /** After a probable charge, no measure: [DriverAnswer.Level], or [DriverAnswer.No] (not charged). */
    data class LevelAfterCharge(val beforePercent: Int) : DriverQuestion {
        override val id = "level-after-charge"
        override val rank = 1
        override val choices = listOf(DriverChoice.ENTER_LEVEL, DriverChoice.NO)
    }

    /** « S'arrêter manger à … ? » : add it, see [another] place, or go on without. */
    data class MealStop(val pause: MealPause, val another: Boolean) : DriverQuestion {
        override val id = "meal-stop"
        override val rank = 3
        override val choices =
            listOfNotNull(DriverChoice.ADD_STOP, DriverChoice.ANOTHER.takeIf { another }, DriverChoice.NO)
    }

    /** « Pouvez-vous recharger sur place ? »: yes, no or [DriverAnswer.Unknown]. [place] is the destination's name. */
    data class ChargeThere(val place: String?) : DriverQuestion {
        override val id = "charge-there"
        override val rank = 3
        override val choices = listOf(DriverChoice.YES, DriverChoice.NO, DriverChoice.DO_NOT_KNOW)
    }

    /** « Changer | Garder »: another route of the trip became better on the way. The trip goes well either way. */
    data class OtherRoute(val route: LiveRoute) : DriverQuestion {
        override val id = "other-route"
        override val rank = 4
        override val choices = listOf(DriverChoice.CHANGE_ROUTE, DriverChoice.KEEP_ROUTE)
    }

    /** « Faut-il prévoir le retour ? », asked for a town, where « sur place » is nowhere in particular. */
    data class WayBack(val place: String?) : DriverQuestion {
        override val id = "way-back"
        override val rank = 3
        override val choices = listOf(DriverChoice.YES, DriverChoice.NO)
    }
}

/**
 * One button of a question. [answer] is what a tap answers; null for [ENTER_LEVEL], where the screen first asks for
 * the level then answers [DriverAnswer.Level], and for [CORRECT], where it first shows the corrections to choose from
 * ([DriverQuestion.CheckLevel.corrections]). [whileDriving] false: offered only when the car stands still.
 */
enum class DriverChoice(val answer: DriverAnswer?, val whileDriving: Boolean) {
    ADD_STOP(DriverAnswer.Yes, true),
    GO_ON(DriverAnswer.No, true),
    REMOVE_STOP(DriverAnswer.Yes, true),
    REPLACE_STOP(DriverAnswer.Yes, true),
    KEEP_STOP(DriverAnswer.No, true),
    CHANGE_ROUTE(DriverAnswer.Yes, true),
    KEEP_ROUTE(DriverAnswer.No, true),
    YES(DriverAnswer.Yes, true),
    NO(DriverAnswer.No, true),
    ANOTHER(DriverAnswer.Another, true),
    DO_NOT_KNOW(DriverAnswer.Unknown, true),
    ENTER_LEVEL(null, false),
    CORRECT(null, true),
    LESS_10(DriverAnswer.Correct(-10), true),
    LESS_5(DriverAnswer.Correct(-5), true),
    LESS_2(DriverAnswer.Correct(-2), true),
    MORE_2(DriverAnswer.Correct(2), true),
    MORE_5(DriverAnswer.Correct(5), true),
    MORE_10(DriverAnswer.Correct(10), true),
}

sealed interface DriverAnswer {
    data object Yes : DriverAnswer

    data object No : DriverAnswer

    data object Unknown : DriverAnswer

    /** Something else of the same kind. */
    data object Another : DriverAnswer

    /** The level shown is wrong by [points]. */
    data class Correct(val points: Int) : DriverAnswer

    /** A battery level the driver gives. */
    data class Level(val percent: Double) : DriverAnswer
}

/**
 * Told on every screen, nothing to answer: what becomes of a stop the driver accepted, a way back in doubt, the next
 * charging stop reported out of service.
 */
enum class DriverNotice {
    ADDING_STOP,
    STOP_ADDED,
    STOP_REPLACED,
    STOPS_CHANGED,
    STOPS_NOT_CHANGED,
    STOP_NOT_ADDED,
    STOP_PARTLY_ADDED,
    RETURN_TO_CHECK,
    CHARGER_OUT,
    ROUTE_TO_CHECK,
    CHANGING_ROUTE,
    ROUTE_NOT_CHANGED,
}

/**
 * The question waiting for the driver, one at a time, shared by every screen: answered on one, it leaves the others.
 * Main thread only.
 */
class DriverQuestionBoard {
    private class Waiting(val question: DriverQuestion, val onAnswer: (DriverAnswer) -> Unit)

    private val waiting = LinkedHashMap<String, Waiting>()
    private val answers = HashMap<String, Int>()
    private var opened: String? = null
    private val listeners = LinkedHashSet<() -> Unit>()
    private val noticeListeners = LinkedHashSet<(DriverNotice) -> Unit>()

    /** The car stands still, not only at a red light: [DriverQuestion.needsStop] questions wait for it. */
    var standing = true
        set(value) {
            val before = current
            field = value
            if (current != before) changed()
        }

    /** What to show now, or null. */
    val current: DriverQuestion?
        get() = waiting.values.map { it.question }.filter { standing || !it.needsStop }.minByOrNull { it.rank }

    /** Asks [question], or refreshes it when the same one waits. */
    fun ask(question: DriverQuestion, onAnswer: (DriverAnswer) -> Unit) {
        val same = waiting[question.id]?.question == question
        waiting[question.id] = Waiting(question, onAnswer)
        if (!same) changed()
    }

    /** The driver answered the question [id]; false when it no longer waits (answered elsewhere, out of date). */
    fun answer(id: String, answer: DriverAnswer): Boolean {
        val asked = waiting.remove(id) ?: return false
        if (opened == id) opened = null
        answers[id] = answers(id) + 1
        changed()
        asked.onAnswer(answer)
        return true
    }

    /** The driver opened the choices of the question [id] ([DriverChoice.CORRECT]): leave the time to pick one. */
    fun open(id: String) {
        if (id in waiting) opened = id
    }

    fun isOpen(id: String): Boolean = opened == id

    /** How many times the driver answered the question [id]: asked again after that, it is a new one. */
    fun answers(id: String): Int = answers[id] ?: 0

    fun tell(notice: DriverNotice) = noticeListeners.toList().forEach { it(notice) }

    /** The question [id] makes no sense any more. */
    fun withdraw(id: String) {
        if (opened == id) opened = null
        if (waiting.remove(id) != null) changed()
    }

    fun addListener(l: () -> Unit) {
        listeners += l
    }

    fun removeListener(l: () -> Unit) {
        listeners -= l
    }

    fun addNoticeListener(l: (DriverNotice) -> Unit) {
        noticeListeners += l
    }

    fun removeNoticeListener(l: (DriverNotice) -> Unit) {
        noticeListeners -= l
    }

    private fun changed() = listeners.toList().forEach { it() }
}

/** The app's board. */
object DriverQuestions {
    @JvmField
    val board = DriverQuestionBoard()

    /** One for every car screen: a car that connects again does not start over. */
    @JvmField
    val alert = QuestionAlert(board) { System.nanoTime() / NANOS_PER_MS }

    private const val NANOS_PER_MS = 1_000_000
}
