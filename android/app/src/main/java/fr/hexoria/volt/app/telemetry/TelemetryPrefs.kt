package fr.hexoria.volt.app.telemetry

import android.content.Context
import androidx.core.content.edit
import app.organicmaps.BuildConfig
import fr.hexoria.volt.app.testers.SecretBox
import fr.hexoria.volt.ev.telemetry.ConsentLevel
import fr.hexoria.volt.ev.telemetry.ConsentLevels
import fr.hexoria.volt.ev.telemetry.LocationPrecision
import fr.hexoria.volt.ev.telemetry.TelemetryConsent
import java.util.UUID

/**
 * Telemetry settings, private to the app. The device token stays on the phone: it authenticates uploads and is never
 * put in a record. Nothing is on by default.
 */
class TelemetryPrefs(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences(NAME, Context.MODE_PRIVATE)

    var consent: TelemetryConsent
        get() {
            levels?.let { return TelemetryConsent.ofLevels(it, prefs.getLong(KEY_GRANTED_AT, 0L)) }
            val c = TelemetryConsent(
                enabled = prefs.getBoolean(KEY_ENABLED, false),
                location = runCatching { LocationPrecision.valueOf(prefs.getString(KEY_LOCATION, null) ?: "") }
                    .getOrDefault(LocationPrecision.COARSE),
                version = prefs.getInt(KEY_CONSENT_VERSION, 0),
                grantedAtMs = prefs.getLong(KEY_GRANTED_AT, 0L),
            )
            // Consent given for an older list of collected data no longer counts.
            return if (c.version == TelemetryConsent.CURRENT_VERSION) c else c.copy(enabled = false)
        }
        set(value) = prefs.edit {
            putBoolean(KEY_ENABLED, value.enabled)
            putString(KEY_LOCATION, value.location.name)
            putInt(KEY_CONSENT_VERSION, value.version)
            putLong(KEY_GRANTED_AT, value.grantedAtMs)
        }

    /**
     * What a tester of the programme chose to share; null on a phone set up by hand (then [consent] rules). A choice
     * made for an older text no longer counts: nothing is shared until the tester answers again.
     */
    val levels: Set<ConsentLevel>?
        get() = prefs.getStringSet(KEY_LEVELS, null)?.let {
            if (levelsOutdated) emptySet() else ConsentLevel.parse(it)
        }

    val levelsOutdated: Boolean
        get() = prefs.contains(KEY_LEVELS) && prefs.getInt(KEY_LEVELS_VERSION, 0) != ConsentLevels.TEXT_VERSION

    fun setLevels(new: Set<ConsentLevel>, nowMs: Long, erase: Boolean) {
        val before = levels.orEmpty()
        prefs.edit {
            putStringSet(KEY_LEVELS, new.map { it.id }.toSet())
            // Withdrawn once, a level chosen again later was chosen for the tests.
            prefs.getStringSet(KEY_OWN_LEVELS, null)?.let { own ->
                putStringSet(KEY_OWN_LEVELS, own intersect new.map { it.id }.toSet())
            }
            putInt(KEY_LEVELS_VERSION, ConsentLevels.TEXT_VERSION)
            // Exits and crashes from before the technical level stay on the phone.
            if (ConsentLevel.TECH in new && ConsentLevel.TECH !in before) putLong(KEY_CRASH_GRANTED_AT, nowMs)
            if (before.isEmpty()) putLong(KEY_GRANTED_AT, nowMs)
            // An erasure still waiting to be sent is not forgotten by a later choice.
            putBoolean(KEY_CHOICE_ERASE, erase || (prefs.getBoolean(KEY_CHOICE_ERASE, false) && choiceMs > 0))
            putLong(KEY_CHOICE_MS, nowMs)
        }
    }

    /** Enters the tester programme: what is shared today was chosen without it, and will outlive it. */
    fun joinedProgramme() = prefs.edit { putStringSet(KEY_OWN_LEVELS, levels.orEmpty().map { it.id }.toSet()) }

    /** What was chosen for the tests stops; [leftProgramme] follows once the server knows. */
    fun stopTestLevels(nowMs: Long) {
        val own = ConsentLevel.parse(prefs.getStringSet(KEY_OWN_LEVELS, null).orEmpty())
        setLevels(levels.orEmpty() intersect own, nowMs, erase = false)
    }

    /** What goes on after the programme; what was chosen since the entry stops. */
    fun leftProgramme(nowMs: Long) {
        stopTestLevels(nowMs)
        prefs.edit { remove(KEY_OWN_LEVELS) }
    }

    /** When the choice the server does not know yet was made; 0 = it knows. */
    val choiceMs: Long get() = prefs.getLong(KEY_CHOICE_MS, 0L)

    /** The body to send, for the choice made at [choiceMs]. */
    fun choice(): String = ConsentLevels.choice(levels.orEmpty(), choiceMs, prefs.getBoolean(KEY_CHOICE_ERASE, false))

    fun choiceSent(ms: Long) {
        if (ms == choiceMs) {
            prefs.edit {
                remove(KEY_CHOICE_MS)
                remove(KEY_CHOICE_ERASE)
            }
        }
    }

    /** The phone left the programme: no access, no choice, and new pseudonyms if it ever comes back. */
    fun forgetTester() {
        prefs.edit {
            listOf(
                KEY_LEVELS,
                KEY_LEVELS_VERSION,
                KEY_OWN_LEVELS,
                KEY_CHOICE_MS,
                KEY_CHOICE_ERASE,
                KEY_DEVICE_TOKEN,
                KEY_ENABLED,
            ).forEach { remove(it) }
        }
        resetSalt()
    }

    /** Records wait for the Wi-Fi. */
    var wifiOnly: Boolean
        get() = prefs.getBoolean(KEY_WIFI_ONLY, false)
        set(value) = prefs.edit { putBoolean(KEY_WIFI_ONLY, value) }

    /** The tester's address, else the one built into test APKs (BuildConfig.VOLT_TELEMETRY_DEFAULT_URL). */
    var serverUrl: String
        get() = (prefs.getString(KEY_URL, null)?.takeIf { it.isNotBlank() } ?: BuildConfig.VOLT_TELEMETRY_DEFAULT_URL)
            .trim().trimEnd('/')
        set(value) = prefs.edit { putString(KEY_URL, value.trim().trimEnd('/')) }

    var deviceToken: String
        get() = SecretBox.read(prefs, KEY_DEVICE_TOKEN).trim()
        set(value) = SecretBox.write(prefs, KEY_DEVICE_TOKEN, value.trim())

    /** Salt of the pseudonymous ids; a new one unlinks future data from what was sent before. */
    val salt: String
        get() = prefs.getString(KEY_SALT, null) ?: resetSalt()

    fun resetSalt(): String = UUID.randomUUID().toString().also { prefs.edit { putString(KEY_SALT, it) } }

    var exitWatermarkMs: Long
        get() = prefs.getLong(KEY_EXIT_WATERMARK, 0L)
        set(value) = prefs.edit { putLong(KEY_EXIT_WATERMARK, value) }

    /** Separate consent for full crash reports (tombstones hold the last log lines of the app). */
    var crashReports: Boolean
        get() = levels?.contains(ConsentLevel.TECH) ?: prefs.getBoolean(KEY_CRASH_REPORTS, false)
        set(value) = prefs.edit {
            putBoolean(KEY_CRASH_REPORTS, value)
            if (value) putLong(KEY_CRASH_GRANTED_AT, System.currentTimeMillis())
        }

    val crashReportsSinceMs: Long get() = prefs.getLong(KEY_CRASH_GRANTED_AT, Long.MAX_VALUE)

    /** Incident files the server accepted, or refused for good (their stems): never sent again. */
    var sentReports: Set<String>
        get() = prefs.getStringSet(KEY_SENT_REPORTS, emptySet()).orEmpty().toSet()
        set(value) = prefs.edit { putStringSet(KEY_SENT_REPORTS, value) }

    var lastOkMs: Long
        get() = prefs.getLong(KEY_LAST_OK, 0L)
        set(value) = prefs.edit { putLong(KEY_LAST_OK, value) }

    /** Last failure as `code` (HTTP status, -1 = no network): empty after a success. */
    var lastError: String
        get() = prefs.getString(KEY_LAST_ERROR, "").orEmpty()
        set(value) = prefs.edit { putString(KEY_LAST_ERROR, value) }

    var lastAttemptMs: Long
        get() = prefs.getLong(KEY_LAST_ATTEMPT, 0L)
        set(value) = prefs.edit { putLong(KEY_LAST_ATTEMPT, value) }

    /** Last crash report round that had something to send ([fr.hexoria.volt.ev.telemetry.CrashSendOutcome.encode]). */
    var lastCrashOutcome: String
        get() = prefs.getString(KEY_LAST_CRASH_OUTCOME, "").orEmpty()
        set(value) = prefs.edit { putString(KEY_LAST_CRASH_OUTCOME, value) }

    private companion object {
        const val NAME = "volt_test_telemetry"
        const val KEY_ENABLED = "enabled"
        const val KEY_LOCATION = "location"
        const val KEY_CONSENT_VERSION = "consent_version"
        const val KEY_GRANTED_AT = "granted_at"
        const val KEY_URL = "server_url"
        const val KEY_DEVICE_TOKEN = "device_token"
        const val KEY_SALT = "salt"
        const val KEY_EXIT_WATERMARK = "exit_watermark_ms"
        const val KEY_CRASH_REPORTS = "crash_reports"
        const val KEY_CRASH_GRANTED_AT = "crash_reports_granted_at"
        const val KEY_SENT_REPORTS = "sent_reports"
        const val KEY_LAST_OK = "last_ok_ms"
        const val KEY_LAST_ERROR = "last_error"
        const val KEY_LAST_ATTEMPT = "last_attempt_ms"
        const val KEY_LEVELS = "levels"
        const val KEY_OWN_LEVELS = "own_levels"
        const val KEY_LEVELS_VERSION = "levels_text_version"
        const val KEY_CHOICE_MS = "choice_waiting_ms"
        const val KEY_CHOICE_ERASE = "choice_waiting_erase"
        const val KEY_WIFI_ONLY = "wifi_only"
        const val KEY_LAST_CRASH_OUTCOME = "last_crash_outcome"
    }
}
