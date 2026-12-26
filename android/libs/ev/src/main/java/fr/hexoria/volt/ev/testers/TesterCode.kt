package fr.hexoria.volt.ev.testers

import fr.hexoria.volt.ev.maps.DepartmentMaps

/**
 * An invitation: twelve characters, the same in the link, in its QR code and typed by hand. In the link they follow
 * the `#`, which browsers never send: `#CODE`, then the departments whose maps the inviter proposes, `#CODE.80.62`.
 * The server never learns these. The alphabet has no I, L, O or U; look-alikes are read as what was meant.
 */
object TesterCode {
    const val HOST = "volt.hexoria.fr"
    const val PATH = "/invitation"
    private const val ALPHABET = "0123456789ABCDEFGHJKMNPQRSTVWXYZ"
    private const val LENGTH = 12
    private const val GROUP = 4

    /** As many as the QR code of the back office can hold. */
    private const val MAX_DEPARTMENTS = 5

    /** The code in [typed] (a code, or a whole link pasted in the field), or null. */
    fun normalize(typed: String?): String? = normalize(typed, LENGTH)

    internal fun normalize(typed: String?, length: Int): String? {
        val raw = typed?.trim()?.substringAfterLast('#')?.substringBefore('.') ?: return null
        val code = raw.uppercase().filter { it != ' ' && it != '-' }
            .replace('O', '0').replace('I', '1').replace('L', '1')
        return code.takeIf { it.length == length && it.all { c -> c in ALPHABET } }
    }

    /** The departments after the code in [typed], unknown ones left out. */
    fun departments(typed: String?): List<String> = typed?.trim()?.substringAfterLast('#')?.uppercase().orEmpty()
        .split('.').drop(1).filter { DepartmentMaps.of(it).isNotEmpty() }.distinct().take(MAX_DEPARTMENTS)

    fun fromLink(scheme: String?, host: String?, path: String?, fragment: String?): String? =
        if (scheme == "https" && host == HOST && path?.trimEnd('/') == PATH) normalize(fragment) else null

    fun show(code: String): String = code.chunked(GROUP).joinToString("-")
}
