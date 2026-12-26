package fr.hexoria.volt.app.onboarding

import android.Manifest.permission.ACCESS_COARSE_LOCATION
import android.Manifest.permission.ACCESS_FINE_LOCATION
import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.view.View
import android.widget.Button
import android.widget.ImageView
import android.widget.TextView
import androidx.activity.OnBackPressedCallback
import androidx.activity.SystemBarStyle
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.view.isInvisible
import androidx.core.view.isVisible
import app.organicmaps.DownloadResourcesLegacyActivity
import app.organicmaps.MwmApplication
import app.organicmaps.R
import app.organicmaps.base.BaseMwmFragmentActivity
import app.organicmaps.downloader.DownloaderActivity
import app.organicmaps.sdk.location.LocationUtils
import com.google.android.material.progressindicator.LinearProgressIndicator
import fr.hexoria.volt.app.VoltGarage
import fr.hexoria.volt.app.VoltGarageActivity
import fr.hexoria.volt.app.maps.VoltNearbyMapsActivity
import fr.hexoria.volt.app.testers.TesterStore
import fr.hexoria.volt.app.testers.VoltTesterActivity
import fr.hexoria.volt.app.testers.VoltTesters
import fr.hexoria.volt.app.ui.VoltInsets
import fr.hexoria.volt.app.ui.VoltVehiclePicker
import fr.hexoria.volt.ev.onboarding.FirstRunState
import fr.hexoria.volt.ev.onboarding.FirstRunStep
import fr.hexoria.volt.ev.places.PackRegions

/** One screen, one question, one main button: presentation, vehicle, maps, then the map ([VoltFirstRun]). */
class VoltFirstRunActivity : BaseMwmFragmentActivity() {
    private var locationRefused = false

    private val location = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { granted ->
        VoltFirstRun.locationAsked()
        if (granted.values.any { it }) {
            findNearbyMaps()
        } else {
            locationRefused = true
            show()
        }
    }

    private val back = object : OnBackPressedCallback(false) {
        override fun handleOnBackPressed() {
            state().back(facts())?.let { VoltFirstRun.save(this@VoltFirstRunActivity, it) }
            show()
        }
    }

    override fun getStatusBarStyle(): SystemBarStyle = SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT)

    override fun onSafeCreate(savedInstanceState: Bundle?) {
        super.onSafeCreate(savedInstanceState)
        locationRefused = savedInstanceState?.getBoolean(KEY_REFUSED) == true
        setContentView(R.layout.volt_first_run)
        VoltInsets.wholeScreen(findViewById(R.id.volt_first_run_root))
        findViewById<View>(R.id.volt_first_run_back).setOnClickListener { back.handleOnBackPressed() }
        onBackPressedDispatcher.addCallback(this, back)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putBoolean(KEY_REFUSED, locationRefused)
    }

    /** Also the return from the tester, garage and maps screens: what they changed decides what comes next. */
    override fun onResume() {
        super.onResume()
        if (isFinishing) return
        val step = state().screen(facts())
        if (step == FirstRunStep.WELCOME && VoltTesters.tester(this)) answered() else show()
    }

    private fun state(): FirstRunState = VoltFirstRun.state(this)

    private fun facts() = VoltFirstRun.facts(this)

    private fun answered() {
        VoltFirstRun.save(this, state().next(facts()))
        show()
    }

    private fun show() {
        val step = state().screen(facts()) ?: return openMap()
        if (step == FirstRunStep.MAPS && VoltFirstRun.downloadAsked(this)) return answered()
        val (at, count) = state().progress(facts())
        findViewById<LinearProgressIndicator>(R.id.volt_first_run_progress).run {
            isInvisible = count == 1
            max = count
            setProgressCompat(at, true)
            contentDescription = getString(R.string.volt_first_run_progress, at, count)
        }
        back.isEnabled = at > 1
        findViewById<View>(R.id.volt_first_run_back).isInvisible = at == 1
        when (step) {
            FirstRunStep.WELCOME -> welcome()
            FirstRunStep.VEHICLE -> vehicle()
            FirstRunStep.MAPS -> maps()
        }
    }

    private fun welcome() {
        // A profile made without joining the programme leaves the invitation on offer.
        val testers = VoltTesters.allowed && !VoltTesters.tester(this)
        val account = VoltTesters.enrolled(this)
        page(
            R.drawable.volt_splash_mark,
            getString(R.string.volt_first_run_title),
            getString(R.string.volt_first_run_text),
            note = getString(R.string.volt_first_run_privacy).takeIf { VoltFirstRun.sharesNothing(this) },
        )
        main(
            if (testers &&
                !account
            ) {
                R.string.volt_first_run_no_account
            } else {
                R.string.volt_first_run_start
            },
        ) { answered() }
        second(R.string.volt_first_run_invited.takeIf { testers }) {
            startActivity(VoltTesterActivity.intent(this).putExtra(VoltTesterActivity.EXTRA_FIRST_RUN, true))
        }
    }

    private fun vehicle() {
        val chosen = VoltGarage.selected(this)
        page(
            R.drawable.ic_volt_car,
            chosen?.nameOnScreen ?: getString(R.string.volt_welcome_vehicle_title),
            getString(
                if (chosen ==
                    null
                ) {
                    R.string.volt_first_run_vehicle_text
                } else {
                    R.string.volt_first_run_vehicle_chosen
                },
            ),
        )
        if (chosen == null) {
            main(R.string.volt_welcome_vehicle_choose) { pickVehicle() }
            second(R.string.volt_welcome_vehicle_later) { answered() }
        } else {
            main(R.string.volt_first_run_continue) { answered() }
            second(R.string.volt_first_run_vehicle_other) { pickVehicle() }
        }
    }

    private fun pickVehicle(): View = VoltVehiclePicker.show(
        this,
        onPicked = { build ->
            VoltGarage.update(this) { it.put(build(it)) }
            show()
        },
        onManual = { startActivity(VoltGarageActivity.intent(this)) },
        onTurned = { (it as VoltFirstRunActivity).pickVehicle() },
    )

    private fun maps() {
        val others = VoltFirstRun.anyMap()
        val proposed = TesterStore(this).departments.joinToString(", ") { PackRegions.name("FR-$it") }
        page(
            R.drawable.ic_volt_set_offline,
            getString(R.string.volt_first_run_maps_title),
            when {
                proposed.isNotEmpty() -> getString(R.string.volt_first_run_maps_proposed, proposed)
                locationRefused -> getString(R.string.volt_first_run_maps_refused)
                else -> getString(R.string.volt_first_run_maps_text)
            },
            if (others) getString(R.string.volt_first_run_maps_other) else null,
        )
        if (proposed.isNotEmpty()) {
            // The position is not needed for these: the next screen asks for it, for the maps around.
            main(R.string.volt_first_run_maps_see) { startActivity(VoltNearbyMapsActivity.firstRunIntent(this)) }
        } else if (locationRefused) {
            main(R.string.volt_first_run_maps_list) { startActivity(Intent(this, DownloaderActivity::class.java)) }
        } else {
            main(R.string.volt_first_run_maps_find) {
                if (LocationUtils.checkLocationPermission(this)) {
                    findNearbyMaps()
                } else {
                    location.launch(arrayOf(ACCESS_COARSE_LOCATION, ACCESS_FINE_LOCATION))
                }
            }
        }
        second(if (others) R.string.volt_first_run_continue else R.string.volt_welcome_vehicle_later) {
            VoltFirstRun.locationLater = !LocationUtils.checkLocationPermission(this)
            answered()
        }
    }

    private fun findNearbyMaps() {
        MwmApplication.from(this).locationHelper.start()
        startActivity(VoltNearbyMapsActivity.firstRunIntent(this))
    }

    private fun page(icon: Int, title: String, text: String, note: String? = null) {
        val brand = icon == R.drawable.volt_splash_mark
        val picture = resources.getBoolean(R.bool.volt_first_run_picture)
        findViewById<View>(R.id.volt_first_run_preview).isVisible = picture && brand
        findViewById<View>(R.id.volt_first_run_mark).isVisible = picture && brand
        findViewById<ImageView>(R.id.volt_first_run_icon).run {
            isVisible = picture && !brand
            if (!brand) setImageResource(icon)
        }
        findViewById<TextView>(R.id.volt_first_run_title).text = title
        findViewById<TextView>(R.id.volt_first_run_text).text = text
        findViewById<TextView>(R.id.volt_first_run_note).run {
            this.text = note
            isVisible = note != null
        }
    }

    private fun main(label: Int, click: () -> Unit) = button(R.id.volt_first_run_main, label, click)

    private fun second(label: Int?, click: () -> Unit) = button(R.id.volt_first_run_second, label, click)

    private fun button(id: Int, label: Int?, click: () -> Unit) = findViewById<Button>(id).run {
        isVisible = label != null
        label?.let(::setText)
        setOnClickListener { click() }
    }

    private fun openMap() {
        VoltFirstRun.finish(this)
        VoltFirstRun.mapOpened(this)
        startActivity(Intent(Intent.ACTION_MAIN).setClass(this, DownloadResourcesLegacyActivity::class.java))
        finish()
    }

    private companion object {
        const val KEY_REFUSED = "location_refused"
    }
}
