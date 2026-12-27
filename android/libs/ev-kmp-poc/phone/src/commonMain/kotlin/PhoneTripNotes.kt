package fr.hexoria.volt.phone

import fr.hexoria.volt.ev.feedback.TripFeedback
import fr.hexoria.volt.ev.feedback.TripFeedbackFile
import fr.hexoria.volt.ev.feedback.TripPromptPolicy
import fr.hexoria.volt.ev.feedback.TripRating
import fr.hexoria.volt.ev.feedback.TripTopic
import fr.hexoria.volt.ev.testers.ReportCategory
import fr.hexoria.volt.ev.testers.ReportSource
import fr.hexoria.volt.ev.testers.TesterReport
import java.io.File
import kotlin.math.roundToInt

/** A guided trip that has just ended, to ask about. */
class PhoneEndedTrip(
    internal val id: String?,
    internal val endMs: Long,
    val minutes: Int,
    /** Null when the route told no length. */
    val km: Double?,
    /** Changes of the route. */
    internal val recalculations: Int,
    /** The moments a tester marked on the way. */
    val marks: Int,
)

/** What the driver said of a trip. */
class PhoneTripNote internal constructor(note: TripFeedback) {
    val timeMs: Long = note.timeMs
    val minutes: Int = note.durationMin
    val km: Double? = note.distanceKm
    val vehicle: String? = note.vehicle
    val rating: TripRating = note.rating
    val topics: List<TripTopic> = note.topics.toList()
    val comment: String = note.comment
    val charges: Int = note.chargeStops
}

/**
 * « Comment s'est passé votre trajet ? »: VoltTripFeedback of Android over the same rules and the same file. The notes
 * stay on the phone; a tester may also send one, each time by their own choice. Main thread only.
 */
class PhoneTripNotes internal constructor(
    private val phone: VoltPhone,
    private val testers: PhoneTesters,
    folder: String,
    private val clock: () -> Long,
) {
    private class Guided(val startMs: Long, val tripId: String?, val km: Double?) {
        var recalculations = 0
    }

    private val notes = File(folder, TripFeedbackFile.FILE_NAME)
    private val stateFile = File(folder, "volt_trip_notes.txt")
    private val chargesFile = File(folder, "volt_trip_charges.txt")
    private var guided: Guided? = null

    private var state: TripPromptPolicy.State
    private var isAsking: Boolean

    init {
        val f = read(stateFile).split(SEP)
        isAsking = f[0] != OFF
        state = TripPromptPolicy.State(f.getOrNull(1)?.toLongOrNull() ?: 0L, f.getOrNull(2)?.toIntOrNull() ?: 0)
    }

    /** The trip to ask about, until it is answered or put aside. */
    var pending: PhoneEndedTrip? = null
        private set

    /** « Demander après chaque trajet guidé ». */
    var asks: Boolean
        get() = isAsking
        set(value) {
            isAsking = value
            if (!value) pending = null
            save()
        }

    /** Newest first. */
    val all: List<PhoneTripNote>
        get() = TripFeedbackFile.parseAll(read(notes)).sortedByDescending { it.timeMs }.map(::PhoneTripNote)

    fun clear() {
        notes.delete()
    }

    internal fun started(tripId: String?, km: Double?) {
        pending = null
        guided = Guided(clock(), tripId, km)
    }

    internal fun recalculated() {
        guided?.let { it.recalculations++ }
    }

    internal val recalculations: Int? get() = guided?.recalculations

    internal fun stopped() {
        val trip = guided ?: return
        guided = null
        val now = clock()
        val marks = if (testers.isTester) testers.moments.all.count { it.timeMs >= trip.startMs } else 0
        val lasted = now - trip.startMs
        if (!asks || !TripPromptPolicy.shouldAsk(state, now, lasted, trip.recalculations, marks)) return
        pending = PhoneEndedTrip(trip.tripId, now, (lasted / MS_PER_MIN).toInt(), trip.km, trip.recalculations, marks)
    }

    /** A charge started at [startMs] is over: it counts once for its trip, those of other trips are dropped. */
    internal fun charged(startMs: Long, tripId: String?) {
        val trip = tripId ?: return
        val others = charges().filter { it != "$startMs" to trip && it.second == trip }
        chargesFile.writeText((others + ("$startMs" to trip)).joinToString("\n") { "${it.first}$SEP${it.second}" })
    }

    private fun charges(): List<Pair<String, String>> = read(chargesFile).lines().filter { SEP in it }
        .map { it.substringBefore(SEP) to it.substringAfter(SEP) }

    /** The note of [trip], kept on this phone. */
    fun save(trip: PhoneEndedTrip, rating: TripRating, topics: List<TripTopic>, comment: String) {
        val note = TripFeedback(
            trip.endMs,
            trip.minutes,
            trip.km,
            phone.selected?.name,
            rating,
            topics.toSet(),
            comment.trim(),
            charges().count { it.second == trip.id },
        )
        notes.appendText(TripFeedbackFile.line(note) + "\n")
        close(answered = true)
    }

    /**
     * The same answer for the editor of the app, to call only once the tester agreed to send this one. [words]: the
     * topics and the comment as the driver reads them. No place. False when the phone cannot store it.
     */
    fun send(id: String, trip: PhoneEndedTrip, rating: TripRating, words: String, versionCode: Int): Boolean {
        val context = linkedMapOf<String, Any?>(
            "rating" to rating.name.lowercase(),
            "trip_min" to trip.minutes,
            "recalculations" to trip.recalculations,
            "trip_km" to trip.km?.roundToInt(),
        ).filterValues { it != null }
        val report = TesterReport(id, trip.endMs, ReportCategory.OTHER, ReportSource.TRIP, words, context, versionCode)
        return testers.queue(id, report.json(null))
    }

    /** « Pas maintenant », or the sheet closed: asked less and less. */
    fun skip() = close(answered = false)

    private fun close(answered: Boolean) {
        if (pending == null) return
        pending = null
        state = TripPromptPolicy.asked(state, clock(), answered)
        save()
    }

    private fun save() =
        stateFile.writeText(listOf(if (isAsking) ON else OFF, state.lastAskedMs, state.ignored).joinToString(SEP))

    private fun read(file: File) = file.takeIf { it.isFile }?.readText().orEmpty()

    private companion object {
        const val SEP = ";"
        const val ON = "on"
        const val OFF = "off"
        const val MS_PER_MIN = 60_000L
    }
}
