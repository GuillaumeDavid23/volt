package fr.hexoria.volt.app.smart

import android.content.Context
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.PopupMenu
import android.widget.TextView
import androidx.annotation.StringRes
import androidx.appcompat.widget.SwitchCompat
import androidx.core.content.ContextCompat
import androidx.core.view.children
import androidx.core.view.isVisible
import app.organicmaps.R
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.bottomsheet.BottomSheetDialog
import fr.hexoria.volt.app.VoltGarage
import fr.hexoria.volt.app.VoltMealBreak
import fr.hexoria.volt.app.ui.VoltChargeChoiceDialog
import fr.hexoria.volt.ev.smart.TripLimits
import fr.hexoria.volt.ev.smart.TripStyle

/** What matters to the driver: a way to choose, and limits. Kept at once; [show] tells it when the form closes. */
object VoltSmartPrefsSheet {
    private val EXTRA_MIN = listOf(10, 20, 30, 45, 60)
    private val TOLL_EUR = listOf(5, 10, 20, 30, 50)
    private val TOTAL_EUR = listOf(20, 40, 60, 80, 100, 150)
    private val STOPS = listOf(0, 1, 2, 3)

    /** Returns the form shown. */
    fun show(context: Context, onChanged: () -> Unit): View {
        val dialog = BottomSheetDialog(context)
        val view = LayoutInflater.from(context).inflate(R.layout.volt_smart_prefs_sheet, null)
        dialog.setContentView(view)
        dialog.behavior.state = BottomSheetBehavior.STATE_EXPANDED
        dialog.behavior.skipCollapsed = true
        val before = state(context)
        dialog.setOnDismissListener { if (state(context) != before) onChanged() }
        bind(view)
        dialog.show()
        return view
    }

    private fun state(context: Context) =
        listOf(VoltSmart.isOn(context), VoltSmart.style(context), VoltSmart.limits(context), charging(context))

    private fun charging(context: Context) =
        VoltGarage.selected(context).let { listOf(it?.chargeChoice, it?.battery?.connectors, VoltMealBreak.brands) }

    internal fun bind(view: View) {
        val ctx = view.context
        styles(view.findViewById(R.id.volt_smart_styles))
        limits(view.findViewById(R.id.volt_smart_limits))
        view.findViewById<SwitchCompat>(R.id.volt_smart_main_roads).apply {
            isChecked = VoltSmart.limits(ctx).avoidSmallRoads
            setOnCheckedChangeListener { _, on ->
                VoltSmart.setLimits(ctx, VoltSmart.limits(ctx).copy(avoidSmallRoads = on))
            }
        }
        view.findViewById<View>(R.id.volt_smart_charging).apply {
            isVisible = VoltGarage.selected(ctx)?.battery != null
            setOnClickListener { VoltGarage.selected(ctx)?.let { VoltChargeChoiceDialog.show(ctx, it) } }
        }
        view.findViewById<SwitchCompat>(R.id.volt_smart_enabled).apply {
            isChecked = VoltSmart.isOn(ctx)
            setOnCheckedChangeListener { _, on -> VoltSmart.setOn(ctx, on) }
        }
    }

    private fun styles(list: ViewGroup) {
        val ctx = list.context
        val inflater = LayoutInflater.from(ctx)
        list.removeAllViews()
        TripStyle.entries.sortedBy { ORDER.indexOf(it) }.forEach { style ->
            val card = inflater.inflate(R.layout.volt_smart_style, list, false)
            card.findViewById<TextView>(R.id.volt_smart_style_name).setText(VoltSmartText.name(style))
            card.findViewById<TextView>(R.id.volt_smart_style_text).setText(VoltSmartText.text(style))
            card.isSelected = style == VoltSmart.style(ctx)
            card.setOnClickListener {
                VoltSmart.setStyle(ctx, style)
                list.children.forEach { it.isSelected = it === card }
            }
            list.addView(card)
        }
    }

    private val ORDER = listOf(TripStyle.SMART, TripStyle.FAST, TripStyle.ECONOMY, TripStyle.COMFORT)

    private fun limits(list: ViewGroup) {
        val ctx = list.context
        val now = VoltSmart.limits(ctx)
        list.removeAllViews()
        fun set(limits: TripLimits) {
            VoltSmart.setLimits(ctx, limits)
            limits(list)
        }
        val min = R.string.volt_smart_limit_min
        val eur = R.string.volt_smart_limit_eur
        row(list, R.string.volt_smart_limit_extra, now.maxExtraMin, EXTRA_MIN, min) { set(now.copy(maxExtraMin = it)) }
        row(list, R.string.volt_smart_limit_toll, now.maxTollEur?.toInt(), TOLL_EUR, eur) {
            set(now.copy(maxTollEur = it?.toDouble()))
        }
        row(list, R.string.volt_smart_limit_total, now.maxTotalEur?.toInt(), TOTAL_EUR, eur) {
            set(now.copy(maxTotalEur = it?.toDouble()))
        }
        row(list, R.string.volt_smart_limit_stops, now.maxStops, STOPS, R.string.volt_smart_limit_stops_max) {
            set(now.copy(maxStops = it))
        }
    }

    @Suppress("LongParameterList")
    private fun row(
        list: ViewGroup,
        @StringRes title: Int,
        value: Int?,
        choices: List<Int>,
        @StringRes words: Int,
        onChosen: (Int?) -> Unit,
    ) {
        val ctx = list.context
        val row = LayoutInflater.from(ctx).inflate(R.layout.volt_smart_row, list, false)
        fun text(v: Int?) = v?.let { ctx.getString(words, it) } ?: ctx.getString(R.string.volt_smart_limit_none)
        row.findViewById<TextView>(R.id.volt_smart_row_title).setText(title)
        row.findViewById<View>(R.id.volt_smart_row_text).isVisible = false
        row.findViewById<TextView>(R.id.volt_smart_row_value).apply {
            text = text(value)
            setTextColor(ContextCompat.getColor(ctx, R.color.volt_brand))
        }
        row.minimumHeight = ctx.resources.getDimensionPixelSize(R.dimen.volt_touch_min)
        row.setOnClickListener {
            PopupMenu(ctx, row).apply {
                (listOf<Int?>(null) + choices).forEachIndexed { i, v -> menu.add(0, i, i, text(v)) }
                setOnMenuItemClickListener {
                    onChosen(if (it.itemId == 0) null else choices[it.itemId - 1])
                    true
                }
                show()
            }
        }
        list.addView(row)
    }
}
