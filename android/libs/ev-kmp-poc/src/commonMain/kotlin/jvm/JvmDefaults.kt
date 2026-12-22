// Names that Kotlin/JVM imports by default and libs/ev uses, for the native targets.
@file:Suppress("unused")
@file:OptIn(ExperimentalForeignApi::class)

package kotlin

import kotlin.time.Clock
import kotlin.time.TimeSource
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.toKString

object System {
    private val start = TimeSource.Monotonic.markNow()

    fun currentTimeMillis(): Long = Clock.System.now().toEpochMilliseconds()

    fun getenv(name: String): String? = platform.posix.getenv(name)?.toKString()

    fun nanoTime(): Long = start.elapsedNow().inWholeNanoseconds

    fun arraycopy(src: FloatArray, srcPos: Int, dest: FloatArray, destPos: Int, length: Int) {
        src.copyInto(dest, destPos, srcPos, srcPos + length)
    }
}

object Math {
    const val PI = kotlin.math.PI
    private const val DEGREES_TO_RADIANS = 0.017453292519943295
    private const val RADIANS_TO_DEGREES = 57.29577951308232

    // Same constants as the JDK, so both platforms give the same bits.
    fun toRadians(deg: Double): Double = deg * DEGREES_TO_RADIANS

    fun toDegrees(rad: Double): Double = rad * RADIANS_TO_DEGREES

    fun cos(v: Double): Double = kotlin.math.cos(v)

    fun rint(v: Double): Double = kotlin.math.round(v)

    fun round(v: Double): Long = if (v.isNaN()) 0L else kotlin.math.floor(v + 0.5).toLong()

    fun round(v: Float): Int = if (v.isNaN()) 0 else kotlin.math.floor(v + 0.5f).toInt()

    fun floorMod(a: Int, b: Int): Int = a.mod(b)

    fun floorMod(a: Long, b: Long): Long = a.mod(b)
}

typealias Volatile = kotlin.concurrent.Volatile

/** No lock on iOS: the caller keeps each object on one thread (docs/volt/KMP.md). */
@Target(AnnotationTarget.FUNCTION, AnnotationTarget.PROPERTY_GETTER, AnnotationTarget.PROPERTY_SETTER)
annotation class Synchronized

@Target(AnnotationTarget.FUNCTION, AnnotationTarget.PROPERTY, AnnotationTarget.PROPERTY_GETTER)
annotation class JvmStatic

@Target(AnnotationTarget.FUNCTION, AnnotationTarget.CONSTRUCTOR)
annotation class JvmOverloads

@Target(AnnotationTarget.FIELD, AnnotationTarget.PROPERTY)
annotation class JvmField

inline fun <R> synchronized(@Suppress("UNUSED_PARAMETER") lock: Any, block: () -> R): R = block()

/** The polling thread of the OBD2 source. Not available on iOS yet: its CoreBluetooth transport will drive the loop. */
class Thread(@Suppress("UNUSED_PARAMETER") target: () -> Unit, val name: String) {
    var isDaemon = false

    fun start(): Unit = throw UnsupportedOperationException("No polling thread on this platform: $name")

    fun interrupt() = Unit

    fun join(@Suppress("UNUSED_PARAMETER") ms: Long) = Unit

    companion object {
        fun sleep(@Suppress("UNUSED_PARAMETER") ms: Long): Unit =
            throw UnsupportedOperationException("No blocking wait on this platform")
    }
}

class InterruptedException(message: String? = null) : Exception(message)

fun ByteArray.inputStream(): java.io.ByteArrayInputStream = java.io.ByteArrayInputStream(this)
