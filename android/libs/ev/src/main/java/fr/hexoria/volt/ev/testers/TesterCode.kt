package fr.hexoria.volt.ev.testers

/**
 * An invitation: twelve characters, the same in the link, in its QR code and typed by hand. In the link they follow
 * the `#`, which browsers never send. The alphabet has no I, L, O or U; look-alikes are read as what was meant.
 */
object TesterCode {
    const val HOST = "volt.hexoria.fr"
    const val PATH = "/invitation"
    private const val ALPHABET = "0123456789ABCDEFGHJKMNPQRSTVWXYZ"
    private const val LENGTH = 12
    private const val GROUP = 4

    /** The code in [typed] (a code, or a whole link pasted in the field), or null. */
    fun normalize(typed: String?): String? = normalize(typed, LENGTH)

    internal fun normalize(typed: String?, length: Int): String? {
        val raw = typed?.trim()?.substringAfterLast('#') ?: return null
        val code = raw.uppercase().filter { it != ' ' && it != '-' }
            .replace('O', '0').replace('I', '1').replace('L', '1')
        return code.takeIf { it.length == length && it.all { c -> c in ALPHABET } }
    }

    fun fromLink(scheme: String?, host: String?, path: String?, fragment: String?): String? =
        if (scheme == "https" && host == HOST && path?.trimEnd('/') == PATH) normalize(fragment) else null

    fun show(code: String): String = code.chunked(GROUP).joinToString("-")
}
