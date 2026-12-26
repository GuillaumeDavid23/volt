package fr.hexoria.volt.app.ui

import android.graphics.Bitmap
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.CheckedTextView
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.Spinner
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.SwitchCompat
import androidx.appcompat.widget.Toolbar
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import app.organicmaps.R
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import fr.hexoria.volt.app.VoltGarageFragment
import fr.hexoria.volt.ev.trip.DestinationStay
import org.robolectric.shadows.ShadowDialog

/**
 * Alpha 6.1: the forms, and the screens that kept the look of Organic Maps longest. Layouts only where the fragment
 * needs the map engine, with fixture texts.
 */
internal object VoltA61FormScenes {
    fun scenes(): List<Pair<String, (AppCompatActivity) -> Bitmap>> = listOf(
        "f01-options-trajet" to ::routeOptions,
        "f02-stockage" to ::storage,
        "f03-lieu-modifier" to ::editPlace,
        "f04-liste-reglages" to ::listSettings,
        "f05-nommer" to ::rename,
        "f06-tri" to ::sorting,
        "f07-destination" to { a ->
            VoltStayDialog.show(a, DestinationStay())
            shown(a)
        },
        "f08-vehicule-saisi" to { a -> garage(a) { it.askManual() } },
        "f08b-hybride-rechargeable-saisi" to { a ->
            garage(a) {
                it.askManual()
                val form = ShadowDialog.getLatestDialog()
                form.findViewById<Spinner>(R.id.volt_garage_manual_energy).setSelection(PLUG_IN)
            }
        },
        "f09-vehicule-modifier" to { a ->
            garage(a) { it.requireView().findViewById<View>(R.id.volt_garage_edit).performClick() }
        },
        "f10-cartes-manquantes" to ::missingMap,
        "f11-telecharger" to ::onMapDownloader,
        "f12-regions" to ::regions,
    )

    private fun shown(a: AppCompatActivity): Bitmap =
        VoltA45Fin2DialogsScreenshots().centered(a, ShadowDialog.getLatestDialog())

    private fun inflate(a: AppCompatActivity, layout: Int, parent: ViewGroup? = null): View =
        LayoutInflater.from(a).inflate(layout, parent, false)

    private fun routeOptions(a: AppCompatActivity): Bitmap {
        val root = inflate(a, R.layout.fragment_driving_options)
        root.findViewById<Toolbar>(R.id.toolbar).run {
            setTitle(R.string.driving_options_title)
            setNavigationIcon(androidx.appcompat.R.drawable.abc_ic_ab_back_material)
        }
        root.findViewById<SwitchCompat>(R.id.avoid_tolls_btn).isChecked = true
        root.findViewById<SwitchCompat>(R.id.volt_avoid_paris_btn).isChecked = true
        root.findViewById<RadioButton>(R.id.vehicle).isChecked = true
        listOf(R.id.avoid_steps_btn, R.id.avoid_difficult_trails_btn).forEach {
            (root.findViewById<View>(it).parent as View).visibility = View.GONE
        }
        return VoltScreenshots.screen(a, root, keepBackground = true)
    }

    private fun storage(a: AppCompatActivity): Bitmap {
        val root = inflate(a, R.layout.fragment_prefs_storage) as ViewGroup
        root.findViewById<TextView>(R.id.header).text = "Cartes téléchargées : 1,2 Go"
        val rows = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL }
        listOf("Mémoire interne", "Carte SD").forEachIndexed { i, name ->
            rows.addView(
                (inflate(a, R.layout.item_storage, rows) as CheckedTextView).apply {
                    text = "$name\n48 Go libres sur 128 Go\n/storage/emulated/$i"
                    isChecked = i == 0
                },
            )
        }
        root.removeView(root.findViewById(R.id.list))
        val side = a.resources.getDimensionPixelSize(R.dimen.volt_card_inset)
        rows.setPadding(side, 0, side, 0)
        rows.dividerDrawable = GradientDrawable().apply { setSize(0, side / 2) }
        rows.showDividers = LinearLayout.SHOW_DIVIDER_MIDDLE
        root.addView(rows)
        return VoltScreenshots.withToolbar(a, R.string.maps_storage, root)
    }

    /** The list of regions with its headers; null is a header, as the real adapter tells them apart. */
    private fun regions(a: AppCompatActivity): Bitmap {
        val rows = listOf(
            "Téléchargées" to null,
            "Oise" to "74 Mo",
            "Pas-de-Calais" to "118 Mo",
            "Somme" to "61 Mo",
            "Proches de vous" to null,
            "Nord" to "163 Mo",
            "Seine-Maritime" to "102 Mo",
        )
        val list = RecyclerView(a).apply {
            layoutManager = LinearLayoutManager(a)
            addItemDecoration(VoltCardRows(a, 1))
            adapter = object : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
                override fun getItemCount() = rows.size

                override fun getItemViewType(position: Int) = if (rows[position].second == null) 1 else 0

                override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
                    val layout = if (viewType == 1) R.layout.downloader_item_header else R.layout.downloader_item
                    return object : RecyclerView.ViewHolder(LayoutInflater.from(a).inflate(layout, parent, false)) {}
                }

                override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
                    val (name, size) = rows[position]
                    holder.itemView.findViewById<TextView>(if (size == null) R.id.title else R.id.name).text = name
                    holder.itemView.findViewById<TextView>(R.id.size)?.text = size
                    holder.itemView.findViewById<View>(R.id.found_name)?.visibility = View.GONE
                    holder.itemView.findViewById<TextView>(R.id.subtitle)?.text = "France"
                }
            }
        }
        return VoltScreenshots.withToolbar(a, R.string.download_maps, list)
    }

    private fun editPlace(a: AppCompatActivity): Bitmap {
        val root = inflate(a, R.layout.fragment_edit_bookmark)
        root.findViewById<Toolbar>(R.id.toolbar).setTitle(R.string.edit)
        root.findViewById<TextView>(R.id.et__bookmark_name).text = "Borne du marché"
        root.findViewById<TextView>(R.id.tv__bookmark_set).text = "Arrêts recharge"
        return VoltScreenshots.screen(a, root, keepBackground = true)
    }

    private fun listSettings(a: AppCompatActivity): Bitmap {
        val root = inflate(a, R.layout.fragment_bookmark_category_settings)
        root.findViewById<Toolbar>(R.id.toolbar).setTitle(R.string.edit)
        root.findViewById<TextView>(R.id.edit_list_name_view).text = "Arrêts recharge"
        return VoltScreenshots.screen(a, root, keepBackground = true)
    }

    private fun rename(a: AppCompatActivity): Bitmap {
        val view = inflate(a, R.layout.dialog_edit_text)
        view.findViewById<TextView>(R.id.tv__title).setText(R.string.bookmarks_create_new_group)
        view.findViewById<TextView>(R.id.et__input).setHint(R.string.name)
        legacyDialog(a).setView(view).setPositiveButton(R.string.volt_form_create, null)
            .setNegativeButton(R.string.cancel, null).show()
        return shown(a)
    }

    private fun sorting(a: AppCompatActivity): Bitmap {
        legacyDialog(a).setView(inflate(a, R.layout.dialog_sorting_types)).show()
        return shown(a)
    }

    private fun missingMap(a: AppCompatActivity): Bitmap {
        val view = inflate(a, R.layout.dialog_missed_map)
        view.findViewById<TextView>(R.id.tv__title).text = "Somme"
        view.findViewById<TextView>(R.id.tv__size).text = "42 Mo"
        view.findViewById<TextView>(R.id.tv__message).run {
            text = "Pour calculer cet itinéraire, il manque une carte."
            visibility = View.VISIBLE
        }
        legacyDialog(a).setTitle(R.string.download_maps).setView(view)
            .setPositiveButton(R.string.download, null).setNegativeButton(R.string.cancel, null).show()
        return shown(a)
    }

    private fun onMapDownloader(a: AppCompatActivity): Bitmap {
        val view = inflate(a, R.layout.onmap_downloader)
        view.visibility = View.VISIBLE
        view.findViewById<TextView>(R.id.downloader_parent).text = "France"
        view.findViewById<TextView>(R.id.downloader_title).text = "Somme"
        view.findViewById<TextView>(R.id.downloader_size).text = "42 Mo"
        val root = FrameLayout(a).apply {
            setBackgroundColor(ContextCompat.getColor(a, R.color.volt_preview_land))
            addView(
                view,
                FrameLayout.LayoutParams(-2, -2, Gravity.CENTER),
            )
        }
        return VoltScreenshots.screen(a, root, keepBackground = true)
    }

    private fun legacyDialog(a: AppCompatActivity) = MaterialAlertDialogBuilder(a, R.style.MwmTheme_AlertDialog)

    private fun garage(a: AppCompatActivity, open: (VoltGarageFragment) -> Unit): Bitmap {
        val container = FrameLayout(a).apply { id = View.generateViewId() }
        a.setContentView(container)
        val fragment = VoltGarageFragment()
        a.supportFragmentManager.beginTransaction().add(container.id, fragment).commitNow()
        open(fragment)
        return shown(a)
    }

    /** Row of the plug-in hybrid in volt_garage_energy_entries. */
    private const val PLUG_IN = 4
}
