package fr.hexoria.volt.ev.traffic

import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.IOException

/**
 * How old traffic data may be. Two thresholds per kind:
 * - after `staleAfter`, data is still shown ("info de 9h03") but routing must not trust it: a closure
 *   becomes [ClosureState.UNCONFIRMED] and measured speeds are ignored;
 * - after `expireAfter`, data is dropped entirely and the edge reports [TrafficCondition.NO_DATA].
 *
 * Events are aged from the feed's [FeedTimes.referenceMs] (producer publication time), speeds from
 * each measurement time. A reported queue additionally needs its own observation to be recent
 * ([congestionMaxAgeMs]): an old queue left in a fresh file is not a current queue.
 */
data class FreshnessPolicy(
    val eventsStaleAfterMs: Long = 30 * MINUTE,
    val eventsExpireAfterMs: Long = 6 * HOUR,
    val speedsStaleAfterMs: Long = 15 * MINUTE,
    val speedsExpireAfterMs: Long = 30 * MINUTE,
    val congestionMaxAgeMs: Long = 20 * MINUTE,
    /** A timestamp further in the future than this is a clock problem: treated as stale, never as fresh. */
    val clockToleranceMs: Long = 5 * MINUTE,
) {
    enum class Age { FRESH, STALE, EXPIRED }

    fun eventsAge(timestampMs: Long, nowMs: Long) =
        classify(timestampMs, nowMs, eventsStaleAfterMs, eventsExpireAfterMs)

    fun speedAge(timestampMs: Long, nowMs: Long) = classify(timestampMs, nowMs, speedsStaleAfterMs, speedsExpireAfterMs)

    fun isCurrentObservation(timestampMs: Long?, nowMs: Long): Boolean {
        if (timestampMs == null) return false
        val age = nowMs - timestampMs
        return age >= -clockToleranceMs && age <= congestionMaxAgeMs
    }

    private fun classify(timestampMs: Long, nowMs: Long, staleMs: Long, expireMs: Long): Age {
        val age = nowMs - timestampMs
        return when {
            age < -clockToleranceMs -> Age.STALE
            age > expireMs -> Age.EXPIRED
            age > staleMs -> Age.STALE
            else -> Age.FRESH
        }
    }

    companion object {
        const val MINUTE = 60_000L
        const val HOUR = 60 * MINUTE
    }
}

/**
 * The last valid copy of a downloaded file. Only a file that parsed successfully is ever stored, so a
 * truncated or broken download never replaces a usable one.
 *
 * @param changedAtMs download time of this content (not updated when the server sends the same bytes).
 * @param checkedAtMs last time the server was reached and confirmed this content (200 identical or 304).
 */
data class StoredFeed(
    val providerId: String,
    val feed: String,
    val changedAtMs: Long,
    val checkedAtMs: Long,
    val etag: String?,
    val bytes: ByteArray,
) {
    override fun equals(other: Any?): Boolean = other is StoredFeed &&
        providerId == other.providerId &&
        feed == other.feed &&
        changedAtMs == other.changedAtMs &&
        checkedAtMs == other.checkedAtMs &&
        etag == other.etag &&
        bytes.contentEquals(other.bytes)

    override fun hashCode(): Int = 31 * (31 * providerId.hashCode() + feed.hashCode()) + changedAtMs.hashCode()
}

/** Persistence of raw feeds. */
interface TrafficStore {
    fun load(providerId: String, feed: String): StoredFeed?

    fun save(feed: StoredFeed)
}

class InMemoryTrafficStore : TrafficStore {
    private val feeds = HashMap<Pair<String, String>, StoredFeed>()

    @Synchronized
    override fun load(providerId: String, feed: String): StoredFeed? = feeds[providerId to feed]

    @Synchronized
    override fun save(feed: StoredFeed) {
        feeds[feed.providerId to feed.feed] = feed
    }
}

/**
 * One file per feed in [dir]. Writes go to a temporary file, are synced, then renamed over the old
 * one, so a crash or a full disk leaves the previous copy intact. A file that cannot be read back
 * (corrupted, older format) is ignored: no cache rather than wrong data.
 */
class FileTrafficStore(private val dir: File) : TrafficStore {
    @Synchronized
    override fun load(providerId: String, feed: String): StoredFeed? {
        val file = fileFor(providerId, feed)
        if (!file.isFile) return null
        return try {
            DataInputStream(file.inputStream().buffered()).use { input -> read(input, providerId, feed) }
        } catch (_: IOException) {
            null
        }
    }

    private fun read(input: DataInputStream, providerId: String, feed: String): StoredFeed? {
        val version = input.readInt()
        val changedAt = input.readLong()
        val checkedAt = input.readLong()
        val etag = input.readUTF().ifEmpty { null }
        val size = input.readInt()
        if (version != FORMAT_VERSION || size !in 0..Datex2Parser.MAX_BYTES) return null
        val bytes = ByteArray(size)
        input.readFully(bytes)
        return StoredFeed(providerId, feed, changedAt, checkedAt, etag, bytes)
    }

    @Synchronized
    override fun save(feed: StoredFeed) {
        dir.mkdirs()
        val target = fileFor(feed.providerId, feed.feed)
        val tmp = File(dir, target.name + ".tmp")
        FileOutputStream(tmp).use { out ->
            val data = DataOutputStream(out.buffered())
            data.writeInt(FORMAT_VERSION)
            data.writeLong(feed.changedAtMs)
            data.writeLong(feed.checkedAtMs)
            data.writeUTF(feed.etag.orEmpty())
            data.writeInt(feed.bytes.size)
            data.write(feed.bytes)
            data.flush()
            out.fd.sync()
        }
        if (!tmp.renameTo(target)) {
            tmp.delete()
            throw IOException("Cannot replace $target")
        }
    }

    private fun fileFor(providerId: String, feed: String): File {
        require(SAFE_NAME.matches(providerId) && SAFE_NAME.matches(feed)) { "Unsafe name: $providerId/$feed" }
        return File(dir, "$providerId-$feed.feed")
    }

    private companion object {
        const val FORMAT_VERSION = 1
        val SAFE_NAME = Regex("^[a-z0-9-]{1,40}$")
    }
}
