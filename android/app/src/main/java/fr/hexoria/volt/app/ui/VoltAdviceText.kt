package fr.hexoria.volt.app.ui

import android.content.Context
import app.organicmaps.R
import fr.hexoria.volt.app.VoltTripAdvice
import fr.hexoria.volt.app.VoltTripPrep
import fr.hexoria.volt.ev.ChargerNames
import fr.hexoria.volt.ev.trip.BackupCharger
import fr.hexoria.volt.ev.trip.PrepState
import fr.hexoria.volt.ev.trip.SlowerDrive
import kotlin.math.floor
import kotlin.math.roundToInt

/** The advice of the preparation in words ([fr.hexoria.volt.app.VoltTripAdvice]). */
internal object VoltAdviceText {
    /** « À 110 km/h au plus, une recharge de moins et 4 min gagnées (estimation) ». */
    fun slower(ctx: Context, advice: SlowerDrive): String {
        val speed = ctx.getString(R.string.volt_advice_kmh, advice.maxKmh)
        val saved = floor(advice.savedS / S_PER_MIN) * S_PER_MIN
        val n = advice.stopsAvoided
        val res = ctx.resources
        return if (saved < MIN_SAVED_S) {
            res.getQuantityString(R.plurals.volt_advice_slower_same, n, n, speed)
        } else {
            res.getQuantityString(R.plurals.volt_advice_slower, n, n, speed, VoltTripSheetView.duration(ctx, saved))
        }
    }

    /** « Secours : IONITY …, 12 km après · arrivée 14 % ». */
    fun backup(ctx: Context, backup: BackupCharger): String {
        val name = ChargerNames.readable(backup.station.station) ?: ctx.getString(R.string.volt_charger_generic_name)
        return ctx.getString(
            R.string.volt_advice_backup,
            name,
            ctx.getString(R.string.volt_assist_km, backup.kmAfter.roundToInt().coerceAtLeast(1).toString()),
            backup.arrivalPercent.roundToInt(),
        )
    }

    /** The backup of a stop of the trip in preparation, or that it has none; null while it is not known. */
    fun backupOf(ctx: Context, stationId: String): String? {
        val advice = VoltTripAdvice.of(VoltTripPrep.state() as? PrepState.Ready) ?: return null
        return advice.backups[stationId]?.let { backup(ctx, it) }
            ?: ctx.getString(R.string.volt_advice_no_backup).takeIf { stationId in advice.alone }
    }

    private const val S_PER_MIN = 60.0

    /** Under this the two trips take the same time, as far as an estimate can tell. */
    private const val MIN_SAVED_S = 3 * S_PER_MIN
}
