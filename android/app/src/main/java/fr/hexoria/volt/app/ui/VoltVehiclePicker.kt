package fr.hexoria.volt.app.ui

import android.app.Activity
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.text.Editable
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.TextUtils
import android.text.TextWatcher
import android.text.method.LinkMovementMethod
import android.text.style.URLSpan
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.TextView
import androidx.annotation.VisibleForTesting
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.doOnLayout
import androidx.core.view.updateLayoutParams
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import app.organicmaps.R
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.bottomsheet.BottomSheetDialog
import fr.hexoria.volt.app.VoltCatalog
import fr.hexoria.volt.app.VoltGarage
import fr.hexoria.volt.app.VoltGarageFragment
import fr.hexoria.volt.ev.garage.CatalogChoice
import fr.hexoria.volt.ev.garage.CatalogSource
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
     * Shows the picker. [onPicked] receives a builder for the new garage vehicle; [onManual] opens the manual form.
     * [onTurned] shows it again on a screen made again when the phone is turned, with the words typed.
     */
    @JvmStatic
    fun show(
        context: Context,
        onPicked: ((Garage) -> GarageVehicle) -> Unit,
        onManual: () -> Unit,
        onTurned: ((Activity) -> View?)? = null,
    ): View {
        val dialog = BottomSheetDialog(context)
        val view = LayoutInflater.from(context).inflate(R.layout.volt_vehicle_picker, null)
        dialog.setContentView(view)
        dialog.setOnShowListener {
            dialog.findViewById<View>(com.google.android.material.R.id.design_bottom_sheet)?.let(::belowStatusBar)
            dialog.behavior.state = BottomSheetBehavior.STATE_EXPANDED
            dialog.behavior.skipCollapsed = true
        }
        val query = view.findViewById<EditText>(R.id.volt_picker_query)
        val status = view.findViewById<TextView>(R.id.volt_picker_status)
        val results = view.findViewById<RecyclerView>(R.id.volt_picker_results)
        val adapter = ChoiceAdapter { choice ->
            dialog.dismiss()
            onPicked { build(choice) }
        }
        results.layoutManager = LinearLayoutManager(context)
        results.adapter = adapter
        view.findViewById<View>(R.id.volt_picker_manual).setOnClickListener {
            dialog.dismiss()
            onManual()
        }
        status.setText(R.string.volt_picker_loading)
        dialog.show()
        onTurned?.let { VoltTurnedForm.keep(dialog, view, it) }

        val main = Handler(Looper.getMainLooper())
        val app = context.applicationContext
        io.execute {
            val catalog = VoltCatalog.get(app)
            main.post {
                if (!dialog.isShowing) return@post
                view.findViewById<TextView>(R.id.volt_picker_attribution).run {
                    text = credit(context, catalog.sources)
                    movementMethod = LinkMovementMethod.getInstance()
                }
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
        return view
    }

    /** As high as the screen allows, its rounded top and handle under the clock. */
    private fun belowStatusBar(sheet: View) {
        val screen = sheet.parent as View
        screen.doOnLayout {
            val bars = ViewCompat.getRootWindowInsets(it)?.getInsets(WindowInsetsCompat.Type.systemBars())
            val gap = it.resources.getDimensionPixelSize(R.dimen.volt_space_s)
            sheet.updateLayoutParams { height = it.height - (bars?.top ?: 0) - gap }
        }
    }

    /** The names of the sources, each a link to its page: a raw address broke in the middle of a word. */
    @VisibleForTesting
    internal fun credit(context: Context, sources: List<CatalogSource>): CharSequence {
        val names = SpannableStringBuilder()
        sources.forEach {
            if (names.isNotEmpty()) names.append(" ; ")
            names.append("${it.name} (${it.licence})", URLSpan(it.url), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        return TextUtils.expandTemplate(context.getString(R.string.volt_picker_sources, "^1"), names)
    }

    private fun build(choice: CatalogChoice): GarageVehicle = when (choice) {
        is CatalogChoice.Curated -> GarageVehicle.fromProfile(choice.profile, VoltGarage.newId())
        is CatalogChoice.Open -> VehicleCatalog.toVehicle(choice.entry, VoltGarage.newId())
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
