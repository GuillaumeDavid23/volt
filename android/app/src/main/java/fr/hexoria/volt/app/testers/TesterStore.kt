package fr.hexoria.volt.app.testers

import android.content.Context
import androidx.core.content.edit
import fr.hexoria.volt.ev.testers.ReportMarker
import fr.hexoria.volt.ev.testers.TesterProfile
import fr.hexoria.volt.ev.testers.UserProfile
import java.util.UUID

/** What a user can take back (docs/volt/IDENTITY.md §6). [ALL] includes the two others. */
enum class Withdrawal { TELEMETRY, PROGRAMME, ALL }

/** What this phone knows of the tester programme and of the profile of its user. */
class TesterStore(context: Context) {
    private val sp = context.applicationContext.getSharedPreferences(NAME, Context.MODE_PRIVATE)

    /** Made once, so that an enrolment sent twice gives one access; nothing about the phone can be read from it. */
    val installId: String
        get() = sp.getString(KEY_INSTALL, null)
            ?: UUID.randomUUID().toString().also { sp.edit { putString(KEY_INSTALL, it) } }

    /** This phone's id at the tester server; empty when it is not enrolled. */
    var device: String
        get() = sp.getString(KEY_DEVICE, "").orEmpty()
        set(v) = sp.edit { putString(KEY_DEVICE, v) }

    /** The secret that goes with [device], encrypted. */
    var key: String
        get() = SecretBox.read(sp, KEY_KEY)
        set(v) = SecretBox.write(sp, KEY_KEY, v)

    /** [key] is there, but the phone cannot open it now. */
    val keyLocked: Boolean get() = SecretBox.locked(sp, KEY_KEY)

    var profile: TesterProfile?
        get() = TesterProfile.decode(sp.getString(KEY_PROFILE, null))
        set(v) = sp.edit { putString(KEY_PROFILE, v?.encode()) }

    /** Who the phone belongs to; null before the first answer that says it. */
    var user: UserProfile?
        get() = UserProfile.decode(sp.getString(KEY_USER, null))
        set(v) = sp.edit { putString(KEY_USER, v?.encode()) }

    /** The server answered that this access no longer exists. */
    var accessEnded: Boolean
        get() = sp.getBoolean(KEY_ENDED, false)
        set(v) = sp.edit { putBoolean(KEY_ENDED, v) }

    /** Asked by the user, already done on this phone, not confirmed by the server yet. */
    var withdrawals: Set<Withdrawal>
        get() = sp.getStringSet(KEY_WITHDRAWALS, null).orEmpty().map(Withdrawal::valueOf).toSet()
        set(v) = sp.edit { putStringSet(KEY_WITHDRAWALS, v.map { it.name }.toSet()) }

    /** A deletion never confirmed, asked for with an access this phone no longer has: only the team can say. */
    var oldRequest: Boolean
        get() = sp.getBoolean(KEY_OLD_REQUEST, false)
        set(v) = sp.edit { putBoolean(KEY_OLD_REQUEST, v) }

    /** The last suspension, or answer to an appeal, already notified. */
    var suspensionTold: String
        get() = sp.getString(KEY_SUSPENSION, "").orEmpty()
        set(v) = sp.edit { putString(KEY_SUSPENSION, v) }

    /** The steps after the enrolment (sharing, then vehicle and maps) were seen. */
    var welcomed: Boolean
        get() = sp.getBoolean(KEY_WELCOMED, false)
        set(v) = sp.edit { putBoolean(KEY_WELCOMED, v) }

    /** Departments whose maps the invitation proposes, until they are asked for. The server does not know them. */
    var departments: List<String>
        get() = sp.getString(KEY_DEPARTMENTS, null).orEmpty().split('.').filter { it.isNotEmpty() }
        set(v) = sp.edit { putString(KEY_DEPARTMENTS, v.joinToString(".")) }

    var lastSyncMs: Long
        get() = sp.getLong(KEY_SYNC, 0L)
        set(v) = sp.edit { putLong(KEY_SYNC, v) }

    var answeredMissions: Set<String>
        get() = sp.getStringSet(KEY_MISSIONS, emptySet()).orEmpty().toSet()
        set(v) = sp.edit { putStringSet(KEY_MISSIONS, v) }

    var markers: List<ReportMarker>
        get() = ReportMarker.decode(sp.getString(KEY_MARKERS, null), System.currentTimeMillis())
        set(v) = sp.edit { putString(KEY_MARKERS, ReportMarker.encode(v)) }

    /** The access is about to be forgotten or replaced: what it could still ask becomes a reminder. */
    fun closeWithdrawals() {
        if (withdrawals.isNotEmpty()) oldRequest = true
        withdrawals = emptySet()
    }

    /**
     * Everything, the install id included: enrolling again later is a new phone for the server. Only the reminder of a
     * deletion never confirmed stays.
     */
    fun clear() {
        closeWithdrawals()
        val old = oldRequest
        sp.edit { clear() }
        if (old) oldRequest = true
    }

    private companion object {
        const val NAME = "volt_testers"
        const val KEY_INSTALL = "install_id"
        const val KEY_DEVICE = "device"
        const val KEY_KEY = "key"
        const val KEY_PROFILE = "profile"
        const val KEY_USER = "user"
        const val KEY_ENDED = "access_ended"
        const val KEY_WITHDRAWALS = "withdrawals_waiting"
        const val KEY_OLD_REQUEST = "old_request"
        const val KEY_SUSPENSION = "suspension_told"
        const val KEY_WELCOMED = "welcomed"
        const val KEY_DEPARTMENTS = "departments"
        const val KEY_SYNC = "last_sync_ms"
        const val KEY_MISSIONS = "answered_missions"
        const val KEY_MARKERS = "markers"
    }
}
