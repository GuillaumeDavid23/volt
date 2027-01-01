package fr.hexoria.volt.phone

import fr.hexoria.volt.ev.VoltVehicle
import fr.hexoria.volt.ev.testers.ReportCategory
import fr.hexoria.volt.ev.testers.ReportMarker
import fr.hexoria.volt.ev.testers.ReportSource
import fr.hexoria.volt.ev.testers.SentReport
import fr.hexoria.volt.ev.testers.TesterReport
import kotlin.math.roundToInt

/** One value of a report, as it is shown before sending: [name] is its name on the server. */
class PhoneReportField internal constructor(val name: String, value: Any) {
    /** Null for a value that is not a yes or a no. */
    val flag: Boolean? = value as? Boolean
    val text: String = value.toString()
}

/** A moment, now or marked while driving, with what a report can say of it. It stays on the phone. */
class PhoneMoment internal constructor(internal val marker: ReportMarker, val isMarked: Boolean) {
    val timeMs: Long get() = marker.timeMs
    val hasPlace: Boolean get() = marker.place.isNotEmpty()

    /** Exactly what would leave with these two agreements. */
    fun fields(withContext: Boolean, withPlace: Boolean): List<PhoneReportField> =
        sent(withContext, withPlace).mapNotNull { (name, value) -> value?.let { PhoneReportField(name, it) } }

    internal fun sent(withContext: Boolean, withPlace: Boolean): Map<String, Any?> =
        (if (withContext) marker.context else emptyMap()) + if (withPlace) marker.place else emptyMap()
}

/** A report already received, and what became of it. */
class PhoneSentReport internal constructor(report: SentReport) {
    val id: String = report.id
    val timeMs: Long = report.timeMs
    val category: ReportCategory = report.category
    val comment: String = report.comment

    /** `new`, `confirmed`, `in_progress`, `fixed` or `closed`. */
    val status: String = report.status
    val answer: String? = report.answer?.ifEmpty { null }
    val fixedIn: Long? = report.fixedIn

    internal companion object {
        fun list(value: Any?) = SentReport.list(value).map(::PhoneSentReport)
    }
}

/** The moments marked while driving, kept to be described once stopped. */
internal class PhoneMoments(private val store: PhoneTesterStore, private val clock: () -> Long) {
    var all: List<ReportMarker>
        get() = ReportMarker.decode(store.read(NAME), clock())
        private set(v) = store.write(NAME, if (v.isEmpty()) null else ReportMarker.encode(v))

    fun add(marker: ReportMarker) {
        all = all + marker
    }

    fun forget(timeMs: Long) {
        all = all.filter { it.timeMs != timeMs }
    }

    fun clear() {
        all = emptyList()
    }

    private companion object {
        const val NAME = "markers"
    }
}

class PhoneSpot(val latitude: Double, val longitude: Double)

/** What only the app knows of the moment. [here] is recent: a position from before is not where the report is. */
class PhoneReportContext(
    val app: String,
    val system: String,
    val model: String,
    /** Null out of the guidance. */
    val remainingKm: Double?,
    val isCarPlay: Boolean,
    val here: PhoneSpot?,
)

/** The reports of a tester: ReportContext, VoltTesterMarks and VoltReportActivity of Android. Main thread only. */
class PhoneTesterReports internal constructor(
    private val phone: VoltPhone,
    private val testers: PhoneTesters,
    private val map: PhoneMap,
    private val clock: () -> Long,
) {
    val marked: List<PhoneMoment> get() = testers.moments.all.map { PhoneMoment(it, isMarked = true) }

    fun now(context: PhoneReportContext): PhoneMoment = PhoneMoment(
        ReportMarker(clock(), technical(context), place(context)),
        isMarked = false,
    )

    /** One tap while driving, nothing to read or type: the moment is described on arrival. */
    fun mark(context: PhoneReportContext) = testers.moments.add(now(context).marker)

    fun forget(moment: PhoneMoment) = testers.moments.forget(moment.timeMs)

    private fun technical(context: PhoneReportContext): Map<String, Any?> {
        val read = VoltVehicle.snapshot(nowMs = clock())
        val stops = map.points().count {
            it.kind == PhonePointKind.STOP && !it.passed && it.title.startsWith(PhoneCharging.MARK)
        }
        return linkedMapOf<String, Any?>(
            "app" to context.app,
            "ios" to context.system,
            "phone" to context.model,
            "navigating" to phone.isNavigating,
            "remaining_km" to context.remainingKm?.let { (it * TENTHS).roundToInt() / TENTHS },
            "stops_ahead" to stops.takeIf { phone.isNavigating },
            "recalculations" to phone.recalculations,
            "battery_pct" to read.battery?.socPercent?.roundToInt(),
            "battery_source" to read.source?.name?.lowercase(),
            "vehicle" to read.vehicle.id,
            "car_play" to context.isCarPlay,
        ).filterValues { it != null }
    }

    private fun place(context: PhoneReportContext): Map<String, Any?> {
        val to = if (phone.isNavigating) map.points().lastOrNull { it.kind == PhonePointKind.FINISH } else null
        return linkedMapOf<String, Any?>(
            "lat" to context.here?.latitude,
            "lon" to context.here?.longitude,
            "destination_lat" to to?.latitude,
            "destination_lon" to to?.longitude,
        ).filterValues { it != null }
    }

    /** To call only once its author agreed to send this very report. False when the phone cannot store it. */
    fun send(
        id: String,
        moment: PhoneMoment,
        category: ReportCategory,
        comment: String,
        withContext: Boolean,
        withPlace: Boolean,
        versionCode: Int,
        screenshotBase64: String?,
    ): Boolean {
        val report = TesterReport(
            id,
            moment.timeMs,
            category,
            if (moment.isMarked) ReportSource.MARKER else ReportSource.FORM,
            comment.trim(),
            moment.sent(withContext, withPlace),
            versionCode,
        )
        val queued = testers.queue(id, report.json(screenshotBase64))
        if (queued) forget(moment)
        return queued
    }

    private companion object {
        const val TENTHS = 10.0
    }
}
