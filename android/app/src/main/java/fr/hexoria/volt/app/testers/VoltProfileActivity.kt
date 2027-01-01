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
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.annotation.DrawableRes
import androidx.core.view.isVisible
import androidx.fragment.app.Fragment
import androidx.lifecycle.ViewModelProvider
import app.organicmaps.R
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import fr.hexoria.volt.app.ui.VoltToolbarActivity
import fr.hexoria.volt.ev.testers.RecoveryCode
import fr.hexoria.volt.ev.testers.TesterReply
import fr.hexoria.volt.ev.testers.UsernameRules

/** The profile (docs/volt/IDENTITY.md): optional, without a password, apart from the sharing and the programme. */
class VoltProfileActivity : VoltToolbarActivity() {
    override fun getFragmentClass(): Class<out Fragment> = VoltProfileFragment::class.java

    override fun getToolbarTitle(): Int = R.string.volt_profile_title

    companion object {
        fun intent(context: Context): Intent = Intent(context, VoltProfileActivity::class.java)
    }
}

@Suppress("TooManyFunctions")
class VoltProfileFragment : Fragment() {
    internal enum class Page(val id: Int) {
        EDIT(R.id.volt_profile_edit),
        CODE(R.id.volt_profile_code_page),
        RECOVER(R.id.volt_profile_recover_page),
        HOME(R.id.volt_profile_home),
    }

    private lateinit var store: TesterStore
    private lateinit var shown: RecoveryCodePage.Shown
    private lateinit var page: Page
    private lateinit var name: UsernameField

    private val back = object : OnBackPressedCallback(false) {
        override fun handleOnBackPressed() {
            view?.let { show(it, Page.HOME) }
        }
    }

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View =
        inflater.inflate(R.layout.volt_screen_profile, container, false)

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        store = TesterStore(requireContext())
        shown = ViewModelProvider(this)[RecoveryCodePage.Shown::class.java]
        requireActivity().onBackPressedDispatcher.addCallback(viewLifecycleOwner, back)
        bindEdit(view)
        RecoveryCodePage.bind(view, shown) { show(view, Page.HOME) }
        bindRecover(view)
        bindHome(view)
        val named = VoltProfiles.named(view.context)
        val saved = savedInstanceState?.getString(KEY_PAGE)?.let(Page::valueOf)
        show(
            view,
            when {
                shown.code != null -> Page.CODE
                saved != null && saved != Page.CODE -> saved
                named -> Page.HOME
                store.accessEnded && store.user?.username != null -> Page.RECOVER
                else -> Page.EDIT
            },
        )
        if (savedInstanceState == null && page == Page.HOME) refresh()
        // Asked before a rotation, the answer comes to the next screen: this code is given once.
        shown.given.observe(viewLifecycleOwner) { if (it != null && page != Page.CODE) show(view, Page.CODE) }
        if (savedInstanceState == null) showEnded()
    }

    /** The phone only knows what the server said last: a profile erased since is not shown as if it were there. */
    private fun refresh() {
        val app = requireContext().applicationContext
        VoltTesters.background({ VoltTesters.sync(app) }) {
            showEnded()
            if (page == Page.HOME) this.view?.let(::fillHome)
        }
    }

    private fun showEnded() {
        val view = view ?: return
        val gone = store.accessEnded && store.user?.username != null
        if (!gone || page !in setOf(Page.HOME, Page.RECOVER)) return
        show(view, Page.RECOVER)
        error(view, R.id.volt_profile_recover_error, R.string.volt_profile_ended)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        if (::page.isInitialized) outState.putString(KEY_PAGE, page.name)
    }

    override fun onResume() {
        super.onResume()
        if (page == Page.HOME) view?.let(::fillHome)
    }

    override fun onDestroyView() {
        name.settle()
        super.onDestroyView()
    }

    internal fun show(view: View, p: Page) {
        page = p
        Page.entries.forEach { view.findViewById<View>(it.id).isVisible = it == p }
        (view as ScrollView).scrollTo(0, 0)
        // Closing the code or the form of an existing profile shows that profile, not the settings.
        back.isEnabled = p != Page.HOME && VoltProfiles.named(view.context)
        when (p) {
            Page.EDIT -> fillEdit(view)
            Page.CODE -> RecoveryCodePage.fill(view, shown)
            Page.HOME -> fillHome(view).also { shown.code = null }
            Page.RECOVER -> Unit
        }
    }

    private fun value(view: View, id: Int) = view.findViewById<TextView>(id).text.toString().trim()

    private fun error(view: View, id: Int, text: Int?) {
        view.findViewById<TextView>(id).isVisible = text != null
        if (text != null) view.findViewById<TextView>(id).setText(text)
    }

    private fun busy(view: View, id: Int, busy: Boolean, label: Int) = view.findViewById<TextView>(id).run {
        isEnabled = !busy
        setText(if (busy) R.string.volt_profile_wait else label)
    }

    // ---- the name --------------------------------------------------------------------------------------------------

    private fun fillEdit(view: View) {
        val named = VoltProfiles.named(view.context)
        val known = VoltTesters.active(view.context)
        val (title, intro) = when {
            named -> R.string.volt_profile_edit_title to R.string.volt_profile_edit_intro
            known -> R.string.volt_profile_name_title to R.string.volt_profile_name_intro
            else -> R.string.volt_profile_create_title to R.string.volt_profile_create_intro
        }
        view.findViewById<TextView>(R.id.volt_profile_edit_title).setText(title)
        view.findViewById<TextView>(R.id.volt_profile_edit_intro).setText(intro)
        // The age was declared with the invitation, or when the profile was made.
        view.findViewById<View>(R.id.volt_profile_age).isVisible = !known
        view.findViewById<View>(R.id.volt_profile_known).isVisible = !known
        view.findViewById<TextView>(R.id.volt_profile_save).setText(saveLabel())
        name.own = store.user?.username
        if (known) {
            view.findViewById<TextView>(R.id.volt_profile_email).text = store.user?.email
            if (named) view.findViewById<TextView>(R.id.volt_profile_name).text = store.user?.username
        }
        error(view, R.id.volt_profile_error, null)
    }

    private fun saveLabel() =
        if (VoltTesters.active(requireContext())) R.string.volt_profile_save else R.string.volt_profile_create

    private fun bindEdit(view: View) {
        name = UsernameField(
            view.findViewById(R.id.volt_profile_name_box),
            view.findViewById(R.id.volt_profile_name),
            R.string.volt_profile_name_help,
        )
        view.findViewById<View>(R.id.volt_profile_save).setOnClickListener { save(view) }
        view.findViewById<View>(R.id.volt_profile_known).setOnClickListener { show(view, Page.RECOVER) }
        view.findViewById<View>(R.id.volt_profile_notice).setOnClickListener {
            VoltDataDeletion.openLink(requireActivity(), PRIVACY_URL)
        }
    }

    private fun save(view: View) {
        name.settle()
        val app = requireContext().applicationContext
        val typed = name.typed
        val email = value(view, R.id.volt_profile_email)
        val age15 = view.findViewById<CompoundButton>(R.id.volt_profile_age).isChecked
        error(view, R.id.volt_profile_error, null)
        if (!UsernameRules.wellFormed(typed)) return name.say("bad_username")
        if (!VoltTesters.active(app) && !age15) {
            return error(view, R.id.volt_profile_error, R.string.volt_profile_error_age)
        }
        busy(view, R.id.volt_profile_save, true, 0)
        VoltTesters.background({
            if (VoltProfiles.named(app)) {
                VoltProfiles.Answer(VoltProfiles.change(app, typed, email))
            } else {
                VoltProfiles.create(app, typed, email, age15)
            }
        }) { answer ->
            answer.recoveryCode?.let { shown.code = it }
            val v = this.view ?: return@background
            busy(v, R.id.volt_profile_save, false, saveLabel())
            val reply = answer.reply
            when {
                answer.ok -> show(v, if (shown.code != null) Page.CODE else Page.HOME)
                reply is TesterReply.Refused && reply.error in UsernameField.ERRORS -> name.say(reply.error)
                else -> error(v, R.id.volt_profile_error, message(reply))
            }
        }
    }

    private fun message(reply: TesterReply): Int =
        (reply as? TesterReply.Refused)?.let { refusal(it.error) } ?: R.string.volt_testers_error_network

    private fun refusal(error: String): Int = when (error) {
        "bad_email" -> R.string.volt_testers_error_email
        "age_required" -> R.string.volt_profile_error_age
        "too_many" -> R.string.volt_testers_error_many
        "unknown_code" -> R.string.volt_profile_recover_unknown
        "no_access" -> R.string.volt_profile_ended
        else -> R.string.volt_testers_refused
    }

    // ---- the recovery code -----------------------------------------------------------------------------------------

    private fun bindRecover(view: View) {
        view.findViewById<View>(R.id.volt_profile_recover_back).setOnClickListener { show(view, Page.EDIT) }
        view.findViewById<View>(R.id.volt_profile_recover).setOnClickListener { recover(view) }
    }

    private fun recover(view: View) {
        val app = requireContext().applicationContext
        val code = RecoveryCode.normalize(value(view, R.id.volt_profile_recover_code))
        error(view, R.id.volt_profile_recover_error, R.string.volt_profile_recover_unknown.takeIf { code == null })
        if (code == null) return
        busy(view, R.id.volt_profile_recover, true, 0)
        VoltTesters.background({ VoltProfiles.recover(app, code) }) { answer ->
            answer.recoveryCode?.let { shown.code = it }
            val v = this.view ?: return@background
            busy(v, R.id.volt_profile_recover, false, R.string.volt_profile_recover)
            if (!answer.ok) return@background error(v, R.id.volt_profile_recover_error, message(answer.reply))
            v.findViewById<TextView>(R.id.volt_profile_recover_code).text = ""
            show(v, Page.CODE)
        }
    }

    // ---- the profile -----------------------------------------------------------------------------------------------

    private fun row(view: View, id: Int, @DrawableRes icon: Int, title: Int, click: (Context) -> Unit) =
        view.findViewById<View>(id).run {
            findViewById<ImageView>(android.R.id.icon).setImageResource(icon)
            findViewById<TextView>(android.R.id.title).setText(title)
            setOnClickListener { click(it.context) }
        }

    private fun summary(view: View, id: Int, text: String) =
        view.findViewById<View>(id).findViewById<TextView>(android.R.id.summary).run {
            isVisible = text.isNotEmpty()
            this.text = text
        }

    private fun bindHome(view: View) {
        row(view, R.id.volt_profile_row_name, R.drawable.ic_volt_edit, R.string.volt_profile_row_name) {
            show(view, Page.EDIT)
        }
        row(view, R.id.volt_profile_row_code, R.drawable.ic_volt_set_code, R.string.volt_profile_row_code) { newCode() }
        summary(view, R.id.volt_profile_row_code, getString(R.string.volt_profile_row_code_text))
        row(view, R.id.volt_profile_row_share, R.drawable.ic_volt_set_privacy, R.string.volt_testers_sharing) {
            startActivity(VoltTesterActivity.shareIntent(it))
        }
        row(view, R.id.volt_profile_row_testers, R.drawable.ic_volt_flag, R.string.volt_testers_title) {
            startActivity(VoltTesterActivity.intent(it))
        }
        row(view, R.id.volt_profile_row_export, R.drawable.ic_volt_set_offline, R.string.volt_testers_export) {
            VoltDataExport.share(this, ::showEnded)
        }
        summary(view, R.id.volt_profile_row_export, getString(R.string.volt_testers_export_text))
        row(view, R.id.volt_profile_row_delete, R.drawable.ic_volt_p2ui_close, R.string.volt_testers_delete_profile) {
            confirm(R.string.volt_testers_delete_profile, R.string.volt_testers_delete_profile_text) { delete() }
        }
        summary(view, R.id.volt_profile_row_delete, "")
        erasing(view.findViewById(R.id.volt_profile_row_delete))
    }

    private fun fillHome(view: View) {
        val user = store.user
        val tester = VoltTesters.tester(view.context)
        view.findViewById<TextView>(R.id.volt_profile_hello).text = user?.username.orEmpty()
        view.findViewById<TextView>(R.id.volt_profile_status).setText(
            when {
                VoltTesters.leaving(view.context) -> R.string.volt_withdraw_status
                user?.suspension != null -> R.string.volt_suspended_title
                tester -> R.string.volt_profile_status_tester
                else -> R.string.volt_profile_status_plain
            },
        )
        val email = user?.email ?: getString(R.string.volt_profile_row_name_none)
        summary(view, R.id.volt_profile_row_name, email)
        summary(view, R.id.volt_profile_row_share, VoltTesterFragment.shared(view.context))
        val programme = if (tester) R.string.volt_testers_entry else R.string.volt_profile_row_testers_join
        summary(view, R.id.volt_profile_row_testers, getString(programme))
    }

    private fun newCode() = confirm(R.string.volt_profile_row_code, R.string.volt_profile_row_code_text) { app ->
        VoltTesters.background({ VoltProfiles.newCode(app) }) { answer ->
            answer.recoveryCode?.let { shown.code = it }
            val v = this.view
            when {
                v == null -> Unit
                answer.recoveryCode != null -> show(v, Page.CODE)
                else -> toast(message(answer.reply)).also { showEnded() }
            }
        }
    }

    private fun delete() {
        val app = requireContext().applicationContext
        VoltTesters.eraseAll(app) { erased ->
            VoltDataDeletion.finished(app, activity, erased, R.string.volt_testers_left)
            if (erased) activity?.finish()
        }
        view?.let(::fillHome) // the sharing has stopped already
    }

    private fun confirm(title: Int, text: Int, action: (Context) -> Unit) {
        val app = requireContext().applicationContext
        MaterialAlertDialogBuilder(requireContext())
            .setTitle(title)
            .setMessage(text)
            .setPositiveButton(title) { _, _ -> action(app) }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun toast(text: Int) {
        context?.let { Toast.makeText(it, text, Toast.LENGTH_LONG).show() }
    }

    private companion object {
        const val KEY_PAGE = "page"
        const val PRIVACY_URL = "https://volt.hexoria.fr/testeurs-confidentialite"
    }
}
