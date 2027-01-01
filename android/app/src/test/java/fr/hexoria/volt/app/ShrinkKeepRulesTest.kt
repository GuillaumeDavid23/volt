package fr.hexoria.volt.app

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The search categories find their icon by name (`ic_` + key, CategoriesAdapter), which R8 cannot see: an icon
 * missing from keep.xml is shrunk out of the Google Play build only, and the app stops when it shows the categories.
 */
class ShrinkKeepRulesTest {
    private val res = File("src/main/res")

    private fun keptPatterns(): List<Regex> {
        val keep = Regex("tools:keep=\"([^\"]*)\"").find(File(res, "raw/keep.xml").readText())!!.groupValues[1]
        return keep.split(',').map { it.trim() }.filter { it.startsWith("@drawable/") }
            .map { Regex(it.removePrefix("@drawable/").replace("*", ".*")) }
    }

    @Test
    fun everyCategoryIconSurvivesTheShrinker() {
        val icons = res.listFiles { f -> f.isDirectory && f.name.startsWith("drawable") }!!
            .flatMap { it.listFiles()!!.map { f -> f.nameWithoutExtension } }
            .filter { it.contains("category_") }
            .toSet()
        assertTrue("no category icon found", "ic_volt_category_charging" in icons)
        val patterns = keptPatterns()
        for (icon in icons) {
            assertTrue("$icon is not kept by res/raw/keep.xml", patterns.any { it.matches(icon) })
        }
    }
}
