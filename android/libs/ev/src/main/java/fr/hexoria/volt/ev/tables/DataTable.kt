package fr.hexoria.volt.ev.tables

import fr.hexoria.volt.ev.IrvePack
import fr.hexoria.volt.ev.IrvePackChecks
import fr.hexoria.volt.ev.charge.ChargeAvailability
import fr.hexoria.volt.ev.charge.ChargeTariffPack
import fr.hexoria.volt.ev.charge.ChargerFood
import fr.hexoria.volt.ev.garage.VehicleCatalog
import fr.hexoria.volt.ev.toll.TollTariffFile
import java.io.InputStream

/**
 * The small national data files of the app (docs/volt/REMOTE_UPDATES.md): each ships in the APK as `volt/[asset]` and
 * can be replaced by a newer one from the server. [format] is the only layout of the file this app reads.
 */
enum class DataTable(val id: String, val asset: String?, val format: Long) {
    VEHICLES("vehicles", VehicleCatalog.FILE_NAME, VehicleCatalog.VERSION.toLong()),
    CHARGERS("chargers", "irve_stations.pack", 1),
    CHARGE_TARIFFS("charge-tariffs", "charge_tariffs.tsv", 1),
    CHARGE_POINTS("charge-points", "charge_points.tsv", 1),
    CHARGER_FOOD("charger-food", "charger_food.tsv", 1),
    TOLLS("tolls", TollTariffFile.FILE_NAME, TollTariffFile.VERSION.toLong()),

    /** [RemoteSettings]; nothing ships in the APK, whose own values are in the code. */
    SETTINGS("settings", null, RemoteSettings.SCHEMA),
    ;

    /** Rows this app reads in the file, as the screens will; throws or returns 0 when it cannot use it. */
    fun rows(input: InputStream): Int = when (this) {
        VEHICLES -> VehicleCatalog.parse(input.bufferedReader().readText()).entries.size

        CHARGERS -> IrvePack.readGzip(input).takeIf(IrvePackChecks::isUsable)?.stations?.size ?: 0

        CHARGE_TARIFFS -> ChargeTariffPack.parse(input.bufferedReader()).size

        CHARGE_POINTS -> ChargeAvailability.readPoints(input.bufferedReader()).size

        CHARGER_FOOD -> ChargerFood.parse(input.bufferedReader()).size

        TOLLS -> TollTariffFile.parse(input.bufferedReader().readText())?.stations?.size ?: 0

        SETTINGS -> {
            RemoteSettings.parse(input.bufferedReader().readText())
            1
        }
    }

    /** The date a file gives itself, near its beginning (yyyy-MM-dd); null when it has none. */
    fun dateOf(input: InputStream): String? {
        if (this == CHARGERS) return IrvePack.sourceDate(IrvePack.readHeaderGzip(input))
        val head = ByteArray(HEAD_BYTES)
        var read = 0
        while (read < head.size) {
            val n = input.read(head, read, head.size - read)
            if (n < 0) break
            read += n
        }
        return DATE.find(String(head, 0, read, Charsets.UTF_8))?.groupValues?.get(1)
    }

    companion object {
        private const val HEAD_BYTES = 512
        private val DATE = Regex("(?:\"generated\":\\s*\"|Généré le )(\\d{4}-\\d{2}-\\d{2})")

        fun of(id: String?): DataTable? = entries.firstOrNull { it.id == id }
    }
}
