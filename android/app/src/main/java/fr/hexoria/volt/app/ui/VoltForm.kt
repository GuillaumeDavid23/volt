package fr.hexoria.volt.app.ui

import android.content.Context
import android.text.InputFilter
import android.text.InputType
import android.text.SpannableString
import android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
import android.text.method.DigitsKeyListener
import android.text.style.ForegroundColorSpan
import android.text.style.TextAppearanceSpan
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.ScrollView
import android.widget.Spinner
import android.widget.TextView
import androidx.annotation.StringRes
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.widget.SwitchCompat
import androidx.core.content.ContextCompat
import androidx.core.view.isVisible
import app.organicmaps.R
import com.google.android.material.chip.Chip
import com.google.android.material.chip.ChipGroup
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import java.text.NumberFormat
import kotlin.math.min

/**
 * Alpha 6.1: the parts of a form asked over a screen (prices, charging preferences, vehicle, fuel) and the card at the
 * bottom of the screen that holds it. One look, and the driver's thumb reaches every field.
 */
object VoltForm {
    private const val DECIMAL = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL

    /** Where the parts go. It holds the first focus: no keyboard opens until the driver taps a field. */
    fun column(ctx: Context) = LinearLayout(ctx).apply {
        orientation = LinearLayout.VERTICAL
        val side = resources.getDimensionPixelSize(R.dimen.volt_form_side)
        setPadding(side, 0, side, resources.getDimensionPixelSize(R.dimen.volt_space_l))
        isFocusableInTouchMode = true
        descendantFocusability = ViewGroup.FOCUS_BEFORE_DESCENDANTS
    }

    /** The name of [of], just above it; what the screen reader says for it too. */
    private fun label(form: LinearLayout, text: CharSequence, of: View) {
        of.id = View.generateViewId()
        say(form, text, R.dimen.volt_space_l).labelFor = of.id
    }

    /** An explanation under what it explains. */
    fun note(form: LinearLayout, text: CharSequence) {
        say(form, text, R.dimen.volt_space_m)
    }

    fun field(
        form: LinearLayout,
        label: CharSequence,
        value: String?,
        type: Int,
        hint: CharSequence? = null,
    ): EditText = bare(form.context, type, hint).apply {
        label(form, label, this)
        setText(value.orEmpty())
        form.addView(this, row(form))
    }

    fun number(form: LinearLayout, label: CharSequence, value: String?, hint: CharSequence? = null): EditText =
        field(form, label, value, DECIMAL, hint)

    /** [value] with the decimal sign of the app's language, the one its keyboard types. */
    fun number(form: LinearLayout, label: CharSequence, value: Double?): EditText {
        val format = NumberFormat.getNumberInstance(uiLocale(form.context)).apply {
            maximumFractionDigits = 4
            isGroupingUsed = false
        }
        return number(form, label, value?.let(format::format))
    }

    /** What a number field holds, whichever decimal sign was typed; null when empty or no number. */
    fun value(field: EditText): Double? = field.text.toString().trim().replace(',', '.').toDoubleOrNull()

    /**
     * Lets [field] take the decimal sign its keyboard types: by itself Android accepts the point only and drops the
     * comma without a word, so « 0,25 » became 25.
     */
    fun decimal(field: EditText) {
        field.keyListener = DigitsKeyListener.getInstance("0123456789.,")
        // The listener alone would bring back a keyboard without decimals.
        field.setRawInputType(DECIMAL)
        field.filters += InputFilter { typed, start, end, now, from, to ->
            val kept = now.removeRange(from, to)
            val signs = (kept.toString() + typed.subSequence(start, end)).count { it in ".," }
            if (signs > 1) now.subSequence(from, to) else null
        }
    }

    /** A field alone, for a dialog whose title already names it. */
    fun bare(ctx: Context, type: Int, hint: CharSequence?): EditText = EditText(ctx).apply {
        inputType = type
        if (type == DECIMAL) decimal(this)
        this.hint = hint
        setTextAppearance(R.style.Volt_TextAppearance_RowTitle)
        setTextColor(ContextCompat.getColor(ctx, R.color.volt_on_surface))
        setHintTextColor(ContextCompat.getColor(ctx, R.color.volt_on_surface_secondary))
        dress(this, R.drawable.bg_volt_field)
    }

    fun select(form: LinearLayout, label: CharSequence, items: List<String>, selected: Int): Spinner =
        Spinner(form.context).apply {
            label(form, label, this)
            adapter = VoltSelectors.adapter(context, items)
            setSelection(selected.coerceAtLeast(0))
            setBackgroundResource(R.drawable.bg_volt_field_select)
            setPaddingRelative(
                resources.getDimensionPixelSize(R.dimen.volt_space_s),
                0,
                resources.getDimensionPixelSize(R.dimen.volt_form_arrow_side),
                0,
            )
            minimumHeight = resources.getDimensionPixelSize(R.dimen.volt_form_field_height)
            form.addView(this, row(form))
        }

    fun toggle(form: LinearLayout, text: CharSequence, checked: Boolean): SwitchCompat =
        SwitchCompat(form.context).apply {
            this.text = text
            isChecked = checked
            setTextAppearance(R.style.Volt_TextAppearance_RowTitle)
            setTextColor(ContextCompat.getColor(context, R.color.volt_on_surface))
            switchPadding = resources.getDimensionPixelSize(R.dimen.volt_space_l)
            minHeight = resources.getDimensionPixelSize(R.dimen.volt_form_field_height)
            form.addView(this, row(form, R.dimen.volt_space_m))
        }

    /** A part of the form shown only when [View.setVisibility] says so; its fields keep what they hold. */
    fun part(form: LinearLayout): LinearLayout = LinearLayout(form.context).apply {
        orientation = LinearLayout.VERTICAL
        form.addView(this, row(form, R.dimen.volt_form_none))
    }

    /** What few drivers change, behind its name; open at once when [open]: something is set there. */
    fun folded(form: LinearLayout, title: CharSequence, open: Boolean): LinearLayout {
        val name = TextView(form.context).apply {
            text = title
            setTextAppearance(R.style.Volt_TextAppearance_Body)
            setTextColor(ContextCompat.getColor(context, R.color.volt_brand))
            gravity = Gravity.CENTER_VERTICAL
            minHeight = resources.getDimensionPixelSize(R.dimen.volt_touch_min)
        }
        form.addView(name, row(form, R.dimen.volt_space_m))
        val body = part(form)
        name.isVisible = !open
        body.isVisible = open
        name.setOnClickListener {
            name.isVisible = false
            body.isVisible = true
        }
        return body
    }

    /** One of several answers that can be chosen together; it carries its value as its tag. */
    fun chip(ctx: Context, text: CharSequence, value: Any): Chip = Chip(ctx).apply {
        id = View.generateViewId()
        this.text = text
        isCheckable = true
        setChipBackgroundColorResource(R.color.volt_choice_chip_bg)
        setChipStrokeColorResource(R.color.volt_p2sweep_segment_stroke)
        setChipStrokeWidthResource(R.dimen.volt_stroke)
        setTextColor(ContextCompat.getColor(ctx, R.color.volt_on_surface))
        setCheckedIconTintResource(R.color.volt_brand)
        minHeight = resources.getDimensionPixelSize(R.dimen.volt_row_height)
        tag = value
    }

    /** [chip]s under [label], those of [chosen] ticked; gives what is ticked when asked. */
    fun <T : Any> chips(
        form: LinearLayout,
        @StringRes label: Int,
        all: List<Pair<T, Int>>,
        chosen: Set<T>,
    ): () -> Set<T> {
        val ctx = form.context
        val group = ChipGroup(ctx)
        label(form, ctx.getString(label), group)
        val chips = all.map { (value, text) ->
            value to chip(ctx, ctx.getString(text), value).apply { isChecked = value in chosen }
        }
        chips.forEach { group.addView(it.second) }
        form.addView(group, row(form))
        return { chips.filter { it.second.isChecked }.map { it.first }.toSet() }
    }

    /** Names picked in a long list, kept in [chosen]; [none] is said while there is none. */
    fun several(
        form: LinearLayout,
        @StringRes title: Int,
        @StringRes none: Int,
        chosen: MutableSet<String>,
        offered: () -> List<String>,
    ) {
        val ctx = form.context
        val button = opener(form, ctx.getString(title))
        fun refresh() {
            button.text = chosen.sorted().joinToString(", ").ifEmpty { ctx.getString(none) }
        }
        refresh()
        button.tag = object : VoltTurnedForm.Held {
            override var value: String
                get() = chosen.joinToString("\n")
                set(names) {
                    chosen.clear()
                    chosen += names.lines().filter { it.isNotEmpty() }
                    refresh()
                }
        }
        button.setOnClickListener {
            val all = (offered() + chosen).distinct()
            val checked = BooleanArray(all.size) { all[it] in chosen }
            MaterialAlertDialogBuilder(ctx)
                .setTitle(title)
                .setMultiChoiceItems(all.toTypedArray(), checked) { _, i, on -> checked[i] = on }
                .setPositiveButton(R.string.ok) { _, _ ->
                    chosen.clear()
                    all.filterIndexed { i, _ -> checked[i] }.forEach { chosen += it }
                    refresh()
                }
                .setNegativeButton(R.string.cancel, null)
                .show()
        }
    }

    /** [text] with its first line, the name of the place, standing out from the facts below. */
    fun titled(ctx: Context, text: String): CharSequence = SpannableString(text).apply {
        val end = text.indexOf('\n').takeIf { it > 0 } ?: text.length
        val facts = ForegroundColorSpan(ContextCompat.getColor(ctx, R.color.volt_on_surface_secondary))
        setSpan(TextAppearanceSpan(ctx, R.style.Volt_TextAppearance_RowTitle), 0, end, SPAN_EXCLUSIVE_EXCLUSIVE)
        setSpan(facts, end, text.length, SPAN_EXCLUSIVE_EXCLUSIVE)
    }

    /** Short answers side by side; the chosen one carries its value as its tag. */
    fun answers(form: LinearLayout, label: CharSequence, all: List<Pair<Any, CharSequence>>, chosen: Any?): RadioGroup {
        val ctx = form.context
        val gap = ctx.resources.getDimensionPixelSize(R.dimen.volt_space_s)
        val group = RadioGroup(ctx).apply { orientation = LinearLayout.HORIZONTAL }
        label(form, label, group)
        all.forEachIndexed { i, (value, text) ->
            group.addView(
                RadioButton(ctx).apply {
                    id = View.generateViewId()
                    this.text = text
                    tag = value
                    buttonDrawable = null
                    setBackgroundResource(R.drawable.bg_volt_choice)
                    setTextAppearance(R.style.Volt_TextAppearance_Strong)
                    gravity = Gravity.CENTER
                    minHeight = resources.getDimensionPixelSize(R.dimen.volt_form_field_height)
                    setPadding(gap, gap, gap, gap)
                    isChecked = value == chosen
                },
                RadioGroup.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f).apply {
                    if (i > 0) marginStart = gap
                },
            )
        }
        form.addView(group, row(form))
        return group
    }

    /** What the driver opens to choose elsewhere; its text says what is chosen now. */
    fun opener(form: LinearLayout, title: CharSequence): TextView = TextView(form.context).apply {
        label(form, title, this)
        setTextAppearance(R.style.Volt_TextAppearance_RowTitle)
        setTextColor(ContextCompat.getColor(context, R.color.volt_on_surface))
        dress(this, R.drawable.bg_volt_field_select)
        // Clear of the arrow.
        setPaddingRelative(
            paddingStart,
            paddingTop,
            resources.getDimensionPixelSize(R.dimen.volt_form_field_height),
            paddingBottom,
        )
        isClickable = true
        isFocusable = true
        form.addView(this, row(form))
    }

    /** Shows [builder] with [form] as a card at the bottom of the screen. */
    fun show(builder: MaterialAlertDialogBuilder, form: View): AlertDialog {
        val res = builder.context.resources
        val gap = res.getDimensionPixelSize(R.dimen.volt_space_s)
        val content = form as? ScrollView ?: ScrollView(builder.context).apply { addView(form) }
        val dialog = builder.setView(content)
            .setBackgroundInsetStart(gap)
            .setBackgroundInsetEnd(gap)
            .setBackgroundInsetTop(gap)
            .setBackgroundInsetBottom(gap)
            .create()
        // A touch beside the card would lose what was typed; back and « Annuler » still close it.
        dialog.setCanceledOnTouchOutside(false)
        dialog.window?.run {
            setGravity(Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL)
            setWindowAnimations(R.style.Volt_Motion_Form)
            setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        }
        dialog.show()
        val width = min(res.displayMetrics.widthPixels, res.getDimensionPixelSize(R.dimen.volt_form_max_width))
        dialog.window?.setLayout(width, ViewGroup.LayoutParams.WRAP_CONTENT)
        return dialog
    }

    private fun say(form: LinearLayout, text: CharSequence, gap: Int) = TextView(form.context).apply {
        this.text = text
        setTextAppearance(R.style.Volt_TextAppearance_Label)
        form.addView(this, row(form, gap))
    }

    private fun dress(view: TextView, background: Int) = view.run {
        setBackgroundResource(background)
        gravity = Gravity.CENTER_VERTICAL or Gravity.START
        minHeight = resources.getDimensionPixelSize(R.dimen.volt_form_field_height)
        val side = resources.getDimensionPixelSize(R.dimen.volt_space_l)
        val edge = resources.getDimensionPixelSize(R.dimen.volt_space_m)
        setPadding(side, edge, side, edge)
    }

    private fun row(form: LinearLayout, gap: Int = R.dimen.volt_form_label_gap) = LinearLayout.LayoutParams(
        ViewGroup.LayoutParams.MATCH_PARENT,
        ViewGroup.LayoutParams.WRAP_CONTENT,
    ).apply { topMargin = form.resources.getDimensionPixelSize(gap) }
}
