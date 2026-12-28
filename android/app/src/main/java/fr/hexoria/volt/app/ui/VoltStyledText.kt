package fr.hexoria.volt.app.ui

import android.content.Context
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.TextAppearanceSpan
import app.organicmaps.R

/** Gives the texts of a dialog a reading order: what matters strong, the rest quieter, the same words. */
internal object VoltStyledText {
    /** Groups of lines: strong without a title, quieter under a title (an empty one is not written). */
    fun sections(ctx: Context, groups: List<Pair<String?, List<String>>>): CharSequence =
        SpannableStringBuilder().apply {
            for ((title, lines) in groups.filter { it.second.isNotEmpty() }) {
                if (isNotEmpty()) append("\n\n")
                if (title == null) {
                    append(ctx, lines.joinToString("\n"), R.style.Volt_TextAppearance_Strong)
                } else {
                    if (title.isNotEmpty()) append(ctx, title + "\n", R.style.Volt_TextAppearance_Tag)
                    append(ctx, lines.joinToString("\n"), R.style.Volt_TextAppearance_Body_Secondary)
                }
            }
        }

    /** A figure never parts from its sign or unit at the end of a line. */
    fun unbroken(text: String): String =
        UNITS.fold(text) { t, unit -> t.replace(" $unit", "\u00A0$unit") }.replace("≈ ", "≈\u00A0")

    private fun SpannableStringBuilder.append(ctx: Context, text: String, style: Int) =
        append(unbroken(text), TextAppearanceSpan(ctx, style), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)

    private val UNITS = listOf("%", "€", "kW", "km")
}
