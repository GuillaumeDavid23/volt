package fr.hexoria.volt.app

import android.app.Activity
import android.content.Context
import android.content.DialogInterface
import android.content.Intent
import android.content.res.ColorStateList
import android.os.Bundle
import android.text.InputType
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.AdapterView
import android.widget.Button
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.Spinner
import android.widget.TextView
import androidx.appcompat.widget.SwitchCompat
import androidx.core.content.ContextCompat
import androidx.core.view.isVisible
import androidx.fragment.app.Fragment
import androidx.fragment.app.FragmentActivity
import app.organicmaps.R
import app.organicmaps.sdk.routing.RoutingController
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import fr.hexoria.volt.app.ui.VoltForm
import fr.hexoria.volt.app.ui.VoltFuelText
import fr.hexoria.volt.app.ui.VoltSelectors
import fr.hexoria.volt.app.ui.VoltTariffsDialog
import fr.hexoria.volt.app.ui.VoltToolbarActivity
import fr.hexoria.volt.app.ui.VoltTurnedForm
import fr.hexoria.volt.app.ui.VoltVehiclePicker
import fr.hexoria.volt.app.ui.VoltVehicleSwitch
import fr.hexoria.volt.ev.VoltVehicle
import fr.hexoria.volt.ev.energy.HeaterKind
import fr.hexoria.volt.ev.garage.FuelType
import fr.hexoria.volt.ev.garage.Garage
import fr.hexoria.volt.ev.garage.GarageEntries
import fr.hexoria.volt.ev.garage.GarageVehicle
import fr.hexoria.volt.ev.garage.Powertrain
import fr.hexoria.volt.ev.garage.Provenance
import fr.hexoria.volt.ev.garage.Sourced
import fr.hexoria.volt.ev.garage.TypedLimits
import fr.hexoria.volt.ev.range.LearningConfidence
import fr.hexoria.volt.ev.ui.LevelState
import java.text.NumberFormat
import kotlin.math.roundToInt

class VoltGarageActivity : VoltToolbarActivity() {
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
    private lateinit var count: TextView
    private lateinit var askCard: View
    private lateinit var ask: SwitchCompat
    private lateinit var marker: VehicleMarkerView
    private lateinit var appearance: TextView

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View =
        inflater.inflate(R.layout.volt_screen_garage, container, false)

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        list = view.findViewById(R.id.volt_garage_list)
        empty = view.findViewById(R.id.volt_garage_empty)
        count = view.findViewById(R.id.volt_garage_count)
        view.findViewById<Button>(R.id.volt_garage_add).setOnClickListener { askAdd() }
        askCard = view.findViewById(R.id.volt_garage_ask_card)
        ask = view.findViewById(R.id.volt_garage_ask)
        marker = view.findViewById(R.id.volt_garage_marker)
        appearance = view.findViewById(R.id.volt_garage_appearance_summary)
        view.findViewById<View>(R.id.volt_garage_appearance).setOnClickListener {
            startActivity(Intent(requireContext(), VehicleAppearanceActivity::class.java))
        }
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
        val vehicles = garage.vehicles
        empty.visibility = if (vehicles.isEmpty()) View.VISIBLE else View.GONE
        count.visibility = if (vehicles.isEmpty()) View.GONE else View.VISIBLE
        count.text = resources.getQuantityString(R.plurals.volt_garage_a45_count, vehicles.size, vehicles.size)
        // Only meaningful with a choice to make.
        askCard.visibility = if (vehicles.size > 1) View.VISIBLE else View.GONE
        ask.isChecked = garage.askBeforeEachTrip
        list.removeAllViews()
        val inflater = LayoutInflater.from(ctx)
        // The active vehicle first, as on the home screen; the others keep their order.
        for (vehicle in vehicles.sortedByDescending { it.id == garage.selectedId }) {
            val item = inflater.inflate(R.layout.volt_garage_item, list, false)
            val active = vehicle.id == garage.selectedId
            if (active) {
                item.setBackgroundResource(R.drawable.bg_volt_garage_active)
                item.findViewById<View>(R.id.volt_garage_tile).setBackgroundResource(R.drawable.bg_volt_garage_tile)
                item.findViewById<ImageView>(R.id.volt_garage_icon).imageTintList =
                    ColorStateList.valueOf(ContextCompat.getColor(ctx, R.color.volt_cta_icon))
                renderLevel(item, vehicle)
            }
            item.findViewById<TextView>(R.id.volt_garage_name).text = vehicle.nameOnScreen
            item.findViewById<View>(R.id.volt_garage_active).visibility = if (active) View.VISIBLE else View.GONE
            item.findViewById<TextView>(R.id.volt_garage_detail).text = describe(vehicle)
            item.findViewById<Button>(R.id.volt_garage_use).apply {
                visibility = if (active) View.GONE else View.VISIBLE
                contentDescription = getString(R.string.volt_garage_use) + ", " + vehicle.name
                setOnClickListener { use(vehicle) }
            }
            item.findViewById<Button>(R.id.volt_garage_edit).setOnClickListener { askEdit(vehicle) }
            item.findViewById<Button>(R.id.volt_garage_delete).setOnClickListener { askDelete(vehicle) }
            list.addView(item)
        }
        renderAppearance()
    }

    /**
     * Level of the active electric vehicle and its state, as the home card and the vehicle dashboard show it: an old
     * level says « Old, to confirm » in its state line, never « ? ».
     */
    private fun renderLevel(item: View, vehicle: GarageVehicle) {
        if (vehicle.battery == null) return
        val ctx = requireContext()
        val telemetry = VoltVehicle.snapshot()
        val battery = telemetry.battery
        val source = item.findViewById<TextView>(R.id.volt_garage_source)
        source.visibility = View.VISIBLE
        source.text = VoltBatteryUi.shortProvenance(ctx)
        if (battery == null) return
        val percent = battery.socPercent.roundToInt()
        item.findViewById<View>(R.id.volt_garage_level_row).visibility = View.VISIBLE
        item.findViewById<ProgressBar>(R.id.volt_garage_level_bar).progress = percent
        item.findViewById<TextView>(R.id.volt_garage_level).text = getString(R.string.volt_percent, percent)
        if (LevelState.of(
                battery,
                telemetry.status,
            ).warn
        ) {
            source.setTextColor(ContextCompat.getColor(ctx, R.color.volt_warning))
        }
    }

    /** The position marker as navigation draws it (same painter), with its style and colour. */
    private fun renderAppearance() {
        val value = VehicleAppearanceStore.load(requireContext())
        marker.setAppearance(value, animate = false)
        appearance.text = getString(
            R.string.volt_garage_a45_appearance,
            getString(VehicleAppearanceFragment.styleName(value.style)),
            getString(VehicleAppearanceFragment.colorName(value.color)),
        )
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
            VoltVehicleSwitch.ask(ctx) {
                VoltGarage.update(ctx) { it.select(vehicle.id) }
                if (isAdded) render()
            }
            return
        }
        // Never silently during guidance: the driver confirms, vehicle stopped.
        MaterialAlertDialogBuilder(ctx)
            .setTitle(R.string.volt_garage_switch_title)
            .setMessage(R.string.volt_garage_switch_text)
            .setPositiveButton(R.string.volt_garage_switch_confirm) { _, _ ->
                VoltVehicleSwitch.ask(ctx) {
                    VoltGarage.update(ctx) { it.select(vehicle.id, navigating = true, confirmedWhileNavigating = true) }
                    if (isAdded) render()
                }
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun askAdd() {
        VoltVehiclePicker.show(requireContext(), onPicked = { build -> add(build) }, onManual = { askManual() })
    }

    private fun add(build: (Garage) -> GarageVehicle) {
        if (!isAdded) return
        val ctx = requireContext()
        // The first vehicle becomes the active one; later ones wait for an explicit « Use ».
        VoltGarage.update(ctx) { it.put(build(it)) }
        render()
    }

    /** The form shown, as [askEdit]. */
    internal fun askManual(): View {
        val ctx = requireContext()
        val form = LayoutInflater.from(ctx).inflate(R.layout.volt_garage_manual_dialog, null)
        val name = form.findViewById<EditText>(R.id.volt_garage_manual_name)
        val energy = form.findViewById<Spinner>(R.id.volt_garage_manual_energy)
        val battery = form.findViewById<EditText>(R.id.volt_garage_manual_battery)
        val consumption = form.findViewById<EditText>(R.id.volt_garage_manual_consumption)
        val dc = form.findViewById<EditText>(R.id.volt_garage_manual_dc)
        val tank = form.findViewById<EditText>(R.id.volt_garage_manual_tank)
        listOf(battery, consumption, tank).forEach(VoltForm::decimal)
        val fuels = form.findViewById<Spinner>(R.id.volt_garage_manual_fuel)
        fuels.adapter = VoltSelectors.adapter(ctx, FUELS.map { getString(VoltFuelText.name(it)) }.toTypedArray())
        energy.adapter = VoltSelectors.adapter(ctx, resources.getStringArray(R.array.volt_garage_energy_entries))
        energy.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
                val kind = ENERGIES[position]
                val batteryLabel = form.findViewById<TextView>(R.id.volt_garage_manual_battery_label)
                val shown = mapOf(
                    battery to kind.hasBattery,
                    batteryLabel to kind.hasBattery,
                    dc to (kind == Powertrain.ELECTRIC),
                    form.findViewById<View>(R.id.volt_garage_manual_dc_label) to (kind == Powertrain.ELECTRIC),
                    tank to kind.burnsFuel,
                    form.findViewById<View>(R.id.volt_garage_manual_tank_label) to kind.burnsFuel,
                    fuels to kind.choosesFuel,
                    form.findViewById<View>(R.id.volt_garage_manual_fuel_label) to kind.choosesFuel,
                )
                for ((view, visible) in shown) view.isVisible = visible
                form.findViewById<TextView>(R.id.volt_garage_manual_note).setText(
                    if (kind.burnsFuel) R.string.volt_garage_manual_fuel_note else R.string.volt_garage_manual_note,
                )
                batteryLabel.setText(
                    if (kind == Powertrain.ELECTRIC) {
                        R.string.volt_garage_battery_hint
                    } else {
                        R.string.volt_garage_battery_plugin_hint
                    },
                )
                form.findViewById<TextView>(R.id.volt_garage_manual_consumption_label).setText(consumptionHint(kind))
            }

            override fun onNothingSelected(parent: AdapterView<*>?) = Unit
        }
        val builder = MaterialAlertDialogBuilder(ctx)
            .setTitle(R.string.volt_garage_other)
            .setPositiveButton(R.string.volt_form_save, null)
            .setNegativeButton(R.string.cancel, null)
        val dialog = VoltForm.show(builder, form)
        // Not the dialog's own listener: it would close the form, and lose what was typed, when a figure is missing.
        dialog.getButton(DialogInterface.BUTTON_POSITIVE).setOnClickListener {
            val label = name.text.toString().trim().ifEmpty { getString(R.string.volt_garage_default_name) }
            val perHundred = consumption.typedNumber()
            val kind = ENERGIES[energy.selectedItemPosition]
            val kwh = battery.typedNumber()
            if (kind == Powertrain.ELECTRIC && kwh == null) {
                battery.error = getString(R.string.volt_garage_battery_required)
                battery.requestFocus()
                return@setOnClickListener
            }
            val perHundredLimits =
                if (kind == Powertrain.ELECTRIC) TypedLimits.KWH_PER_100KM else TypedLimits.LITERS_PER_100KM
            val plausible = listOf(
                consumption.isPlausible(perHundredLimits),
                !kind.hasBattery || battery.isPlausible(TypedLimits.USABLE_KWH),
                kind != Powertrain.ELECTRIC || dc.isPlausible(TypedLimits.DC_KW),
                !kind.burnsFuel || tank.isPlausible(TypedLimits.TANK_LITERS),
            )
            if (false in plausible) return@setOnClickListener
            dialog.dismiss()
            add {
                val id = VoltGarage.newId()
                val fuel = if (kind.choosesFuel) FUELS[fuels.selectedItemPosition] else FuelType.DIESEL
                if (kind == Powertrain.ELECTRIC && kwh != null) {
                    val whKm = perHundred?.let { it * WH_KM_PER_KWH_100KM }
                    GarageEntries.manualElectric(id, label, kwh, whKm, dc.typedNumber())
                } else if (kind == Powertrain.PLUG_IN_HYBRID) {
                    GarageEntries.manualPlugIn(id, label, fuel, kwh, perHundred)
                        .corrected(tankLiters = tank.typedNumber())
                } else {
                    GarageEntries.manualFuel(id, label, kind, fuel, perHundred)
                        .corrected(tankLiters = tank.typedNumber())
                }
            }
        }
        VoltTurnedForm.keep(dialog, form) { garageOf(it)?.askManual() }
        return form
    }

    /** The garage of the screen made again, for a form that was open on this one. */
    private fun garageOf(screen: Activity): VoltGarageFragment? =
        (screen as? FragmentActivity)?.supportFragmentManager?.fragments?.firstNotNullOfOrNull {
            it as? VoltGarageFragment
        }

    /** Name and figures in one form; a typed value becomes « saisie par vous », the others keep their source. */
    private fun askEdit(vehicle: GarageVehicle): View {
        val ctx = requireContext()
        val form = VoltForm.column(ctx)
        val name = field(form, getString(R.string.volt_garage_edit_name), vehicle.name, text = true)
        val b = vehicle.battery
        val battery = b?.let { VoltBatteryForm(form, it, vehicle.id, ::label, ::field) }
        val heater = b?.let { heater(form, vehicle) }
        if (b != null) learning(form, vehicle)
        val liters = vehicle.fuel?.let {
            field(
                form,
                label(R.string.volt_garage_edit_fuel_consumption, it.consumptionL100km),
                it.consumptionL100km?.value,
            )
        }
        val fuel = vehicle.fuel?.let { VoltFuelForm(form, vehicle, ::field) }
        val builder = MaterialAlertDialogBuilder(ctx)
            .setTitle(R.string.volt_garage_edit)
            .setPositiveButton(R.string.volt_form_save, null)
            .setNegativeButton(R.string.cancel, null)
            .setNeutralButton(R.string.volt_garage_prices, null)
        val dialog = VoltForm.show(builder, form)
        // Over this form, which waits below with what was typed.
        dialog.getButton(DialogInterface.BUTTON_NEUTRAL).setOnClickListener {
            VoltGarage.get(ctx).vehicle(vehicle.id)?.let { VoltTariffsDialog.show(ctx, it) {} }
        }
        // The form stays open on a mistyped figure, with the others as typed.
        dialog.getButton(DialogInterface.BUTTON_POSITIVE).setOnClickListener {
            val plausible = listOf(
                liters?.isPlausible(TypedLimits.LITERS_PER_100KM) != false,
                fuel?.isPlausible() != false,
                battery?.isPlausible() != false,
            )
            if (false in plausible) return@setOnClickListener
            dialog.dismiss()
            val label = name.text.toString().trim().ifEmpty { vehicle.name }
            VoltGarage.update(ctx) { garage ->
                // On the vehicle as it is now: what it learned, or forgot, while the form was open stays so.
                garage.edit(vehicle.id) { now ->
                    val heating = if (heater == null) now.heater else HEATER_CHOICES[heater.selectedItemPosition]
                    val fixed = now.copy(name = label, heater = heating).withFuelOf(fuel)
                        .corrected(liters100km = liters?.typedNumber())
                    val charged = battery?.applyTo(fixed) ?: fixed
                    fuel?.applyTo(charged) ?: charged
                }
            }
            render()
        }
        VoltTurnedForm.keep(dialog, form) { screen ->
            VoltGarage.get(screen).vehicle(vehicle.id)?.let { garageOf(screen)?.askEdit(it) }
        }
        return form
    }

    private fun GarageVehicle.withFuelOf(form: VoltFuelForm?) = form?.fuelOf(this) ?: this

    /** Heat pump or not: the driver's answer replaces the catalogue (UNKNOWN for the e-208, sold with or without). */
    private fun heater(form: LinearLayout, vehicle: GarageVehicle): Spinner = VoltForm.select(
        form,
        getString(R.string.volt_garage_heater_title),
        resources.getStringArray(R.array.volt_garage_heater_entries).toList(),
        HEATER_CHOICES.indexOf(vehicle.heater),
    )

    /**
     * What VoltNav learned on this vehicle's trips, with its confidence, and the reset (never automatic: a wrong level
     * is already kept out by the learner; the driver resets after a change of tyres, of battery or of driving).
     */
    private fun learning(form: LinearLayout, vehicle: GarageVehicle) {
        val ctx = form.context
        val l = vehicle.learned
        val state = if (l.confidence == LearningConfidence.NONE) {
            getString(R.string.volt_garage_learning_none)
        } else {
            val gap = ((l.factor - 1) * PERCENT).roundToInt()
            getString(
                R.string.volt_garage_learning_state,
                l.trips,
                l.km.roundToInt(),
                (if (gap > 0) "+" else "") + gap,
                getString(confidenceLabel(l.confidence)),
            )
        }
        VoltForm.note(form, getString(R.string.volt_garage_learning_title))
        VoltForm.note(form, state)
        if (l.trips == 0) return
        form.addView(
            Button(ctx, null, android.R.attr.borderlessButtonStyle).apply {
                text = getString(R.string.volt_garage_learning_reset)
                setOnClickListener {
                    MaterialAlertDialogBuilder(ctx)
                        .setMessage(getString(R.string.volt_garage_learning_reset_confirm, vehicle.name))
                        .setPositiveButton(R.string.volt_garage_learning_reset) { _, _ ->
                            VoltSetup.clearLearning(ctx.applicationContext, vehicle.id)
                            isEnabled = false
                            render()
                        }
                        .setNegativeButton(R.string.cancel, null)
                        .show()
                }
            },
        )
    }

    /** « Capacité utile (kWh), source de données ». */
    private fun label(res: Int, value: Sourced<*>?): String =
        getString(res) + (value?.let { ", " + origin(it) } ?: ", " + getString(R.string.volt_provenance_unknown))

    private fun field(parent: LinearLayout, label: String, value: Any?, text: Boolean = false): EditText {
        val shown = if (value is Double) number(value) else value?.toString()
        val sentences = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
        val edit =
            if (text) VoltForm.field(parent, label, shown, sentences) else VoltForm.number(parent, label, shown)
        return edit.apply { rememberShown() }
    }

    private fun askDelete(vehicle: GarageVehicle) {
        val ctx = requireContext()
        MaterialAlertDialogBuilder(ctx)
            .setMessage(getString(R.string.volt_garage_delete_confirm, vehicle.name))
            .setPositiveButton(R.string.volt_garage_delete) { _, _ ->
                val remove = {
                    VoltGarage.update(ctx) { it.remove(vehicle.id) }
                    if (isAdded) render()
                }
                if (vehicle.id == VoltGarage.get(ctx).selectedId) VoltVehicleSwitch.ask(ctx, remove) else remove()
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun number(value: Double): String =
        NumberFormat.getNumberInstance().apply { maximumFractionDigits = 1 }.format(value)

    companion object {
        /** kWh per 100 km × 10 = Wh per km. */
        internal const val WH_KM_PER_KWH_100KM = 10.0

        /** Order of volt_garage_energy_entries. */
        private val ENERGIES = listOf(
            Powertrain.ELECTRIC,
            Powertrain.PETROL,
            Powertrain.DIESEL,
            Powertrain.HYBRID,
            Powertrain.PLUG_IN_HYBRID,
        )

        /** What a petrol car or a hybrid may run on; some plug-in hybrids are diesels. */
        private val FUELS = VoltFuelForm.PETROLS + FuelType.DIESEL

        /** A diesel car says its fuel already. */
        private val Powertrain.choosesFuel get() = burnsFuel && this != Powertrain.DIESEL

        private fun consumptionHint(kind: Powertrain): Int = when (kind) {
            Powertrain.ELECTRIC -> R.string.volt_garage_consumption_kwh_hint
            Powertrain.PLUG_IN_HYBRID -> R.string.volt_garage_consumption_plugin_hint
            else -> R.string.volt_garage_consumption_fuel_hint
        }

        private const val PERCENT = 100

        /** Rows of volt_garage_heater_entries: not given, heat pump, resistive. */
        private val HEATER_CHOICES = listOf(null, HeaterKind.HEAT_PUMP, HeaterKind.RESISTIVE)

        @JvmStatic
        fun confidenceLabel(c: LearningConfidence): Int = when (c) {
            LearningConfidence.HIGH -> R.string.volt_garage_learning_high
            LearningConfidence.MEDIUM -> R.string.volt_garage_learning_medium
            LearningConfidence.LOW, LearningConfidence.NONE -> R.string.volt_garage_learning_low
        }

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
