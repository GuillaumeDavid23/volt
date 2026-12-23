package fr.hexoria.volt.app.ui

import android.view.LayoutInflater
import android.view.ViewGroup
import android.widget.LinearLayout
import androidx.appcompat.app.AppCompatActivity
import app.organicmaps.R

/** The real layouts of the planning sheet's content, in the order of the opened sheet. */
object VoltPlanningPanel {
    fun inflate(a: AppCompatActivity): ViewGroup {
        val inflater = LayoutInflater.from(a)
        val column = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL }
        inflater.inflate(R.layout.volt_trip_compact, column)
        inflater.inflate(R.layout.altitude_chart_panel, column)
        return column
    }
}
