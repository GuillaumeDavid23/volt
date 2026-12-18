package fr.hexoria.volt.app.ui

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.text.Editable
import android.text.TextWatcher
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.TextView
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import app.organicmaps.R
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.bottomsheet.BottomSheetDialog
import fr.hexoria.volt.app.VoltCatalog
import fr.hexoria.volt.app.VoltGarage
import fr.hexoria.volt.app.VoltGarageFragment
import fr.hexoria.volt.ev.garage.CatalogChoice
import fr.hexoria.volt.ev.garage.Garage
import fr.hexoria.volt.ev.garage.GarageVehicle
import fr.hexoria.volt.ev.garage.VehicleCatalog
import java.text.NumberFormat
import java.util.concurrent.Executors

/**
 * « Add a vehicle »: a single search field over VoltNav's profiles and the open catalogue (make, model, year in any
 * order, "e208" finds "e-208"), then the manual form when the car is not listed. Two gestures for a listed car.
 */
object VoltVehiclePicker {
    private val io = Executors.newSingleThreadExecutor()

    /**
     * Shows the picker. [onPicked] receives a builder for the new garage vehicle (it needs the garage to choose a free
     * id); [onManual] opens the manual form.
     */
    @JvmStatic
    fun show(context: Context, onPicked: ((Garage) -> GarageVehicle) -> Unit, onManual: () -> Unit) {
        val dialog = BottomSheetDialog(context)
        val view = LayoutInflater.from(context).inflate(R.layout.volt_vehicle_picker, null)
        dialog.setContentView(view)
        dialog.setOnShowListener {
            dialog.findViewById<View>(com.google.android.material.R.id.design_bottom_sheet)?.let {
                it.layoutParams.height = ViewGroup.LayoutParams.MATCH_PARENT
                it.requestLayout()
            }
            dialog.behavior.state = BottomSheetBehavior.STATE_EXPANDED
            dialog.behavior.skipCollapsed = true
        }
        val query = view.findViewById<EditText>(R.id.volt_picker_query)
        val status = view.findViewById<TextView>(R.id.volt_picker_status)
        val results = view.findViewById<RecyclerView>(R.id.volt_picker_results)
        val adapter = ChoiceAdapter { choice ->
            dialog.dismiss()
            onPicked { garage -> build(choice, garage) }
        }
        results.layoutManager = LinearLayoutManager(context)
        results.adapter = adapter
        view.findViewById<View>(R.id.volt_picker_manual).setOnClickListener {
            dialog.dismiss()
            onManual()
        }
        status.setText(R.string.volt_picker_loading)
        dialog.show()

        val main = Handler(Looper.getMainLooper())
        val app = context.applicationContext
        io.execute {
            val catalog = VoltCatalog.get(app)
            main.post {
                if (!dialog.isShowing) return@post
                view.findViewById<TextView>(R.id.volt_picker_attribution).text =
                    context.getString(R.string.volt_picker_sources, catalog.attributions.joinToString(" ; "))
                fun refresh() {
                    val hits = catalog.search(query.text.toString())
                    adapter.submit(hits)
                    status.text = when {
                        query.text.isBlank() -> context.getString(R.string.volt_picker_suggestions)
                        hits.isEmpty() -> context.getString(R.string.volt_picker_none)
                        else -> null
                    }
                    status.visibility = if (status.text.isNullOrEmpty()) View.GONE else View.VISIBLE
                }
                query.addTextChangedListener(object : TextWatcher {
                    override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit

                    override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit

                    override fun afterTextChanged(s: Editable?) = refresh()
                })
                refresh()
            }
        }
    }

    private fun build(choice: CatalogChoice, garage: Garage): GarageVehicle = when (choice) {
        is CatalogChoice.Curated -> GarageVehicle.fromProfile(
            choice.profile,
            VoltGarage.newId(garage, choice.profile.id),
        )

        is CatalogChoice.Open -> {
            val e = choice.entry
            val base = VehicleCatalog.normalize("${e.make} ${e.model} ${e.year ?: ""}").replace(' ', '-')
            VehicleCatalog.toVehicle(e, VoltGarage.newId(garage, base.ifEmpty { "vehicle" }))
        }
    }

    /**
     * « Électrique · 46 kWh utiles · recharge rapide 100 kW » or « Essence · CLIO (91ch) · 6,4 l/100 km ». The
     * capacity is said usable: a variant name often carries the gross one (Megane « 40 kWh » · 38 kWh utiles).
     */
    @JvmStatic
    fun detail(context: Context, choice: CatalogChoice): String {
        val n = NumberFormat.getNumberInstance().apply { maximumFractionDigits = 1 }
        val parts = mutableListOf<String>()
        when (choice) {
            is CatalogChoice.Curated -> {
                parts += context.getString(R.string.volt_garage_kind_electric)
                parts += context.getString(R.string.volt_picker_kwh, n.format(choice.profile.usableCapacityKwh))
                parts += context.getString(R.string.volt_picker_detailed)
            }

            is CatalogChoice.Open -> {
                val e = choice.entry
                parts += context.getString(VoltGarageFragment.kindLabel(e.powertrain))
                e.variant?.let { parts += it }
                e.usableKwh?.let { parts += context.getString(R.string.volt_picker_kwh, n.format(it)) }
                e.maxDcKw?.let { parts += context.getString(R.string.volt_picker_dc, n.format(it)) }
                e.liters100km?.let { parts += context.getString(R.string.volt_picker_liters, n.format(it)) }
            }
        }
        return parts.joinToString(" · ")
    }

    private class ChoiceAdapter(private val onClick: (CatalogChoice) -> Unit) :
        RecyclerView.Adapter<ChoiceAdapter.Holder>() {
        private var items: List<CatalogChoice> = emptyList()

        class Holder(view: View) : RecyclerView.ViewHolder(view) {
            val title: TextView = view.findViewById(R.id.volt_picker_title)
            val detail: TextView = view.findViewById(R.id.volt_picker_detail)
        }

        fun submit(list: List<CatalogChoice>) {
            items = list
            @Suppress("NotifyDataSetChanged") // the whole list changes at each keystroke
            notifyDataSetChanged()
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder =
            Holder(LayoutInflater.from(parent.context).inflate(R.layout.volt_vehicle_picker_item, parent, false))

        override fun getItemCount(): Int = items.size

        override fun onBindViewHolder(holder: Holder, position: Int) {
            val choice = items[position]
            holder.title.text = choice.title
            holder.detail.text = detail(holder.itemView.context, choice)
            holder.itemView.setOnClickListener { onClick(choice) }
        }
    }
}
