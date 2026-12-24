package fr.hexoria.volt.ev.packs

import java.math.BigInteger
import java.security.MessageDigest

/**
 * Ed25519 signature check (RFC 8032 §5.1.7) for the data catalog and manifests (docs/volt/DATA_KEYS.md). Android
 * only has Ed25519 from API 33 and the app starts at 21, so the check is done here, with BigInteger: a few
 * milliseconds per manifest, enough for files signed once per release. Verification only: no key ever on the phone.
 */
object Ed25519 {
    private val P = BigInteger.ONE.shiftLeft(255).subtract(BigInteger.valueOf(19))
    private val L = BigInteger.ONE.shiftLeft(252).add(BigInteger("27742317777372353535851937790883648493"))
    private val D = BigInteger.valueOf(-121665).multiply(BigInteger.valueOf(121666).modInverse(P)).mod(P)
    private val I = BigInteger.valueOf(2).modPow(P.subtract(BigInteger.ONE).divide(BigInteger.valueOf(4)), P)
    private val TWO = BigInteger.valueOf(2)

    private class Point(val x: BigInteger, val y: BigInteger, val z: BigInteger, val t: BigInteger)

    private val B: Point = run {
        val y = BigInteger.valueOf(4).multiply(BigInteger.valueOf(5).modInverse(P)).mod(P)
        val x = recoverX(y, 0)!!
        Point(x, y, BigInteger.ONE, x.multiply(y).mod(P))
    }
    private val ZERO = Point(BigInteger.ZERO, BigInteger.ONE, BigInteger.ONE, BigInteger.ZERO)

    /** True if [signature] (64 bytes) of [message] verifies with the 32-byte [publicKey]. Never throws. */
    fun verify(publicKey: ByteArray, message: ByteArray, signature: ByteArray): Boolean {
        if (publicKey.size != KEY_BYTES || signature.size != SIG_BYTES) return false
        val a = decode(publicKey) ?: return false
        val rBytes = signature.copyOfRange(0, KEY_BYTES)
        val r = decode(rBytes) ?: return false
        val s = littleEndian(signature.copyOfRange(KEY_BYTES, SIG_BYTES))
        if (s >= L) return false
        val h = MessageDigest.getInstance("SHA-512").run {
            update(rBytes)
            update(publicKey)
            update(message)
            littleEndian(digest()).mod(L)
        }
        return equal(multiply(B, s), add(r, multiply(a, h)))
    }

    /** Raw 32-byte key from a PEM "PUBLIC KEY" (SubjectPublicKeyInfo of Ed25519, as openssl writes it). */
    fun publicKeyFromPem(pem: String): ByteArray {
        val body = pem.lines().filterNot { it.startsWith("-----") }.joinToString("").trim()
        val der = java.util.Base64.getDecoder().decode(body)
        require(
            der.size == SPKI_PREFIX.size + KEY_BYTES && der.copyOfRange(0, SPKI_PREFIX.size).contentEquals(SPKI_PREFIX),
        ) {
            "not an Ed25519 public key"
        }
        return der.copyOfRange(SPKI_PREFIX.size, der.size)
    }

    private const val KEY_BYTES = 32
    private const val SIG_BYTES = 64
    private val SPKI_PREFIX = byteArrayOf(0x30, 0x2a, 0x30, 0x05, 0x06, 0x03, 0x2b, 0x65, 0x70, 0x03, 0x21, 0x00)

    private fun littleEndian(b: ByteArray) = BigInteger(1, b.reversedArray())

    private fun recoverX(y: BigInteger, sign: Int): BigInteger? {
        if (y >= P) return null
        val y2 = y.multiply(y)
        val x2 = y2.subtract(BigInteger.ONE).multiply(D.multiply(y2).add(BigInteger.ONE).modInverse(P)).mod(P)
        if (x2.signum() == 0) return if (sign == 1) null else BigInteger.ZERO
        var x = x2.modPow(P.add(BigInteger.valueOf(3)).divide(BigInteger.valueOf(8)), P)
        if (x.multiply(x).subtract(x2).mod(P).signum() != 0) x = x.multiply(I).mod(P)
        if (x.multiply(x).subtract(x2).mod(P).signum() != 0) return null
        if (x.testBit(0) != (sign == 1)) x = P.subtract(x)
        return x
    }

    private fun decode(b: ByteArray): Point? {
        val sign = (b[KEY_BYTES - 1].toInt() shr 7) and 1
        val copy = b.copyOf()
        copy[KEY_BYTES - 1] = (copy[KEY_BYTES - 1].toInt() and 0x7f).toByte()
        val y = littleEndian(copy)
        val x = recoverX(y, sign) ?: return null
        return Point(x, y, BigInteger.ONE, x.multiply(y).mod(P))
    }

    private fun add(p: Point, q: Point): Point {
        val a = p.y.subtract(p.x).multiply(q.y.subtract(q.x)).mod(P)
        val b = p.y.add(p.x).multiply(q.y.add(q.x)).mod(P)
        val c = TWO.multiply(p.t).multiply(q.t).multiply(D).mod(P)
        val d = TWO.multiply(p.z).multiply(q.z).mod(P)
        val e = b.subtract(a)
        val f = d.subtract(c)
        val g = d.add(c)
        val h = b.add(a)
        return Point(e.multiply(f).mod(P), g.multiply(h).mod(P), f.multiply(g).mod(P), e.multiply(h).mod(P))
    }

    private fun multiply(p: Point, scalar: BigInteger): Point {
        var result = ZERO
        var addend = p
        for (i in 0 until scalar.bitLength()) {
            if (scalar.testBit(i)) result = add(result, addend)
            addend = add(addend, addend)
        }
        return result
    }

    private fun equal(p: Point, q: Point): Boolean =
        p.x.multiply(q.z).subtract(q.x.multiply(p.z)).mod(P).signum() == 0 &&
            p.y.multiply(q.z).subtract(q.y.multiply(p.z)).mod(P).signum() == 0
}
