package fr.hexoria.volt.app.testers

import android.content.res.ColorStateList
import android.view.View
import android.widget.ImageView
import app.organicmaps.R

/** A row that erases something is told apart from the others before it is read. */
internal fun erasing(row: View) = row.findViewById<ImageView>(android.R.id.icon).run {
    setImageResource(R.drawable.ic_volt_p2ui_close)
    imageTintList = ColorStateList.valueOf(context.getColor(R.color.volt_danger))
}
