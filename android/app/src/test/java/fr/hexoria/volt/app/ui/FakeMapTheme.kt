package fr.hexoria.volt.app.ui

import app.organicmaps.sdk.MapTheme

/** The native setting is not available in JVM tests. */
class FakeMapTheme(var value: MapTheme = MapTheme.Clarte) : VoltSettings.MapThemeSetting {
    override fun get() = value

    override fun set(value: MapTheme) {
        this.value = value
    }
}
