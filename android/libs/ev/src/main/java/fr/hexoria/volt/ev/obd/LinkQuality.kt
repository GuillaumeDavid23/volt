package fr.hexoria.volt.ev.obd

import java.util.Locale

/** Why the adapter link went down, as [ObdVehicleDataProvider] saw it. */
enum class LinkLossReason {
    /** The source was stopped: app in the background without navigation, settings changed, driver's choice. */
    STOPPED,

    /** The car stayed silent for [ObdVehicleDataProvider.SLEEP_GRACE_MS]: polling stopped on purpose. */
    VEHICLE_ASLEEP,

    /** Too many timeouts or unreadable answers in a row while polling: the link was reopened. */
    POLL_FAILURES,

    /** Bluetooth error on an open link (socket closed, GATT disconnected, Bluetooth switched off). */
    LINK_ERROR,

    /** Bluetooth permission withdrawn while running. */
    PERMISSION,
}

/** Whether a loss is expected (car off or parked, dormancy, stop) or a reliability problem to investigate. */
enum class LinkLossKind { NORMAL, ABNORMAL }

/**
 * One loss of an open link. A failed attempt to reopen a link that was already down is not a loss: it is counted in
 * [LinkSummary.failedAttempts], so a car left parked does not inflate the number of losses.
 *
 * @param moving navigation was running or the phone moved at driving speed ([ObdVehicleDataProvider.active]).
 * @param reconnectMs time until the link was up again, null while it is still down.
 */
data class LinkEvent(
    val atMs: Long,
    val reason: LinkLossReason,
    val kind: LinkLossKind,
    val moving: Boolean,
    val detail: String?,
    val reconnectMs: Long? = null,
) {
    /** Journal form, parsed back by [LinkQuality.parse]: "link loss kind=ABNORMAL reason=LINK_ERROR moving=true". */
    fun journalText(): String = "link loss kind=$kind reason=$reason moving=$moving" + (detail?.let { ": $it" } ?: "")

    companion object {
        /**
         * The classification rule. Stops and dormancy are always normal. A Bluetooth error is normal on a parked car
         * (the driver walked away, the car was switched off) and abnormal while moving. Polling failures are abnormal
         * unless the car was already known silent (switched off between two reads).
         */
        @JvmStatic
        fun classify(reason: LinkLossReason, moving: Boolean, carWasSilent: Boolean): LinkLossKind = when (reason) {
            LinkLossReason.STOPPED, LinkLossReason.VEHICLE_ASLEEP -> LinkLossKind.NORMAL

            LinkLossReason.POLL_FAILURES -> if (carWasSilent && !moving) LinkLossKind.NORMAL else LinkLossKind.ABNORMAL

            LinkLossReason.LINK_ERROR, LinkLossReason.PERMISSION ->
                if (moving) LinkLossKind.ABNORMAL else LinkLossKind.NORMAL
        }
    }
}

/** Counts of [LinkQuality] for the lab and the journal export. */
data class LinkSummary(
    val losses: Int,
    val normal: Int,
    val abnormal: Int,
    val abnormalWhileMoving: Int,
    val byReason: Map<LinkLossReason, Int>,
    val failedAttempts: Int,
    val reconnections: Int,
    val meanReconnectMs: Long?,
    val maxReconnectMs: Long?,
) {
    /** Lines for the journal export ("# link …"). */
    fun lines(): List<String> = listOf(
        "link losses $losses: normal $normal, abnormal $abnormal (while moving $abnormalWhileMoving)",
        "link losses by reason " + LinkLossReason.entries.joinToString(" ") { "${it.name}=${byReason[it] ?: 0}" },
        "link reopen attempts failed $failedAttempts, reconnections $reconnections, reconnect time mean " +
            ms(meanReconnectMs) + " max " + ms(maxReconnectMs),
    )

    private fun ms(v: Long?) = v?.let { String.format(Locale.ROOT, "%.1f s", it / MS_PER_S) } ?: "-"

    private companion object {
        const val MS_PER_S = 1000.0
    }
}

/**
 * Link-loss history of one source: each loss classified ([LinkEvent.classify]), with the time to reconnect.
 * Thread-safe.
 */
class LinkQuality(private val capacity: Int = MAX_EVENTS) {
    private val events = ArrayDeque<LinkEvent>()
    private var failedAttempts = 0
    private var pendingSinceMs: Long? = null

    /** An open link went down. Returns the classified event. */
    @Synchronized
    fun lost(atMs: Long, reason: LinkLossReason, moving: Boolean, carWasSilent: Boolean, detail: String?): LinkEvent {
        val e = LinkEvent(atMs, reason, LinkEvent.classify(reason, moving, carWasSilent), moving, detail)
        if (events.size >= capacity) events.removeFirst()
        events.addLast(e)
        // A stop or a sleeping car is not waited for: the time until the next start says nothing about the link.
        pendingSinceMs = atMs.takeIf { reason != LinkLossReason.STOPPED && reason != LinkLossReason.VEHICLE_ASLEEP }
        return e
    }

    /** An attempt to open a link that was already down failed. */
    @Synchronized
    fun attemptFailed() {
        failedAttempts++
    }

    /** The link is up at [atMs]: completes the last loss with its reconnection time, returned (null: none). */
    @Synchronized
    fun up(atMs: Long): Long? {
        val since = pendingSinceMs ?: return null
        pendingSinceMs = null
        val last = events.lastOrNull()
        if (last == null || last.reconnectMs != null || last.atMs != since) return null
        events[events.size - 1] = last.copy(reconnectMs = atMs - since)
        return atMs - since
    }

    @Synchronized
    fun events(): List<LinkEvent> = events.toList()

    @Synchronized
    fun summary(): LinkSummary = summarise(events.toList(), failedAttempts)

    companion object {
        const val MAX_EVENTS = 500

        @JvmStatic
        fun summarise(list: List<LinkEvent>, failedAttempts: Int): LinkSummary {
            val reconnects = list.mapNotNull { it.reconnectMs }
            return LinkSummary(
                losses = list.size,
                normal = list.count { it.kind == LinkLossKind.NORMAL },
                abnormal = list.count { it.kind == LinkLossKind.ABNORMAL },
                abnormalWhileMoving = list.count { it.kind == LinkLossKind.ABNORMAL && it.moving },
                byReason = list.groupingBy { it.reason }.eachCount(),
                failedAttempts = failedAttempts,
                reconnections = reconnects.size,
                meanReconnectMs = reconnects.takeIf { it.isNotEmpty() }?.average()?.toLong(),
                maxReconnectMs = reconnects.maxOrNull(),
            )
        }

        private val LOSS = Regex("link loss kind=(\\w+) reason=(\\w+) moving=(true|false)")

        /** Reads back a [LinkEvent.journalText] line, or null. */
        @JvmStatic
        fun parse(atMs: Long, text: String): LinkEvent? {
            val m = LOSS.find(text) ?: return null
            val kind = runCatching { LinkLossKind.valueOf(m.groupValues[1]) }.getOrNull() ?: return null
            val reason = runCatching { LinkLossReason.valueOf(m.groupValues[2]) }.getOrNull() ?: return null
            return LinkEvent(atMs, reason, kind, m.groupValues[3].toBoolean(), null)
        }
    }
}

/**
 * The single seam where the OBD2 layer hands out what it measured and how the link behaved, e.g. for telemetry. Called
 * on the OBD thread: hand over, never block.
 */
interface ObdMeasurementListener {
    /** A value decoded from the car (measured or simulated, see [ObdReading.origin]). */
    fun onReading(reading: ObdReading) = Unit

    /** A power sample derived from voltage and current ([MeasuredEnergyIntegrator]). */
    fun onPowerSample(sample: PowerSample) = Unit

    /** A classified link loss. */
    fun onLinkLoss(event: LinkEvent) = Unit

    /** The link is up again after [LinkEvent.reconnectMs], or for the first time (null). */
    fun onLinkUp(atMs: Long, reconnectMs: Long?) = Unit
}
