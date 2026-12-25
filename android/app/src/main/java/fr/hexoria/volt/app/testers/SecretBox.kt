package fr.hexoria.volt.app.testers

import android.content.SharedPreferences
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyPermanentlyInvalidatedException
import android.security.keystore.KeyProperties
import android.util.Base64
import androidx.core.content.edit
import java.security.GeneralSecurityException
import java.security.KeyStore
import java.util.concurrent.ConcurrentHashMap
import javax.crypto.AEADBadTagException
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Encrypts the accesses of this phone (private updates, telemetry, tester programme) with a key that never leaves the
 * Android Keystore: a copy of the app's files is useless elsewhere.
 *
 * Some phones have a broken keystore. The value is then kept as before, in the private preferences: losing the access
 * would be worse than what this layer adds. A value that cannot be decrypted reads as empty: for good when the key is
 * another one, or only for now when the keystore does not answer ([locked]).
 */
object SecretBox {
    private const val ALIAS = "volt_access"
    private const val SEALED = "k1:"
    private const val IV_BYTES = 12
    private const val TAG_BITS = 128
    private const val KEY_BITS = 256

    /** What was already opened: the keystore costs milliseconds and is asked from the main thread at start. */
    private val opened = ConcurrentHashMap<String, String>()

    /** Sealed with a key this phone no longer has. */
    private val lost: MutableSet<String> = ConcurrentHashMap.newKeySet()

    /** Replaced in tests, where there is no Android Keystore. Null = no usable key. */
    internal var key: () -> SecretKey? = ::keystoreKey

    /** The secret under [name]; one stored before this class existed is encrypted on the way. */
    fun read(sp: SharedPreferences, name: String): String {
        val raw = sp.getString(name, "").orEmpty()
        if (raw.isEmpty()) return ""
        if (raw.startsWith(SEALED)) return open(raw)
        write(sp, name, raw)
        return raw
    }

    /** The secret under [name] is kept, but the keystore does not open it now: it may later. */
    fun locked(sp: SharedPreferences, name: String): Boolean {
        val raw = sp.getString(name, "").orEmpty()
        return raw.startsWith(SEALED) && open(raw).isEmpty() && raw !in lost
    }

    fun write(sp: SharedPreferences, name: String, value: String) =
        sp.edit { if (value.isEmpty()) remove(name) else putString(name, seal(value)) }

    internal fun seal(plain: String): String = key()?.let { seal(plain, it) } ?: plain

    private fun seal(plain: String, k: SecretKey): String? = try {
        val c = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, k) }
        val out = c.iv + c.doFinal(plain.toByteArray())
        (SEALED + Base64.encodeToString(out, Base64.NO_WRAP)).also { opened[it] = plain }
    } catch (@Suppress("SwallowedException") e: GeneralSecurityException) {
        null
    }

    private fun open(sealed: String): String = opened[sealed] ?: key()?.let { open(sealed, it) }.orEmpty()

    @Suppress("TooGenericExceptionCaught", "SwallowedException")
    private fun open(sealed: String, k: SecretKey): String? = try {
        val bytes = Base64.decode(sealed.removePrefix(SEALED), Base64.NO_WRAP)
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.DECRYPT_MODE, k, GCMParameterSpec(TAG_BITS, bytes, 0, IV_BYTES))
        String(c.doFinal(bytes, IV_BYTES, bytes.size - IV_BYTES)).also { opened[sealed] = it }
    } catch (e: AEADBadTagException) {
        forGood(sealed)
    } catch (e: KeyPermanentlyInvalidatedException) {
        forGood(sealed)
    } catch (e: IllegalArgumentException) {
        forGood(sealed)
    } catch (e: Exception) {
        null // only for now; keystore implementations throw anything, unchecked included
    }

    private fun forGood(sealed: String): String? {
        lost += sealed
        return null
    }

    @Suppress("TooGenericExceptionCaught", "SwallowedException")
    private fun keystoreKey(): SecretKey? = try {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        store.getKey(ALIAS, null) as? SecretKey
            ?: KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").run {
                init(
                    KeyGenParameterSpec.Builder(
                        ALIAS,
                        KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
                    )
                        .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                        .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                        .setKeySize(KEY_BITS)
                        .build(),
                )
                generateKey()
            }
    } catch (e: Exception) {
        null // keystore implementations throw anything, unchecked included
    }

    internal fun resetForTests() {
        opened.clear()
        lost.clear()
        key = ::keystoreKey
    }
}
