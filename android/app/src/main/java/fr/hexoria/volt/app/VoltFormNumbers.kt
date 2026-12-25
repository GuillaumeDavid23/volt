package fr.hexoria.volt.app

import android.widget.EditText
import app.organicmaps.R
import java.text.NumberFormat

/** Notes the text a form shows before the driver touches it, for [typedNumber]. */
internal fun EditText.rememberShown() {
    tag = text.toString()
}

/**
 * The positive number the driver typed; null when the field is empty, or still as the form showed it: a figure shown
 * rounded is not one the driver gave.
 */
internal fun EditText.typedNumber(): Double? = text.toString().takeIf { it != tag }
    ?.trim()?.replace(',', '.')?.toDoubleOrNull()?.takeIf { it > 0 }

/** False, with the figures accepted said on the field, when what the driver typed is no figure of a car. */
internal fun EditText.isPlausible(limits: ClosedFloatingPointRange<Double>): Boolean {
    val typed = text.toString().trim()
    if (typed.isEmpty() || text.toString() == tag) return true
    if (typedNumber()?.let { it in limits } == true) return true
    val format = NumberFormat.getNumberInstance()
    error =
        context.getString(
            R.string.volt_garage_implausible,
            format.format(limits.start),
            format.format(limits.endInclusive),
        )
    requestFocus()
    return false
}
