package fr.hexoria.volt.app

import app.organicmaps.BuildConfig

/**
 * Development tools (OBD2 lab, energy lab, OBD2 simulator): debug builds only. Release, beta and profileable
 * builds, the ones that may reach testers through Google Play, never show them.
 */
object VoltDevTools {
    @JvmStatic
    val enabled: Boolean get() = BuildConfig.VOLT_DEV_TOOLS
}
