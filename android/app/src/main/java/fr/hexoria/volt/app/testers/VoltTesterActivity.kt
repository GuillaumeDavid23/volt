package fr.hexoria.volt.app.testers

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.CompoundButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.annotation.DrawableRes
import androidx.core.view.isVisible
import androidx.fragment.app.Fragment
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import app.organicmaps.BuildConfig
import app.organicmaps.MwmActivity
import app.organicmaps.R
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.textfield.TextInputLayout
import fr.hexoria.volt.app.VoltGarageActivity
import fr.hexoria.volt.app.VoltVehicleActivity
import fr.hexoria.volt.app.maps.VoltNearbyMapsActivity
import fr.hexoria.volt.app.onboarding.VoltFirstRun
import fr.hexoria.volt.app.onboarding.VoltFirstRunActivity
import fr.hexoria.volt.app.telemetry.TelemetryPrefs
import fr.hexoria.volt.app.ui.VoltToolbarActivity
import fr.hexoria.volt.app.update.VoltUpdates
import fr.hexoria.volt.app.update.VoltUpdatesActivity
import fr.hexoria.volt.ev.telemetry.ConsentLevel
import fr.hexoria.volt.ev.testers.ReportMarker
import fr.hexoria.volt.ev.testers.SentReport
import fr.hexoria.volt.ev.testers.TesterCode
import fr.hexoria.volt.ev.testers.TesterMission
import fr.hexoria.volt.ev.testers.TesterProfile
import fr.hexoria.volt.ev.testers.TesterReply
import fr.hexoria.volt.ev.testers.UsernameRules
import java.text.DateFormat
import java.util.Date

/** The private tester programme: joining with an invitation, choosing what is shared, then the tester's own space. */
class VoltTesterActivity : VoltToolbarActivity() {
    override fun getFragmentClass(): Class<out Fragment> = VoltTesterFragment::class.java

    override fun getToolbarTitle(): Int = R.string.volt_testers_title

    /** App closed: the splash loads the maps first, then has to come back here, not to the map. */
    override fun prepareIntentForCoreRestart(intent: Intent, savedInstanceState: Bundle?) {
        intent.putExtra(EXTRA_AFTER_SPLASH, true)
    }

    companion object {
        internal const val EXTRA_SHARE = "share"
        private const val EXTRA_AFTER_SPLASH = "volt_testers_after_splash"

        /** An invitation or a message of the programme opened the app, which was closed (SplashActivity). */
        @JvmStatic
        fun waitsBehindSplash(intent: Intent): Boolean = intent.getBooleanExtra(EXTRA_AFTER_SPLASH, false)

        /** Opened by the first run, which offers the vehicle and the maps itself: joining goes back to it. */
        internal const val EXTRA_FIRST_RUN = "first_run"

        fun intent(context: Context): Intent = Intent(context, VoltTesterActivity::class.java)

        /** Only what is shared: also for a profile outside the programme. */
        fun shareIntent(context: Context): Intent = intent(context).putExtra(EXTRA_SHARE, true)
    }
}

@Suppress("TooManyFunctions", "LargeClass")
class VoltTesterFragment : Fragment() {
    internal enum class Page(val id: Int) {
        JOIN(R.id.volt_testers_join),
        CODE(R.id.volt_profile_code_page),
        SHARE(R.id.volt_testers_share),
        START(R.id.volt_testers_start),
        HOME(R.id.volt_testers_home),
    }

    /** Survives a rotation: the server gives a transfer code once. */
    class Transfer : ViewModel() {
        internal val code = MutableLiveData<String?>()
    }

    private lateinit var store: TesterStore
    private lateinit var page: Page
    private lateinit var name: UsernameField
    private val transfer by lazy { ViewModelProvider(this)[Transfer::class.java] }
    private val recovery by lazy { ViewModelProvider(this)[RecoveryCodePage.Shown::class.java] }

    /** « My sharing » opened from the tester's page goes back to it. */
    private val back = object : OnBackPressedCallback(false) {
        override fun handleOnBackPressed() {
            view?.let { show(it, Page.HOME) }
        }
    }
    private val onlyShare: Boolean
        get() = activity?.intent?.getBooleanExtra(VoltTesterActivity.EXTRA_SHARE, false) == true
    private val firstRun: Boolean
        get() = activity?.intent?.getBooleanExtra(VoltTesterActivity.EXTRA_FIRST_RUN, false) == true

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View =
        inflater.inflate(R.layout.volt_screen_testers, container, false)

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        val ctx = requireContext()
        store = TesterStore(ctx)
        bindJoin(view)
        RecoveryCodePage.bind(view, recovery) { show(view, afterName()) }
        bindShare(view)
        bindStart(view)
        bindHome(view)
        page = firstPage(ctx)
        // The code does not outlive the process: there is then nothing to show.
        savedInstanceState?.getString(KEY_PAGE)?.let(Page::valueOf)?.takeIf { it != Page.CODE }?.let { page = it }
        if (recovery.code != null) page = Page.CODE
        if (savedInstanceState == null && !VoltTesters.leaving(ctx)) readLink(view)
        requireActivity().onBackPressedDispatcher.addCallback(viewLifecycleOwner, back)
        transfer.code.observe(viewLifecycleOwner) { it?.let(::showTransfer) }
        show(view, page)
        // Asked before a rotation, the answer comes to the next screen: this code is given once.
        recovery.given.observe(viewLifecycleOwner) { if (it != null && page != Page.CODE) show(view, Page.CODE) }
    }

    private fun firstPage(ctx: Context) = when {
        VoltTesters.leaving(ctx) || store.accessEnded -> Page.HOME
        onlyShare && VoltTesters.active(ctx) -> Page.SHARE
        store.user?.suspension != null -> Page.HOME
        !VoltTesters.tester(ctx) || VoltTesters.nameless(ctx) -> Page.JOIN
        !store.welcomed || TelemetryPrefs(ctx).levelsOutdated -> Page.SHARE
        else -> Page.HOME
    }

    /** Sharing first for whoever has just joined; a tester of an earlier version only had a name to choose. */
    private fun afterName() = when {
        !VoltTesters.tester(requireContext()) -> Page.JOIN

        // the name was taken, the invitation refused
        store.welcomed -> Page.HOME

        else -> Page.SHARE
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        if (::page.isInitialized) outState.putString(KEY_PAGE, page.name)
    }

    override fun onResume() {
        super.onResume()
        when (page) {
            Page.HOME -> view?.let(::fillHome)

            // A profile may have been made meanwhile, or recovered with its place in the programme.
            Page.JOIN -> view?.let { v ->
                val inside = VoltTesters.tester(v.context) && !VoltTesters.nameless(v.context)
                if (inside) show(v, firstPage(v.context)) else fillJoin(v)
            }

            else -> Unit
        }
    }

    internal fun show(view: View, p: Page) {
        page = p
        back.isEnabled =
            p == Page.SHARE && !onlyShare && !firstRun && store.welcomed && VoltTesters.tester(view.context)
        Page.entries.forEach { view.findViewById<View>(it.id).isVisible = it == p }
        (view as ScrollView).scrollTo(0, 0)
        fillOldRequest(view)
        when (p) {
            Page.JOIN -> fillJoin(view)

            Page.CODE -> RecoveryCodePage.fill(view, recovery)

            Page.SHARE -> fillShare(view)

            Page.HOME -> {
                fillHome(view)
                refresh(view)
            }

            else -> Unit
        }
    }

    /** Asked with an earlier access: a new one neither carries it on nor cancels it. */
    private fun fillOldRequest(view: View) {
        view.findViewById<View>(R.id.volt_old_request).isVisible =
            store.oldRequest && (page == Page.JOIN || page == Page.HOME)
        view.findViewById<TextView>(R.id.volt_old_request_text).text =
            getString(R.string.volt_old_request, VoltDataDeletion.CONTACT)
        view.findViewById<View>(R.id.volt_old_request_write).setOnClickListener {
            VoltDataDeletion.write(requireActivity())
        }
        view.findViewById<View>(R.id.volt_old_request_done).setOnClickListener {
            confirm(R.string.volt_old_request_done, R.string.volt_old_request_confirm) {
                store.oldRequest = false
                this.view?.let(::fillOldRequest)
            }
        }
    }

    // ---- joining ---------------------------------------------------------------------------------------------------

    private fun fillJoin(view: View) {
        // The profile already says who it is.
        val known = VoltTesters.active(view.context)
        fun show(shown: Boolean, vararg ids: Int) = ids.forEach { view.findViewById<View>(it).isVisible = shown }
        show(!known, R.id.volt_testers_email_label, R.id.volt_testers_email_box)
        show(!known, R.id.volt_testers_age, R.id.volt_testers_profile)
        show(!VoltProfiles.named(view.context), R.id.volt_testers_name_label, R.id.volt_testers_name_box)
        // A tester of a version that did not ask for a name: only the name is missing.
        val naming = VoltTesters.nameless(view.context)
        show(!naming, R.id.volt_testers_code_label, R.id.volt_testers_code_box)
        view.findViewById<TextView>(R.id.volt_testers_join_title)
            .setText(if (naming) R.string.volt_profile_name_title else R.string.volt_testers_join_title)
        view.findViewById<TextView>(R.id.volt_testers_join_intro)
            .setText(if (naming) R.string.volt_profile_name_intro else R.string.volt_testers_join_intro)
        // Whoever came by the link has the code: nothing to explain.
        view.findViewById<View>(R.id.volt_testers_join_what).isVisible =
            !naming && value(view, R.id.volt_testers_code).isEmpty()
        if (view.findViewById<View>(R.id.volt_testers_enter).isEnabled) busy(view, false)
    }

    /** The invitation link opened the app: the code is filled in, joining stays the tester's decision. */
    private fun readLink(view: View) {
        val a = activity ?: return
        val link = a.intent?.data ?: return
        // Read once: going back or rotating does not bring the code again.
        a.intent = Intent(a.intent).setData(null)
        if (VoltTesters.tester(a)) {
            toast(R.string.volt_testers_already)
            return
        }
        // The page's button cannot put a fragment in its link: it gives the code beside it.
        val given = link.encodedFragment ?: a.intent.getStringExtra("code")
        val code = TesterCode.fromLink(link.scheme, link.host, link.path, given)
        if (code != null) store.departments = TesterCode.departments(given)
        if (code == null) error(view, R.string.volt_testers_error_code) else text(view, R.id.volt_testers_code, code)
        page = Page.JOIN
    }

    private fun text(view: View, id: Int, code: String) {
        view.findViewById<TextView>(id).text = TesterCode.show(code)
    }

    private fun bindJoin(view: View) {
        name = UsernameField(
            view.findViewById(R.id.volt_testers_name_box),
            view.findViewById(R.id.volt_testers_name),
            R.string.volt_testers_name_help,
            R.string.volt_testers_name_taken,
        )
        view.findViewById<View>(R.id.volt_testers_enter).setOnClickListener { join(view) }
        view.findViewById<View>(R.id.volt_testers_profile).setOnClickListener {
            startActivity(VoltProfileActivity.intent(it.context))
        }
        for (id in listOf(R.id.volt_testers_notice, R.id.volt_share_notice)) {
            view.findViewById<View>(id).setOnClickListener {
                VoltDataDeletion.openLink(requireActivity(), PRIVACY_URL)
            }
        }
    }

    private fun value(view: View, id: Int) = view.findViewById<TextView>(id).text.toString().trim()

    private fun join(view: View) {
        val app = requireContext().applicationContext
        val naming = VoltTesters.nameless(app)
        val code = TesterCode.normalize(value(view, R.id.volt_testers_code))
        // The whole link pasted in the field names the maps too.
        TesterCode.departments(value(view, R.id.volt_testers_code)).ifEmpty { null }?.let { store.departments = it }
        // Empty, the server says whether it is needed: a code for changing phones finds the name of its owner.
        val typed = name.typed.takeIf { !VoltProfiles.named(app) }.orEmpty()
        val email = value(view, R.id.volt_testers_email)
        name.settle()
        fieldError(
            view,
            R.id.volt_testers_code_box,
            R.string.volt_testers_error_code.takeIf { code == null && !naming },
        )
        error(view, null)
        if (code == null && !naming) return
        if ((typed.isNotEmpty() || naming) && !UsernameRules.wellFormed(typed)) return name.say("bad_username")
        val known = VoltTesters.active(app)
        val age15 = view.findViewById<CompoundButton>(R.id.volt_testers_age).isChecked
        if (!known && !age15) {
            error(view, R.string.volt_testers_error_age)
            return
        }
        busy(view, true)
        VoltTesters.background({
            if (known) VoltProfiles.enter(app, typed, code) else VoltProfiles.enroll(app, code!!, typed, email, age15)
        }) { answer ->
            answer.recoveryCode?.let { recovery.code = it }
            this.view?.let { entered(it, answer.reply) }
        }
    }

    private fun entered(view: View, reply: TesterReply) {
        busy(view, false)
        // Let in without the name, which was refused or not saved: only the name is asked for again.
        if (VoltTesters.nameless(view.context)) show(view, Page.JOIN)
        when {
            reply is TesterReply.Refused && reply.error in UsernameField.ERRORS -> name.say(reply.error)
            reply is TesterReply.Refused -> error(view, refusal(reply.error))
            reply == TesterReply.Unreachable -> error(view, R.string.volt_testers_error_network)
            VoltTesters.nameless(view.context) -> Unit
            else -> show(view, if (recovery.code != null) Page.CODE else afterName())
        }
    }

    private fun busy(view: View, busy: Boolean) = view.findViewById<TextView>(R.id.volt_testers_enter).run {
        isEnabled = !busy
        val label = if (VoltTesters.nameless(context)) R.string.volt_profile_save else R.string.volt_testers_join
        setText(if (busy) R.string.volt_testers_joining else label)
    }

    private fun fieldError(view: View, id: Int, text: Int?) {
        view.findViewById<TextInputLayout>(id).error = text?.let(::getString)
    }

    private fun error(view: View, text: Int?) = view.findViewById<TextView>(R.id.volt_testers_error).run {
        isVisible = text != null
        text?.let { setText(it) }
    }

    private fun refusal(error: String): Int = when (error) {
        "expired" -> R.string.volt_testers_error_expired
        "used_up", "revoked" -> R.string.volt_testers_error_used
        "too_many_devices" -> R.string.volt_testers_error_devices
        "too_many" -> R.string.volt_testers_error_many
        "age_required" -> R.string.volt_testers_error_age
        "suspended" -> R.string.volt_suspended_title
        "bad_email" -> R.string.volt_testers_error_email
        else -> R.string.volt_testers_error_code
    }

    // ---- sharing ---------------------------------------------------------------------------------------------------

    private fun fillShare(view: View) {
        val chosen = VoltTesters.levels(view.context)
        SWITCHES.forEach { (level, id) -> view.findViewById<CompoundButton>(id).isChecked = level in chosen }
        view.findViewById<CompoundButton>(R.id.volt_share_wifi).isChecked = TelemetryPrefs(view.context).wifiOnly
        view.findViewById<TextView>(R.id.volt_share_keep).text =
            getString(R.string.volt_testers_share_keep, RETENTION_DAYS)
        saveLabel(view)
    }

    private fun selected(view: View) = SWITCHES.filterValues { view.findViewById<CompoundButton>(it).isChecked }.keys

    private fun saveLabel(view: View) = view.findViewById<TextView>(R.id.volt_share_save).setText(
        if (selected(view).isEmpty()) R.string.volt_testers_share_none else R.string.volt_testers_share_save,
    )

    private fun bindShare(view: View) {
        SWITCHES.values.forEach { id ->
            view.findViewById<CompoundButton>(id).setOnCheckedChangeListener { _, _ -> saveLabel(view) }
        }
        view.findViewById<View>(R.id.volt_share_more).setOnClickListener {
            it.isVisible = false
            view.findViewById<View>(R.id.volt_share_detail).isVisible = true
        }
        // The kept trips come from the energy level: one cannot be on without the other.
        val energy = view.findViewById<CompoundButton>(R.id.volt_share_energy)
        val corpus = view.findViewById<CompoundButton>(R.id.volt_share_corpus)
        energy.setOnCheckedChangeListener { _, on ->
            if (!on) corpus.isChecked = false
            corpus.isEnabled = on
            saveLabel(view)
        }
        corpus.isEnabled = energy.isChecked
        view.findViewById<View>(R.id.volt_share_save).setOnClickListener {
            val new = selected(view)
            if ((VoltTesters.levels(view.context) - new).isEmpty()) return@setOnClickListener share(view, new, false)
            MaterialAlertDialogBuilder(view.context)
                .setTitle(R.string.volt_testers_withdraw_title)
                .setMessage(R.string.volt_testers_withdraw_text)
                .setPositiveButton(R.string.volt_testers_withdraw_erase) { _, _ -> share(view, new, true) }
                .setNegativeButton(R.string.volt_testers_withdraw_keep) { _, _ -> share(view, new, false) }
                .show()
        }
    }

    private fun share(view: View, levels: Set<ConsentLevel>, erase: Boolean) {
        TelemetryPrefs(view.context).wifiOnly = view.findViewById<CompoundButton>(R.id.volt_share_wifi).isChecked
        VoltTesters.setLevels(view.context, levels, erase)
        when {
            onlyShare -> activity?.finish()

            firstRun -> {
                store.welcomed = true
                activity?.finish()
            }

            // Joined from a link before the first run: the same vehicle and maps screens as from the first run.
            !store.welcomed && !VoltFirstRun.state(requireContext()).finished -> {
                store.welcomed = true
                startActivity(Intent(requireContext(), VoltFirstRunActivity::class.java))
                activity?.finish()
            }

            else -> show(view, if (store.welcomed) Page.HOME else Page.START)
        }
    }

    // ---- first steps -----------------------------------------------------------------------------------------------

    private fun row(row: View, @DrawableRes icon: Int, title: Int, text: Int, click: (Context) -> Unit): View =
        row.apply {
            fillRow(this, icon, getString(title), getString(text))
            setOnClickListener { click(it.context) }
        }

    private fun fillRow(row: View, @DrawableRes icon: Int, title: String, text: String) {
        row.findViewById<ImageView>(android.R.id.icon).setImageResource(icon)
        row.findViewById<TextView>(android.R.id.title).text = title
        row.findViewById<TextView>(android.R.id.summary).text = text
    }

    private fun bindStart(view: View) {
        row(
            view.findViewById(R.id.volt_start_vehicle),
            R.drawable.ic_volt_set_vehicle,
            R.string.volt_testers_start_vehicle,
            R.string.volt_testers_start_vehicle_text,
        ) { startActivity(VoltGarageActivity.intent(it)) }
        row(
            view.findViewById(R.id.volt_start_maps),
            R.drawable.ic_volt_set_offline,
            R.string.volt_testers_start_maps,
            R.string.volt_testers_start_maps_text,
        ) { startActivity(VoltNearbyMapsActivity.intent(it)) }
        row(
            view.findViewById(R.id.volt_start_obd),
            R.drawable.ic_volt_set_connectivity,
            R.string.volt_testers_start_obd,
            R.string.volt_testers_start_obd_text,
        ) { startActivity(VoltVehicleActivity.intent(it, VoltVehicleActivity.Section.OBD)) }
        view.findViewById<View>(R.id.volt_start_done).setOnClickListener {
            store.welcomed = true
            startActivity(
                Intent(it.context, MwmActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP),
            )
            activity?.finish()
        }
    }

    // ---- the tester's space ----------------------------------------------------------------------------------------

    private fun bindHome(view: View) {
        view.findViewById<View>(R.id.volt_home_report).setOnClickListener {
            startActivity(VoltReportActivity.intent(it.context))
        }
        view.findViewById<View>(R.id.volt_home_rejoin).setOnClickListener { show(view, Page.JOIN) }
        row(
            view.findViewById(R.id.volt_home_profile),
            R.drawable.ic_volt_edit,
            R.string.volt_profile_title,
            R.string.volt_profile_name_offer,
        ) { startActivity(VoltProfileActivity.intent(it)) }
        row(
            view.findViewById(R.id.volt_home_updates),
            R.drawable.ic_volt_set_offline,
            R.string.volt_testers_updates,
            if (VoltUpdates.allowed) R.string.volt_testers_updates_text else R.string.volt_testers_updates_play,
        ) { startActivity(if (VoltUpdates.allowed) VoltUpdatesActivity.intent(it) else playListing()) }
        row(
            view.findViewById(R.id.volt_home_transfer),
            R.drawable.ic_volt_set_link,
            R.string.volt_testers_transfer,
            R.string.volt_testers_transfer_text,
        ) { askTransfer() }
        row(
            view.findViewById(R.id.volt_home_export),
            R.drawable.ic_volt_set_privacy,
            R.string.volt_testers_export,
            R.string.volt_testers_export_text,
        ) { VoltDataExport.share(this, ::fillAgain) }
        row(
            view.findViewById(R.id.volt_home_erase_telemetry),
            R.drawable.ic_volt_p2ui_close,
            R.string.volt_testers_erase_telemetry,
            R.string.volt_testers_erase_telemetry_summary,
        ) {
            confirm(R.string.volt_testers_erase_telemetry, R.string.volt_testers_erase_telemetry_text) { app ->
                VoltTesters.eraseTelemetry(app) { finished(app, it, R.string.volt_testers_telemetry_erased) }
                view?.let(::fillHome) // the sharing has stopped already
            }
        }
        row(
            view.findViewById(R.id.volt_home_quit),
            R.drawable.ic_volt_p2ui_close,
            R.string.volt_testers_quit,
            R.string.volt_testers_quit_summary,
        ) {
            confirm(R.string.volt_testers_quit, R.string.volt_testers_quit_text) { app ->
                VoltTesters.leaveProgramme(app) { left ->
                    finished(app, left, R.string.volt_testers_left, R.string.volt_withdraw_waiting_quit)
                    if (left) activity?.finish()
                }
            }
        }
        listOf(R.id.volt_home_erase_telemetry, R.id.volt_home_quit, R.id.volt_home_leave)
            .forEach { erasing(view.findViewById(it)) }
    }

    /** Leaving alone exists only for who has a profile to keep; else the last row says that everything goes. */
    private fun fillLeaving(view: View, ended: Boolean) {
        val named = store.user?.username != null
        view.findViewById<View>(R.id.volt_home_quit).isVisible = named && !ended
        view.findViewById<View>(R.id.volt_home_erase_telemetry).isVisible = !ended
        val title = if (named) R.string.volt_testers_delete_profile else R.string.volt_testers_leave
        val text = if (named) R.string.volt_testers_delete_profile_text else R.string.volt_testers_leave_text
        view.findViewById<View>(R.id.volt_home_leave).run {
            findViewById<TextView>(android.R.id.title).setText(title)
            findViewById<View>(android.R.id.summary).isVisible = false
            setOnClickListener { confirm(title, text) { leave() } }
        }
    }

    /** The listing where Google Play shows « Update » and the release notes; a browser opens it without Play. */
    private fun playListing() = Intent(
        Intent.ACTION_VIEW,
        Uri.parse("https://play.google.com/store/apps/details?id=${BuildConfig.APPLICATION_ID}"),
    )

    /** On Google Play the server can only say that the installed version is defective: Play installs the next one. */
    private fun fillUpdates(view: View, profile: TesterProfile?) {
        if (VoltUpdates.allowed) return
        val defective = BuildConfig.VERSION_CODE.toLong() in profile?.held.orEmpty()
        view.findViewById<View>(R.id.volt_home_updates).findViewById<TextView>(android.R.id.summary).setText(
            if (defective) R.string.volt_testers_updates_defective else R.string.volt_testers_updates_play,
        )
    }

    private fun fillHome(view: View) {
        val ctx = view.context
        val profile = store.profile
        val ended = store.accessEnded
        view.findViewById<TextView>(R.id.volt_home_hello).text =
            getString(R.string.volt_testers_hello, profile?.name.orEmpty())
        val channel = if (VoltUpdates.allowed) VoltUpdates.prefs(ctx).channel.id else "Google Play"
        val status = when {
            ended -> R.string.volt_testers_status_ended
            store.user?.suspension != null -> R.string.volt_suspended_title
            VoltTesters.levels(ctx).isEmpty() -> R.string.volt_testers_status_off
            else -> R.string.volt_testers_status_on
        }
        view.findViewById<TextView>(R.id.volt_home_status).text =
            getString(R.string.volt_testers_status, BuildConfig.VERSION_NAME, channel, getString(status))
        fillEnded(view, ended)
        val closed = ended || VoltTesters.leaving(ctx)
        store.user?.username?.let {
            view.findViewById<View>(R.id.volt_home_profile).findViewById<TextView>(android.R.id.summary).text =
                getString(R.string.volt_profile_entry_named, it)
        }
        fillUpdates(view, profile)
        fillLeaving(view, closed)
        listOf(R.id.volt_home_report, R.id.volt_home_rows, R.id.volt_home_missions).forEach {
            view.findViewById<View>(it).isVisible = !closed
        }
        val suspension = store.user?.suspension?.takeIf { !ended }
        VoltSuspension.fill(view.findViewById(R.id.volt_home_suspended), suspension) {
            this.view?.takeIf { page == Page.HOME }?.let(::fillHome)
        }
        if (suspension != null) hideService(view)
        view.findViewById<View>(R.id.volt_home_sharing).run {
            fillRow(
                this,
                R.drawable.ic_volt_set_privacy,
                getString(R.string.volt_testers_sharing),
                shared(ctx),
            )
            setOnClickListener { show(view, Page.SHARE) }
        }
        val reports = VoltTesters.waitingReports(ctx)
        view.findViewById<TextView>(R.id.volt_home_waiting).run {
            isVisible = reports > 0
            text = getString(R.string.volt_testers_waiting, reports)
        }
        fillMarkers(view, if (closed || suspension != null) emptyList() else store.markers)
        fillMissions(view, profile?.missions.orEmpty().filter { it.id !in store.answeredMissions })
    }

    /** Suspended: their data stays within reach; what the service gives does not. */
    private fun hideService(view: View) =
        listOf(R.id.volt_home_report, R.id.volt_home_transfer, R.id.volt_home_updates).forEach {
            view.findViewById<View>(it).isVisible = false
        }

    /** What stopped on this phone, and whether the server confirmed what was asked of it. */
    private fun fillEnded(view: View, ended: Boolean) {
        val waiting = store.withdrawals
        view.findViewById<View>(R.id.volt_home_ended).isVisible = ended || waiting.isNotEmpty()
        view.findViewById<View>(R.id.volt_home_rejoin).isVisible = ended
        // Without an access the server gives nothing back: the last row leads to the page that asks for it.
        listOf(R.id.volt_home_mine_title, R.id.volt_home_mine, R.id.volt_home_export).forEach {
            view.findViewById<View>(it).isVisible = !ended
        }
        if (ended) view.findViewById<View>(R.id.volt_home_mine_empty).isVisible = false
        val text = when {
            ended && waiting.isNotEmpty() -> R.string.volt_withdraw_unknown
            ended -> R.string.volt_testers_ended
            waiting == setOf(Withdrawal.PROGRAMME) -> R.string.volt_withdraw_waiting_quit
            else -> R.string.volt_withdraw_waiting
        }
        view.findViewById<TextView>(R.id.volt_home_ended_text).text = getString(text, VoltDataDeletion.CONTACT)
    }

    private fun fillMarkers(view: View, markers: List<ReportMarker>) {
        val box = view.findViewById<LinearLayout>(R.id.volt_home_markers)
        box.removeAllViews()
        box.isVisible = markers.isNotEmpty()
        for (m in markers) {
            val row = layoutInflater.inflate(R.layout.volt_preference, box, false)
            fillRow(row, R.drawable.ic_volt_flag, getString(R.string.volt_testers_marked, date(m.timeMs)), "")
            row.findViewById<View>(android.R.id.summary).isVisible = false
            row.setOnClickListener { startActivity(VoltReportActivity.intent(it.context, m.timeMs)) }
            row.setOnLongClickListener {
                MaterialAlertDialogBuilder(it.context)
                    .setMessage(getString(R.string.volt_testers_marked, date(m.timeMs)))
                    .setPositiveButton(R.string.volt_testers_marked_drop) { _, _ ->
                        VoltTesterMarks.forget(it.context, m.timeMs)
                        fillHome(view)
                    }
                    .setNegativeButton(android.R.string.cancel, null)
                    .show()
                true
            }
            box.addView(row)
        }
    }

    private fun fillMissions(view: View, missions: List<TesterMission>) {
        val box = view.findViewById<LinearLayout>(R.id.volt_home_missions)
        box.removeAllViews()
        if (missions.isEmpty()) return
        box.addView(
            TextView(box.context, null, 0, R.style.Volt_SectionHeader).apply {
                setText(R.string.volt_testers_missions)
            },
        )
        for (m in missions) {
            val card = layoutInflater.inflate(R.layout.volt_tester_mission, box, false)
            card.findViewById<TextView>(R.id.volt_mission_title).text = m.title
            card.findViewById<TextView>(R.id.volt_mission_body).text = m.body
            card.findViewById<View>(R.id.volt_mission_done).setOnClickListener { answer(view, m, "done") }
            card.findViewById<View>(R.id.volt_mission_skip).setOnClickListener { answer(view, m, "skipped") }
            card.findViewById<View>(R.id.volt_mission_problem).setOnClickListener {
                answer(view, m, "problem")
                startActivity(VoltReportActivity.intent(it.context))
            }
            box.addView(card)
        }
    }

    private fun answer(view: View, m: TesterMission, result: String) {
        val app = view.context.applicationContext
        VoltTesters.background({
            VoltTesters.call(app) { login, key -> answer(login, key, m.id, result, "") }
        }) { reply ->
            val ok = reply is TesterReply.Ok
            if (ok) store.answeredMissions += m.id
            Toast.makeText(
                app,
                if (ok) R.string.volt_testers_mission_thanks else VoltTesters.failure(app, reply),
                Toast.LENGTH_SHORT,
            ).show()
            this.view?.takeIf { page == Page.HOME }?.let(::fillHome)
        }
    }

    /** Asks the server for the profile and the reports; the screen already shows what the phone knows. */
    private fun refresh(view: View) {
        val app = view.context.applicationContext
        if (!VoltTesters.active(app)) return
        VoltTesters.background({
            VoltTesters.sync(app)
            VoltTesters.call(app) { login, key -> reports(login, key) }
        }) { reply ->
            val v = this.view?.takeIf { page == Page.HOME } ?: return@background
            fillHome(v)
            fillReports(v, (reply as? TesterReply.Ok)?.let { SentReport.list(it.value) })
        }
    }

    /** Null: the server did not answer. */
    internal fun fillReports(view: View, reports: List<SentReport>?) {
        view.findViewById<TextView>(R.id.volt_home_mine_empty).run {
            isVisible = reports.isNullOrEmpty() && !store.accessEnded
            setText(if (reports == null) R.string.volt_testers_mine_offline else R.string.volt_testers_mine_none)
        }
        val box = view.findViewById<LinearLayout>(R.id.volt_home_mine)
        box.removeAllViews()
        for (r in reports.orEmpty()) {
            val card = layoutInflater.inflate(R.layout.volt_tester_report, box, false)
            card.findViewById<TextView>(R.id.volt_mine_title).text =
                listOf(getString(VoltReportFragment.label(r.category)), getString(state(r.status))).joinToString(" · ")
            card.findViewById<TextView>(R.id.volt_mine_text).text =
                listOf(date(r.timeMs), r.comment).filter { it.isNotEmpty() }.joinToString("\n")
            card.findViewById<TextView>(R.id.volt_mine_answer).run {
                val fixed = r.fixedIn?.let { getString(R.string.volt_testers_fixed_in, it) }
                text = listOfNotNull(r.answer?.ifEmpty { null }, fixed).joinToString("\n")
                isVisible = text.isNotEmpty()
            }
            card.findViewById<View>(R.id.volt_mine_delete).setOnClickListener {
                confirm(R.string.volt_testers_mine_delete_title, R.string.volt_testers_mine_delete_text) { app ->
                    VoltTesters.background({ VoltTesters.eraseReport(app, r.id) }) { reply ->
                        val erased = reply is TesterReply.Ok
                        // Unlike the data of the whole phone, one report is not asked for again by itself.
                        finished(app, erased, R.string.volt_testers_mine_deleted, VoltTesters.failure(app, reply))
                        this.view?.takeIf { erased && page == Page.HOME }?.let(::refresh)
                    }
                }
            }
            box.addView(card)
        }
    }

    private fun state(status: String): Int = when (status) {
        "confirmed" -> R.string.volt_testers_state_confirmed
        "in_progress" -> R.string.volt_testers_state_in_progress
        "fixed" -> R.string.volt_testers_state_fixed
        "closed" -> R.string.volt_testers_state_closed
        else -> R.string.volt_testers_state_new
    }

    private fun askTransfer() {
        val app = requireContext().applicationContext
        val model = transfer // this screen may be another one when the answer comes
        VoltTesters.background({ VoltTesters.call(app) { login, key -> transfer(login, key) } }) { reply ->
            val code = ((reply as? TesterReply.Ok)?.value as? Map<*, *>)?.get("code") as? String
            if (code != null) return@background model.code.setValue(code)
            toast(VoltTesters.failure(app, reply))
            fillAgain()
        }
    }

    /** A refusal may have ended the access. */
    private fun fillAgain() {
        view?.takeIf { page == Page.HOME }?.let(::fillHome)
    }

    private fun showTransfer(code: String) {
        MaterialAlertDialogBuilder(requireContext())
            .setTitle(R.string.volt_testers_transfer)
            .setMessage(getString(R.string.volt_testers_transfer_code, TesterCode.show(code)))
            .setPositiveButton(android.R.string.ok) { _, _ -> transfer.code.value = null }
            .setOnCancelListener { transfer.code.value = null }
            .show()
    }

    // ---- the tester's data -----------------------------------------------------------------------------------------

    private fun confirm(title: Int, text: Int, action: (Context) -> Unit) {
        val app = requireContext().applicationContext
        MaterialAlertDialogBuilder(requireContext())
            .setTitle(title)
            .setMessage(text)
            .setPositiveButton(title) { _, _ -> action(app) }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun finished(app: Context, ok: Boolean, text: Int, waiting: Int = R.string.volt_withdraw_waiting) {
        VoltDataDeletion.finished(app, activity, ok, text, waiting)
        view?.takeIf { page == Page.HOME }?.let(::fillHome)
    }

    private fun leave() {
        val app = requireContext().applicationContext
        if (store.accessEnded) {
            // Nothing left to call the server with: the phone forgets the access, the web page asks for the rest.
            val host = requireActivity()
            VoltDataDeletion.onThePage(host) { host.finish() }
            VoltTesters.leave(app)
            return
        }
        VoltTesters.eraseAll(app) { erased ->
            finished(app, erased, R.string.volt_testers_left)
            if (erased) activity?.finish()
        }
        view?.let(::fillHome)
    }

    private fun date(ms: Long) = DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(ms))

    private fun toast(text: Int) {
        context?.let { Toast.makeText(it, text, Toast.LENGTH_LONG).show() }
    }

    companion object {
        /** What this phone shares, in words. */
        internal fun shared(context: Context): String = VoltTesters.levels(context)
            .joinToString { context.getString(TITLES.getValue(it)) }
            .ifEmpty { context.getString(R.string.volt_testers_sharing_none) }

        private const val KEY_PAGE = "page"
        private const val PRIVACY_URL = "https://volt.hexoria.fr/testeurs-confidentialite"

        /** Set on the telemetry server (`--retention-days`). */
        private const val RETENTION_DAYS = 30

        private val SWITCHES = linkedMapOf(
            ConsentLevel.TECH to R.id.volt_share_tech,
            ConsentLevel.NAV to R.id.volt_share_nav,
            ConsentLevel.ENERGY to R.id.volt_share_energy,
            ConsentLevel.TRACE to R.id.volt_share_trace,
            ConsentLevel.CORPUS to R.id.volt_share_corpus,
        )
        private val TITLES = mapOf(
            ConsentLevel.TECH to R.string.volt_testers_share_tech,
            ConsentLevel.NAV to R.string.volt_testers_share_nav,
            ConsentLevel.ENERGY to R.string.volt_testers_share_energy,
            ConsentLevel.TRACE to R.string.volt_testers_share_trace,
            ConsentLevel.CORPUS to R.string.volt_testers_share_corpus,
        )
    }
}
