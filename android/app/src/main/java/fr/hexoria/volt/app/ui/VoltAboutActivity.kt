package fr.hexoria.volt.app.ui

import android.os.Bundle
import android.text.method.LinkMovementMethod
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.fragment.app.Fragment
import app.organicmaps.BuildConfig
import app.organicmaps.R
import app.organicmaps.base.BaseToolbarActivity
import app.organicmaps.help.CopyrightFragment
import app.organicmaps.util.Utils

/** Settings > About VoltNav: identity, version, project links and the mandatory attributions. */
class VoltAboutActivity : VoltToolbarActivity() {
    override fun getFragmentClass(): Class<out Fragment> = VoltAboutFragment::class.java

    override fun getToolbarTitle(): Int = R.string.volt_cat_about
}

class VoltAboutFragment : Fragment() {
    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View =
        inflater.inflate(R.layout.volt_screen_about, container, false)

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        val version = listOf(BuildConfig.VERSION_NAME, BuildConfig.VOLT_COMMIT).filter(String::isNotEmpty)
        view.findViewById<TextView>(R.id.volt_version).text =
            getString(R.string.volt_about_version, version.joinToString(" · "))
        link(view, R.id.volt_source, R.string.volt_url_source)
        link(view, R.id.volt_upstream, R.string.volt_url_upstream)
        link(view, R.id.volt_osm, R.string.volt_url_osm)
        // © OpenStreetMap contributors and © Organic Maps, each with its link (map data licence).
        view.findViewById<TextView>(R.id.volt_about_attribution).movementMethod = LinkMovementMethod.getInstance()
        view.findViewById<View>(R.id.volt_licenses).setOnClickListener {
            (requireActivity() as BaseToolbarActivity).stackFragment(
                CopyrightFragment::class.java,
                getString(R.string.volt_about_licenses),
                null,
            )
        }
    }

    private fun link(root: View, id: Int, url: Int) {
        root.findViewById<View>(id).setOnClickListener { Utils.openUrl(requireActivity(), getString(url)) }
    }
}
