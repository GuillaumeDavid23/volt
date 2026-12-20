package fr.hexoria.volt.app.telemetry

import android.content.Context
import androidx.core.content.edit
import app.organicmaps.BuildConfig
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

    /** The tester's address, else the one built into test APKs (BuildConfig.VOLT_TELEMETRY_DEFAULT_URL). */
    var serverUrl: String
        get() = (prefs.getString(KEY_URL, null)?.takeIf { it.isNotBlank() } ?: BuildConfig.VOLT_TELEMETRY_DEFAULT_URL)
            .trim().trimEnd('/')
        set(value) = prefs.edit { putString(KEY_URL, value.trim().trimEnd('/')) }

    var deviceToken: String
        get() = prefs.getString(KEY_DEVICE_TOKEN, "").orEmpty().trim()
        set(value) = prefs.edit { putString(KEY_DEVICE_TOKEN, value.trim()) }

    /** Salt of the pseudonymous ids; a new one unlinks future data from what was sent before. */
    val salt: String
        get() = prefs.getString(KEY_SALT, null) ?: resetSalt()

    fun resetSalt(): String = UUID.randomUUID().toString().also { prefs.edit { putString(KEY_SALT, it) } }

    var exitWatermarkMs: Long
        get() = prefs.getLong(KEY_EXIT_WATERMARK, 0L)
        set(value) = prefs.edit { putLong(KEY_EXIT_WATERMARK, value) }

    /** Separate consent for full crash reports (tombstones hold the last log lines of the app). */
    var crashReports: Boolean
        get() = prefs.getBoolean(KEY_CRASH_REPORTS, false)
        set(value) = prefs.edit {
            putBoolean(KEY_CRASH_REPORTS, value)
            if (value) putLong(KEY_CRASH_GRANTED_AT, System.currentTimeMillis())
        }

    val crashReportsSinceMs: Long get() = prefs.getLong(KEY_CRASH_GRANTED_AT, Long.MAX_VALUE)

    /** Incident files already accepted by the server (their stems). */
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
        const val KEY_LAST_CRASH_OUTCOME = "last_crash_outcome"
    }
}
