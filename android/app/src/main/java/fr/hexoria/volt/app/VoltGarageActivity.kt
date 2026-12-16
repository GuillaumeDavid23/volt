package fr.hexoria.volt.app

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.widget.SwitchCompat
import androidx.fragment.app.Fragment
import app.organicmaps.R
import app.organicmaps.base.BaseToolbarActivity
import app.organicmaps.sdk.routing.RoutingController
import fr.hexoria.volt.ev.garage.FuelType
import fr.hexoria.volt.ev.garage.Garage
import fr.hexoria.volt.ev.garage.GarageEntries
import fr.hexoria.volt.ev.garage.GarageVehicle
import fr.hexoria.volt.ev.garage.Powertrain
import fr.hexoria.volt.ev.garage.Provenance
import fr.hexoria.volt.ev.garage.Sourced
import java.text.NumberFormat

class VoltGarageActivity : BaseToolbarActivity() {
    override fun getFragmentClass(): Class<out Fragment> = VoltGarageFragment::class.java

    override fun getToolbarTitle(): Int = R.string.volt_garage_title

    companion object {
        @JvmStatic
        fun intent(context: Context): Intent = Intent(context, VoltGarageActivity::class.java)
    }
}

/** The garage: list, active vehicle, add from the catalogue or by hand. Every figure shows where it comes from. */
class VoltGarageFragment : Fragment() {
    private lateinit var list: LinearLayout
    private lateinit var empty: View
    private lateinit var ask: SwitchCompat

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View =
        inflater.inflate(R.layout.volt_screen_garage, container, false)

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        list = view.findViewById(R.id.volt_garage_list)
        empty = view.findViewById(R.id.volt_garage_empty)
        view.findViewById<Button>(R.id.volt_garage_add).setOnClickListener { askAdd() }
        ask = view.findViewById(R.id.volt_garage_ask)
        ask.setOnCheckedChangeListener { _, checked ->
            VoltGarage.update(requireContext()) { it.copy(askBeforeEachTrip = checked) }
        }
    }

    override fun onStart() {
        super.onStart()
        render()
    }

    private fun render() {
        val ctx = requireContext()
        val garage = VoltGarage.get(ctx)
        empty.visibility = if (garage.vehicles.isEmpty()) View.VISIBLE else View.GONE
        // Only meaningful with a choice to make.
        ask.visibility = if (garage.vehicles.size > 1) View.VISIBLE else View.GONE
        ask.isChecked = garage.askBeforeEachTrip
        list.removeAllViews()
        val inflater = LayoutInflater.from(ctx)
        for (vehicle in garage.vehicles) {
            val item = inflater.inflate(R.layout.volt_garage_item, list, false)
            val active = vehicle.id == garage.selectedId
            item.findViewById<TextView>(R.id.volt_garage_name).text = vehicle.name
            item.findViewById<View>(R.id.volt_garage_active).visibility = if (active) View.VISIBLE else View.GONE
            item.findViewById<TextView>(R.id.volt_garage_detail).text = describe(vehicle)
            item.findViewById<Button>(R.id.volt_garage_use).apply {
                visibility = if (active) View.GONE else View.VISIBLE
                setOnClickListener { use(vehicle) }
            }
            item.findViewById<Button>(R.id.volt_garage_rename).setOnClickListener { askRename(vehicle) }
            item.findViewById<Button>(R.id.volt_garage_delete).setOnClickListener { askDelete(vehicle) }
            list.addView(item)
        }
    }

    /** « Électrique · batterie 46,3 kWh (source de données) · 16 kWh/100 km (estimation) ». */
    private fun describe(v: GarageVehicle): String {
        val parts = mutableListOf(getString(kindLabel(v.powertrain)))
        v.battery?.usableKwh?.let {
            parts += getString(R.string.volt_garage_battery_line, number(it.value), origin(it))
        }
        v.battery?.consumptionWhKm?.let {
            parts +=
                getString(R.string.volt_garage_ev_consumption_line, number(it.value / WH_KM_PER_KWH_100KM), origin(it))
        }
        v.fuel?.consumptionL100km?.let {
            parts += getString(R.string.volt_garage_fuel_consumption_line, number(it.value), origin(it))
        }
        if (parts.size == 1) parts += getString(R.string.volt_garage_no_figures)
        return parts.joinToString(" · ")
    }

    private fun origin(s: Sourced<*>): String = getString(provenanceLabel(s.provenance))

    private fun use(vehicle: GarageVehicle) {
        val ctx = requireContext()
        if (!RoutingController.get().isNavigating) {
            VoltGarage.update(ctx) { it.select(vehicle.id) }
            render()
            return
        }
        // Never silently during guidance: the driver confirms, vehicle stopped.
        AlertDialog.Builder(ctx)
            .setTitle(R.string.volt_garage_switch_title)
            .setMessage(R.string.volt_garage_switch_text)
            .setPositiveButton(R.string.volt_garage_switch_confirm) { _, _ ->
                VoltGarage.update(ctx) { it.select(vehicle.id, navigating = true, confirmedWhileNavigating = true) }
                render()
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun askAdd() {
        val catalogue = GarageEntries.catalogue()
        val labels = catalogue.map { it.displayName } + getString(R.string.volt_garage_other)
        AlertDialog.Builder(requireContext())
            .setTitle(R.string.volt_garage_add_title)
            .setItems(labels.toTypedArray()) { _, which ->
                if (which < catalogue.size) {
                    val profile = catalogue[which]
                    add { garage -> GarageVehicle.fromProfile(profile, VoltGarage.newId(garage, profile.id)) }
                } else {
                    askManual()
                }
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun add(build: (Garage) -> GarageVehicle) {
        val ctx = requireContext()
        // The first vehicle becomes the active one; later ones wait for an explicit « Use ».
        VoltGarage.update(ctx) { it.put(build(it)) }
        render()
    }

    private fun askManual() {
        val ctx = requireContext()
        val form = LayoutInflater.from(ctx).inflate(R.layout.volt_garage_manual_dialog, null)
        val name = form.findViewById<EditText>(R.id.volt_garage_manual_name)
        val energy = form.findViewById<Spinner>(R.id.volt_garage_manual_energy)
        val battery = form.findViewById<EditText>(R.id.volt_garage_manual_battery)
        val consumption = form.findViewById<EditText>(R.id.volt_garage_manual_consumption)
        val dc = form.findViewById<EditText>(R.id.volt_garage_manual_dc)
        AlertDialog.Builder(ctx)
            .setTitle(R.string.volt_garage_other)
            .setView(form)
            .setPositiveButton(R.string.ok) { _, _ ->
                val label = name.text.toString().trim().ifEmpty { getString(R.string.volt_garage_default_name) }
                val perHundred = decimal(consumption)
                when (val kind = ENERGIES[energy.selectedItemPosition]) {
                    Powertrain.ELECTRIC -> {
                        val kwh = decimal(battery)
                        if (kwh == null) {
                            Toast.makeText(ctx, R.string.volt_garage_battery_required, Toast.LENGTH_LONG).show()
                            return@setPositiveButton
                        }
                        add { g ->
                            GarageEntries.manualElectric(
                                VoltGarage.newId(g, MANUAL_ID),
                                label,
                                kwh,
                                perHundred?.let { it * WH_KM_PER_KWH_100KM },
                                decimal(dc),
                            )
                        }
                    }

                    else -> add { g ->
                        val fuel = if (kind == Powertrain.DIESEL) FuelType.DIESEL else FuelType.SP95_E10
                        GarageEntries.manualFuel(VoltGarage.newId(g, MANUAL_ID), label, kind, fuel, perHundred)
                    }
                }
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun askRename(vehicle: GarageVehicle) {
        val ctx = requireContext()
        val field = EditText(ctx).apply { setText(vehicle.name) }
        AlertDialog.Builder(ctx)
            .setTitle(R.string.volt_garage_rename)
            .setView(field)
            .setPositiveButton(R.string.ok) { _, _ ->
                val label = field.text.toString().trim()
                if (label.isNotEmpty()) VoltGarage.update(ctx) { it.put(vehicle.copy(name = label)) }
                render()
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun askDelete(vehicle: GarageVehicle) {
        val ctx = requireContext()
        AlertDialog.Builder(ctx)
            .setMessage(getString(R.string.volt_garage_delete_confirm, vehicle.name))
            .setPositiveButton(R.string.volt_garage_delete) { _, _ ->
                VoltGarage.update(ctx) { it.remove(vehicle.id) }
                render()
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun decimal(field: EditText): Double? =
        field.text.toString().trim().replace(',', '.').toDoubleOrNull()?.takeIf { it > 0 }

    private fun number(value: Double): String =
        NumberFormat.getNumberInstance().apply { maximumFractionDigits = 1 }.format(value)

    companion object {
        private const val MANUAL_ID = "vehicle"

        /** kWh per 100 km × 10 = Wh per km. */
        private const val WH_KM_PER_KWH_100KM = 10.0

        /** Order of volt_garage_energy_entries. */
        private val ENERGIES = listOf(Powertrain.ELECTRIC, Powertrain.PETROL, Powertrain.DIESEL, Powertrain.HYBRID)

        @JvmStatic
        fun kindLabel(p: Powertrain): Int = when (p) {
            Powertrain.ELECTRIC -> R.string.volt_garage_kind_electric
            Powertrain.PETROL -> R.string.volt_garage_kind_petrol
            Powertrain.DIESEL -> R.string.volt_garage_kind_diesel
            Powertrain.HYBRID -> R.string.volt_garage_kind_hybrid
            Powertrain.PLUG_IN_HYBRID -> R.string.volt_garage_kind_plugin
        }

        @JvmStatic
        fun provenanceLabel(p: Provenance): Int = when (p) {
            Provenance.MEASURED -> R.string.volt_provenance_measured
            Provenance.MANUFACTURER -> R.string.volt_provenance_manufacturer
            Provenance.PROVIDER -> R.string.volt_provenance_provider
            Provenance.MANUAL -> R.string.volt_provenance_manual
            Provenance.ESTIMATED -> R.string.volt_provenance_estimated
            Provenance.SIMULATED -> R.string.volt_provenance_simulated
            Provenance.UNKNOWN -> R.string.volt_provenance_unknown
        }
    }
}
