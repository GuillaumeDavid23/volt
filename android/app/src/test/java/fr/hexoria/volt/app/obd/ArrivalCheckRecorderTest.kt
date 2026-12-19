package fr.hexoria.volt.app.obd

import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import fr.hexoria.volt.app.VoltAppStartTest
import fr.hexoria.volt.ev.DataOrigin
import fr.hexoria.volt.ev.TelemetrySource
import fr.hexoria.volt.ev.energy.ArrivalCheck
import fr.hexoria.volt.ev.energy.ArrivalMeasure
import fr.hexoria.volt.ev.energy.DepartureForecast
import fr.hexoria.volt.ev.energy.LevelReading
import fr.hexoria.volt.ev.energy.PredictionBasis
import java.io.File
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** The departure/arrival file of the energy lab: kept across restarts, typed level, deletion, lab text. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = VoltAppStartTest.NoCoreApplication::class)
class ArrivalCheckRecorderTest {
    private val app get() = RuntimeEnvironment.getApplication()
    private val file get() = File(app.filesDir, "volt/arrival_checks.jsonl")

    private fun check(id: String, arrival: LevelReading?, arrivedAt: Long = System.currentTimeMillis()) = ArrivalCheck(
        DepartureForecast(
            tripId = id,
            startedAtMs = arrivedAt - 3_600_000L,
            capturedAtMs = arrivedAt - 3_590_000L,
            destination = "Hesdin",
            distanceKm = 52.0,
            departure = LevelReading(80.0, DataOrigin.MEASURED, TelemetrySource.OBD2, arrivedAt - 3_600_000L),
            centralPercent = 40.0,
            prudentPercent = 36.0,
            plannedStops = 0,
            basis = PredictionBasis.DIRECT,
            engineVersion = "energy-2.0",
            vehicleId = "peugeot-e208-2020",
            outsideTempC = null,
            outsideSource = null,
        ),
        arrivedAt,
        arrival,
    )

    @Before
    fun clean() {
        file.delete()
        ArrivalCheckRecorder.useContextForTests(app)
    }

    @After
    fun release() {
        ArrivalCheckRecorder.useContextForTests(null)
    }

    @Test
    fun recordsSurviveARestartAndCanBeDeleted() {
        val now = System.currentTimeMillis()
        val measured = check("a", LevelReading(37.0, DataOrigin.MEASURED, TelemetrySource.OBD2, now))
        ArrivalCheckRecorder.save(listOf(measured))
        ArrivalCheckRecorder.flushForTests()
        ArrivalCheckRecorder.useContextForTests(app) // drops the memory copy
        assertEquals(listOf(measured), ArrivalCheckRecorder.checks())

        ArrivalCheckRecorder.clear()
        ArrivalCheckRecorder.flushForTests()
        assertFalse(file.exists())
        assertTrue(ArrivalCheckRecorder.checks().isEmpty())
    }

    @Test
    fun typedArrivalLevelReplacesAnEstimate() {
        val now = System.currentTimeMillis()
        val estimated = check("a", LevelReading(37.0, DataOrigin.ESTIMATED, TelemetrySource.ESTIMATE, now))
        ArrivalCheckRecorder.save(listOf(estimated))
        assertTrue(ArrivalCheckRecorder.typeArrivalLevel(estimated, 39.0))
        val kept = ArrivalCheckRecorder.checks().single()
        assertEquals(ArrivalMeasure.MANUAL_AT_ARRIVAL, kept.measure)
        assertEquals(-1.0, kept.errorPoints!!, 1e-9)
        // Already known now: a second entry is refused.
        assertFalse(ArrivalCheckRecorder.typeArrivalLevel(kept, 50.0))
        ArrivalCheckRecorder.flushForTests()
    }

    @Test
    fun labShowsEmptyStateThenNeverAnErrorForAnEstimate() {
        val content = LinearLayout(app)
        val section = ArrivalCheckSection(app, content, { res -> TextView(app).apply { setText(res) } })
        section.render()
        val all = (0 until content.childCount).map { content.getChildAt(it) }
        val body = all.filterIsInstance<TextView>()[2]
        assertTrue(body.text.contains("No trip recorded yet"))

        val now = System.currentTimeMillis()
        ArrivalCheckRecorder.save(
            listOf(check("a", LevelReading(37.0, DataOrigin.ESTIMATED, TelemetrySource.ESTIMATE, now))),
        )
        section.render()
        val text = body.text.toString()
        assertTrue(text, text.contains("estimated, not a measure"))
        assertTrue(text, text.contains("no measured error"))
        assertFalse(text, text.contains("error -"))
        assertTrue(text, text.contains("none with a measured arrival level"))
        // The typed level is offered within the window after an estimated arrival.
        assertEquals(View.VISIBLE, all[3].visibility)
        ArrivalCheckRecorder.flushForTests()
    }
}
