package fr.hexoria.volt.app

import fr.hexoria.volt.ev.PackedAsset
import fr.hexoria.volt.ev.charge.ChargeTariffPack
import fr.hexoria.volt.ev.charge.ChargerFood
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * The gzipped data assets as the build really merges them (AGP gunzips `.gz` assets): candidate 2 looked for
 * `volt/charge_tariffs.tsv.gz`, which the APK never held, and fell back to default charging prices.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = VoltAppStartTest.NoCoreApplication::class)
class VoltPackedAssetsTest {
    private val assets get() = RuntimeEnvironment.getApplication().assets

    @Test
    fun chargingTariffsLoadFromTheMergedAssets() {
        val pack = PackedAsset.reader("volt/charge_tariffs.tsv", assets::open).use { ChargeTariffPack.parse(it) }
        assertTrue("${pack.size}", pack.size > 1000)
    }

    @Test
    fun placesToEatLoadFromTheMergedAssets() {
        val food = PackedAsset.reader("volt/charger_food.tsv", assets::open).use { ChargerFood.parse(it) }
        assertTrue("${food.size}", food.size > 5000)
    }

    @Test
    fun chargePointsLoadFromTheMergedAssets() {
        val lines = PackedAsset.reader("volt/charge_points.tsv", assets::open).useLines { l ->
            l.count { it.contains('\t') }
        }
        assertTrue("$lines", lines > 1000)
    }
}
