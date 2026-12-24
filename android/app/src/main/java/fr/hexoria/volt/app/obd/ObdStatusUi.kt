package fr.hexoria.volt.app.obd

import android.content.Context
import androidx.annotation.StringRes
import app.organicmaps.R
import fr.hexoria.volt.ev.obd.ObdLinkState
import fr.hexoria.volt.ev.obd.ObdVehicleDataProvider

/** Plain-words state of the OBD2 adapter, shared by the vehicle screen, the indicator and the lab. */
object ObdStatusUi {
    @StringRes
    fun title(state: ObdLinkState): Int = when (state) {
        ObdLinkState.PAUSED -> R.string.volt_obd_link_paused
        ObdLinkState.CONNECTING -> R.string.volt_obd_link_connecting
        ObdLinkState.CONNECTED -> R.string.volt_obd_link_connected
        ObdLinkState.VEHICLE_SILENT -> R.string.volt_obd_link_vehicle_silent
        ObdLinkState.VEHICLE_ASLEEP -> R.string.volt_obd_link_vehicle_asleep
        ObdLinkState.RETRYING -> R.string.volt_obd_link_retrying
        ObdLinkState.ADAPTER_ASLEEP -> R.string.volt_obd_link_adapter_asleep
        ObdLinkState.BLUETOOTH_OFF -> R.string.volt_obd_link_bluetooth_off
        ObdLinkState.PERMISSION_MISSING -> R.string.volt_obd_link_permission
        ObdLinkState.NOT_PAIRED -> R.string.volt_obd_link_not_paired
        ObdLinkState.CONNECT_TIMEOUT -> R.string.volt_obd_link_timeout
        ObdLinkState.REFUSED -> R.string.volt_obd_link_refused
        ObdLinkState.ADAPTER_SILENT -> R.string.volt_obd_link_adapter_silent
    }

    /** What to do about [obd]'s state, or null when nothing is needed. */
    fun help(context: Context, obd: ObdVehicleDataProvider): String? {
        if (!obd.automatic && obd.dormancy != null) return context.getString(R.string.volt_obd_auto_off_summary)
        val state = obd.linkState
        if (state == ObdLinkState.RETRYING) {
            val inS = obd.nextAttemptAtMs?.let { ((it - System.currentTimeMillis()) / MS_PER_S).coerceAtLeast(0) }
            return inS?.let { context.getString(R.string.volt_obd_link_help_retrying, it.toInt()) }
        }
        return HELP[state]?.let(context::getString)
    }

    private val HELP = mapOf(
        ObdLinkState.VEHICLE_SILENT to R.string.volt_obd_link_help_vehicle_silent,
        ObdLinkState.VEHICLE_ASLEEP to R.string.volt_obd_link_help_vehicle_asleep,
        ObdLinkState.ADAPTER_ASLEEP to R.string.volt_obd_link_help_adapter_asleep,
        ObdLinkState.BLUETOOTH_OFF to R.string.volt_obd_link_help_bluetooth_off,
        ObdLinkState.PERMISSION_MISSING to R.string.volt_obd_link_help_permission,
        ObdLinkState.NOT_PAIRED to R.string.volt_obd_link_help_not_paired,
        ObdLinkState.CONNECT_TIMEOUT to R.string.volt_obd_link_help_timeout,
        ObdLinkState.REFUSED to R.string.volt_obd_link_help_refused,
        ObdLinkState.ADAPTER_SILENT to R.string.volt_obd_link_help_adapter_silent,
    )

    private const val MS_PER_S = 1_000L
}
