package fr.hexoria.volt.app.playupdate

import android.app.Activity

/**
 * New versions of the app from the store it was installed from. Only the build for Google Play has one
 * (src/google, Play In-App Updates); [StoreUpdates] of the other builds gives null. The store downloads, checks and
 * installs: VoltNav never handles an APK here.
 */
interface StoreUpdate {
    enum class State {
        /** Not known yet, or the store cannot tell (no account, no network). */
        UNKNOWN,
        UP_TO_DATE,
        AVAILABLE,
        DOWNLOADING,

        /** Downloaded: installed when the app restarts ([restart]). */
        READY,
    }

    /** [versionCode] of the version the store has, when [state] speaks of one. */
    data class Status(val state: State, val versionCode: Int = 0)

    /** Asks the store. [done] on the main thread, then again each time the download changes state. */
    fun check(done: (Status) -> Unit)

    /** The store asks the user, on [activity], then downloads in the background while the app is used. */
    fun download(activity: Activity)

    /** Installs what is [State.READY]: the app closes and opens again. */
    fun restart()
}
