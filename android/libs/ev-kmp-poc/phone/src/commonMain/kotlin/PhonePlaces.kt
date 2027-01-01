package fr.hexoria.volt.phone

import fr.hexoria.volt.ev.places.PlaceShortcut
import fr.hexoria.volt.ev.places.PlaceShortcutCodec
import fr.hexoria.volt.ev.places.ShortcutKind
import java.io.File

/** Home or Work, as the driver set it. */
class PhonePlace internal constructor(place: PlaceShortcut) {
    val kind: ShortcutKind = place.kind
    val name: String = place.name
    val latitude: Double = place.lat
    val longitude: Double = place.lon
}

/** Home and Work, in the text form of Android. They stay on the phone and are sent nowhere. */
class PhonePlaces(private val folder: String) {
    fun get(kind: ShortcutKind): PhonePlace? =
        file(kind).takeIf { it.isFile }?.let { PlaceShortcutCodec.decode(kind, it.readText()) }?.let(::PhonePlace)

    /** False for something that is not a place: what was set before stays. */
    fun set(kind: ShortcutKind, name: String, latitude: Double, longitude: Double): Boolean {
        if (name.isBlank() || !PlaceShortcut.isValidPosition(latitude, longitude)) return false
        file(kind).writeText(PlaceShortcutCodec.encode(PlaceShortcut(kind, name, latitude, longitude)))
        return true
    }

    fun clear(kind: ShortcutKind) {
        file(kind).delete()
        setCharge(kind, 0.0)
    }

    /** Power of the usual charge there, 0 when the driver did not say there is one. */
    fun chargeKw(kind: ShortcutKind): Double =
        chargeFile(kind).takeIf { it.isFile }?.readText()?.toDoubleOrNull()?.takeIf { it > 0 } ?: 0.0

    fun setCharge(kind: ShortcutKind, kw: Double) {
        if (kw > 0) chargeFile(kind).writeText("$kw") else chargeFile(kind).delete()
    }

    private fun chargeFile(kind: ShortcutKind) = File(folder, "volt_place_charge_${kind.key}.txt")

    private fun file(kind: ShortcutKind) = File(folder, "volt_place_${kind.key}.txt")
}
