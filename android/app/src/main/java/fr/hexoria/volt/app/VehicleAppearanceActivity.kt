package fr.hexoria.volt.app

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.GridLayout
import android.widget.ImageView
import android.widget.TextView
import androidx.fragment.app.Fragment
import app.organicmaps.R
import com.google.android.material.switchmaterial.SwitchMaterial
import fr.hexoria.volt.app.ui.VoltToolbarActivity
import fr.hexoria.volt.app.ui.home.VoltMenuGrid
import fr.hexoria.volt.ev.ui.MarkerStyle
import fr.hexoria.volt.ev.ui.VehicleAppearance
import fr.hexoria.volt.ev.ui.VehicleColor

/** Settings > Navigation appearance: position marker style, color and halo, with a live preview. */
class VehicleAppearanceActivity : VoltToolbarActivity() {
    override fun getFragmentClass(): Class<out Fragment> = VehicleAppearanceFragment::class.java

    override fun getToolbarTitle(): Int = R.string.volt_nav_appearance_title
}

class VehicleAppearanceFragment : Fragment() {
    private lateinit var appearance: VehicleAppearance
    private lateinit var preview: VehicleMarkerView
    private lateinit var styleCar: View
    private lateinit var styleArrow: View
    private lateinit var halo: SwitchMaterial
    private val colorTiles = mutableMapOf<VehicleColor, View>()

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View =
        inflater.inflate(R.layout.volt_fragment_vehicle_appearance, container, false)

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        appearance = VehicleAppearanceStore.load(requireContext())

        preview = view.findViewById(R.id.volt_preview)
        preview.showMap = true

        styleCar = view.findViewById(R.id.volt_style_car)
        styleArrow = view.findViewById(R.id.volt_style_arrow)
        styleCar.setOnClickListener { update(appearance.copy(style = MarkerStyle.CAR)) }
        styleArrow.setOnClickListener { update(appearance.copy(style = MarkerStyle.ARROW)) }

        val grid = view.findViewById<GridLayout>(R.id.volt_colors)
        // Two columns once large text would split « électrique » in three narrow tiles.
        grid.columnCount = VoltMenuGrid.columns(resources.configuration).coerceAtLeast(2)
        val inflater = LayoutInflater.from(requireContext())
        for (color in VehicleColor.entries) {
            val tile = inflater.inflate(R.layout.volt_item_vehicle_color, grid, false)
            tile.findViewById<TextView>(R.id.volt_swatch_name).setText(colorName(color))
            tile.setOnClickListener { update(appearance.copy(color = color)) }
            grid.addView(tile)
            colorTiles[color] = tile
        }

        halo = view.findViewById(R.id.volt_halo)
        halo.isChecked = appearance.halo
        halo.setOnCheckedChangeListener { _, checked -> update(appearance.copy(halo = checked)) }
        view.findViewById<View>(R.id.volt_halo_row).setOnClickListener { halo.toggle() }

        render(animate = false)
    }

    private fun update(value: VehicleAppearance) {
        if (value == appearance) return
        appearance = value
        VehicleAppearanceStore.save(requireContext(), value)
        render(animate = true)
    }

    private fun render(animate: Boolean) {
        preview.setAppearance(appearance, animate)
        styleCar.isSelected = appearance.style == MarkerStyle.CAR
        styleArrow.isSelected = appearance.style == MarkerStyle.ARROW
        val selected = getString(R.string.volt_selected)
        for ((color, tile) in colorTiles) {
            val isSelected = color == appearance.color
            tile.isSelected = isSelected
            tile.findViewById<ImageView>(R.id.volt_swatch_check).visibility =
                if (isSelected) View.VISIBLE else View.INVISIBLE
            tile.findViewById<VehicleMarkerView>(R.id.volt_swatch)
                .setAppearance(VehicleAppearance(appearance.style, color, halo = false), animate = false)
            val name = getString(colorName(color))
            tile.contentDescription = if (isSelected) "$name, $selected" else name
        }
        if (halo.isChecked != appearance.halo) halo.isChecked = appearance.halo
    }

    companion object {
        @JvmStatic
        fun styleName(style: MarkerStyle): Int = when (style) {
            MarkerStyle.CAR -> R.string.volt_marker_car
            MarkerStyle.ARROW -> R.string.volt_marker_arrow
        }

        @JvmStatic
        fun colorName(color: VehicleColor): Int = when (color) {
            VehicleColor.ELECTRIC_BLUE -> R.string.volt_color_electric_blue
            VehicleColor.WHITE -> R.string.volt_color_white
            VehicleColor.BLACK -> R.string.volt_color_black
            VehicleColor.GRAY -> R.string.volt_color_gray
            VehicleColor.RED -> R.string.volt_color_red
            VehicleColor.GREEN -> R.string.volt_color_green
            VehicleColor.YELLOW -> R.string.volt_color_yellow
            VehicleColor.ORANGE -> R.string.volt_color_orange
            VehicleColor.VIOLET -> R.string.volt_color_violet
        }
    }
}
