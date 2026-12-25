package fr.hexoria.volt.app

import android.widget.EditText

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
