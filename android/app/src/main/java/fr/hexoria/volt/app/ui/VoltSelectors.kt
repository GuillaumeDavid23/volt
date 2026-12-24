package fr.hexoria.volt.app.ui

import android.content.Context
import android.widget.ArrayAdapter
import app.organicmaps.R

/**
 * Alpha 4.5.1: one look for the drop-down selectors (Spinner) of the Volt screens and dialogs. The selected value
 * wraps instead of being cut at large font sizes, and the open list uses the dialog surface and text colours.
 */
object VoltSelectors {
    @JvmStatic
    fun <T> adapter(context: Context, items: List<T>): ArrayAdapter<T> =
        ArrayAdapter(context, R.layout.volt_a451_spinner_item, items).apply {
            setDropDownViewResource(R.layout.volt_a451_spinner_dropdown_item)
        }

    @JvmStatic
    fun <T> adapter(context: Context, items: Array<T>): ArrayAdapter<T> = adapter(context, items.toList())
}
