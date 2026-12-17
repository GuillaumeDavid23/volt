package fr.hexoria.volt.ev.traffic

import java.io.ByteArrayInputStream
import java.util.Calendar
import javax.xml.XMLConstants
import javax.xml.parsers.DocumentBuilderFactory
import org.w3c.dom.Element
import org.w3c.dom.Node

/**
 * Reads the DATEX II 2.x publications of the French national access point (Bison Futé "tipi" server):
 * `SituationPublication` (events) and `MeasuredDataPublication` (speeds at counting stations).
 *
 * Only the fields Volt needs are read. Unknown record types become [TrafficEventType.OTHER] instead of
 * being dropped, so a closure published under an unexpected type is still shown to the driver.
 * Records without coordinates are skipped: they cannot be placed on the map.
 *
 * DOM parsing keeps the code short; the national event file is about 2.5 MB (16/12/2026). Input is
 * capped at [MAX_BYTES]. Any problem (truncated file, wrong publication type, DTD) throws
 * [TrafficFormatException] so the caller keeps its last valid copy.
 */
object Datex2Parser {
    /** 8 MB: three times the national event file of 16/12/2026. */
    const val MAX_BYTES = 8 * 1024 * 1024

    data class Situations(val publishedAtMs: Long?, val events: List<TrafficEvent>)

    data class Measurements(val publishedAtMs: Long?, val values: List<RawSpeed>)

    /** A speed before its site is located: DATEX II puts site coordinates in a separate table. */
    data class RawSpeed(val siteId: String, val speedKmh: Double, val flowVehPerHour: Int?, val measuredAtMs: Long)

    fun parseSituations(bytes: ByteArray, source: TrafficSource): Situations {
        val root = parse(bytes)
        requirePublication(root, "SituationPublication")
        val publishedAt = root.firstDescendant("publicationTime")?.text()?.let(Iso8601::parseMillis)
        val events = ArrayList<TrafficEvent>()
        for (situation in root.descendants("situation")) {
            for (record in situation.children("situationRecord")) {
                toEvent(record, source)?.let(events::add)
            }
        }
        return Situations(publishedAt, events)
    }

    fun parseMeasurements(bytes: ByteArray): Measurements {
        val root = parse(bytes)
        requirePublication(root, "MeasuredDataPublication")
        val publishedAt = root.firstDescendant("publicationTime")?.text()?.let(Iso8601::parseMillis)
        val values = ArrayList<RawSpeed>()
        for (site in root.descendants("siteMeasurements")) {
            val siteId = site.firstChild("measurementSiteReference")?.getAttribute("id")
            val time = site.firstChild("measurementTimeDefault")?.text()?.let(Iso8601::parseMillis)
            // Speed 0 with flow 0 means "no vehicle measured", not a standstill: skipped.
            val speed = site.firstDescendant("speed")?.text()?.toDoubleOrNull()?.takeIf { it > 0.0 }
            if (!siteId.isNullOrEmpty() && time != null && speed != null) {
                val flow = site.firstDescendant("vehicleFlowRate")?.text()?.toIntOrNull()
                values += RawSpeed(siteId, speed, flow, time)
            }
        }
        return Measurements(publishedAt, values)
    }

    private fun toEvent(record: Element, source: TrafficSource): TrafficEvent? {
        val location = record.firstChild("groupOfLocations")?.let(::toLocation) ?: return null
        val id = record.getAttribute("id").ifEmpty { return null }
        val validity = record.firstChild("validity")
        if (validity?.firstChild("validityStatus")?.text() == "suspended") return null
        val spec = validity?.firstChild("validityTimeSpecification")
        return TrafficEvent(
            id = id,
            type = eventType(record),
            certainty = when (record.firstChild("probabilityOfOccurrence")?.text()) {
                "certain" -> EventCertainty.CERTAIN
                "probable" -> EventCertainty.PROBABLE
                "riskOf" -> EventCertainty.RISK_OF
                else -> EventCertainty.UNKNOWN
            },
            location = location,
            startMs = spec?.firstChild("overallStartTime")?.text()?.let(Iso8601::parseMillis),
            endMs = spec?.firstChild("overallEndTime")?.text()?.let(Iso8601::parseMillis),
            versionMs = record.firstChild("situationRecordVersionTime")?.text()?.let(Iso8601::parseMillis),
            description = record.descendants("generalPublicComment")
                .mapNotNull { it.firstDescendant("value")?.text() }
                .joinToString(" · ")
                .ifEmpty { null },
            source = source,
            observedMs = record.firstChild("situationRecordObservationTime")?.text()?.let(Iso8601::parseMillis),
            schedule = spec?.let(::schedule) ?: ValiditySchedule.Continuous,
            producer = record.firstChild("source")?.firstChild("sourceIdentification")?.text()?.let(::producerName),
            safety = safetyCategory(record),
            officialDiversion = if (xsiType(record) == "ReroutingManagement") {
                record.descendants("generalPublicComment")
                    .firstOrNull { it.firstChild("commentType")?.text() == "description" }
                    ?.firstDescendant("value")?.text() ?: "Déviation"
            } else {
                null
            },
        )
    }

    /**
     * "Direction interdépartementale des routes/DIR Nord" → "DIR Nord", "Société concessionnaire
     * d'autoroute/APRR" → "APRR"; other "organisation/unit" values are kept whole ("Gendarmerie – CORG").
     */
    internal fun producerName(raw: String): String? {
        val parts = raw.split('/').map { it.trim() }.filter { it.isNotEmpty() }
        return when {
            parts.isEmpty() -> null
            parts.size >= 2 && PARENT_ORGANISATIONS.any { parts[0].startsWith(it, ignoreCase = true) } -> parts.last()
            else -> parts.joinToString(" – ")
        }
    }

    private val PARENT_ORGANISATIONS = listOf("Direction interdépartementale des routes", "Société concessionnaire")

    private fun xsiType(record: Element) = record.getAttributeNS(XSI, "type").substringAfter(':')

    /**
     * Safety-related minimum information (règlement (UE) 886/2013). Only what the record states is used:
     * "unsecured" or "unmanaged" are not published as such, so an accident is an accident area and no record
     * is classified [SafetyCategory.UNMANAGED_BLOCKAGE] until a feed says so.
     */
    private fun safetyCategory(record: Element): SafetyCategory? {
        fun has(tag: String, values: Set<String>) = record.descendants(tag).any { it.text() in values }
        return when (xsiType(record)) {
            "Accident" -> SafetyCategory.UNSECURED_ACCIDENT_AREA

            "VehicleObstruction" -> if (has("vehicleObstructionType", setOf("vehicleOnWrongCarriageway"))) {
                SafetyCategory.WRONG_WAY_DRIVER
            } else {
                SafetyCategory.OBSTACLE_ON_ROAD
            }

            "AnimalPresenceObstruction", "GeneralObstruction", "EnvironmentalObstruction" ->
                SafetyCategory.OBSTACLE_ON_ROAD

            "WeatherRelatedRoadConditions", "NonWeatherRelatedRoadConditions" -> SafetyCategory.SLIPPERY_ROAD

            "PoorEnvironmentConditions" -> if (has("poorEnvironmentType", VISIBILITY)) {
                SafetyCategory.REDUCED_VISIBILITY
            } else {
                null
            }

            "MaintenanceWorks", "ConstructionWorks" -> if (has("roadworksDuration", SHORT_TERM)) {
                SafetyCategory.SHORT_TERM_ROADWORKS
            } else {
                null
            }

            else -> null
        }
    }

    private val SHORT_TERM = setOf("shortTerm", "veryShortTerm")

    private val VISIBILITY = setOf(
        "fog", "denseFog", "freezingFog", "patchyFog", "smokeHazard", "sprayHazard", "visibilityReduced",
        "heavySnowfall", "blowingSnow", "sandStorms", "duststorms",
    )

    /**
     * Interprets one `validPeriod` made of a daily time window and optional week days. Anything else
     * (several periods, exceptions, absolute sub-periods, a name only) is kept as uninterpretable: such
     * an event is shown but never confirms a closure.
     */
    private fun schedule(spec: Element): ValiditySchedule {
        val valid = spec.children("validPeriod")
        val exceptions = spec.children("exceptionPeriod")
        if (valid.isEmpty() && exceptions.isEmpty()) return ValiditySchedule.Continuous
        val names = (valid + exceptions).mapNotNull { it.firstDescendant("value")?.text() }
        val text = names.joinToString(" / ").ifEmpty { "période non décrite" }
        val period = valid.singleOrNull()
        val window = period?.firstChild("recurringTimePeriodOfDay")
        val absolute = period?.firstChild("startOfPeriod") ?: period?.firstChild("endOfPeriod")
        if (exceptions.isNotEmpty() || window == null || absolute != null) return ValiditySchedule.Uninterpretable(text)
        val start = window.firstDescendant("startTimeOfPeriod")?.text()?.let(::minuteOfDay)
        val end = window.firstDescendant("endTimeOfPeriod")?.text()?.let(::minuteOfDay)
        val dayNames = period.descendants("applicableDay").map { it.text() }
        val days = dayNames.map { DAYS[it] }
        val knownDays = days.filterNotNull()
        if (start == null || end == null || knownDays.size != days.size) return ValiditySchedule.Uninterpretable(text)
        return if (start == end) {
            ValiditySchedule.Uninterpretable(text)
        } else {
            ValiditySchedule.Recurring(knownDays.toSet().ifEmpty { null }, start, end)
        }
    }

    private fun minuteOfDay(text: String): Int? {
        val m = Regex("^(\\d{1,2}):(\\d{2})(?::\\d{2}(?:\\.\\d+)?)?").find(text) ?: return null
        val h = m.groupValues[1].toInt()
        val min = m.groupValues[2].toInt()
        return if (h in 0..24 && min in 0..59) (h * 60 + min).coerceAtMost(24 * 60) else null
    }

    private val DAYS = mapOf(
        "monday" to Calendar.MONDAY,
        "tuesday" to Calendar.TUESDAY,
        "wednesday" to Calendar.WEDNESDAY,
        "thursday" to Calendar.THURSDAY,
        "friday" to Calendar.FRIDAY,
        "saturday" to Calendar.SATURDAY,
        "sunday" to Calendar.SUNDAY,
    )

    private fun eventType(record: Element): TrafficEventType {
        val xsiType = xsiType(record)
        val management = record.firstChild("roadOrCarriagewayOrLaneManagementType")?.text()
        return when (xsiType) {
            "RoadOrCarriagewayOrLaneManagement" -> when (management) {
                "roadClosed", "carriagewayClosures", "closedPermanentlyForTheWinter" -> TrafficEventType.CLOSURE
                else -> TrafficEventType.LANE_RESTRICTION
            }

            "MaintenanceWorks", "ConstructionWorks" -> TrafficEventType.ROADWORKS

            "Accident" -> TrafficEventType.ACCIDENT

            "VehicleObstruction", "GeneralObstruction", "AnimalPresenceObstruction",
            "EnvironmentalObstruction", "InfrastructureDamageObstruction",
            -> TrafficEventType.OBSTRUCTION

            "AbnormalTraffic" -> TrafficEventType.CONGESTION

            "SpeedManagement" -> TrafficEventType.SPEED_RESTRICTION

            "WeatherRelatedRoadConditions", "PoorEnvironmentConditions" -> TrafficEventType.WEATHER

            else -> TrafficEventType.OTHER
        }
    }

    private fun toLocation(group: Element): TrafficLocation? {
        val linear = group.firstDescendant("tpegLinearLocation")
        val points: List<GeoPoint>
        val tpegDirection: String?
        if (linear != null) {
            val from = linear.firstChild("from")?.let(::coordinates)
            val to = linear.firstChild("to")?.let(::coordinates)
            points = listOfNotNull(from, to)
            tpegDirection = linear.firstChild("tpegDirection")?.text()
        } else {
            val point = group.firstDescendant("tpegPointLocation")
            points = listOfNotNull(point?.firstDescendant("pointCoordinates")?.let(::latLon))
            tpegDirection = point?.firstChild("tpegDirection")?.text()
        }
        if (points.isEmpty()) return null
        val relative = group.firstDescendant("directionRelativeOnLinearSection")?.text()
            ?: group.firstDescendant("directionRelativeAtPoint")?.text()
        val heading = tpegDirection?.let { CARDINAL_HEADINGS[it] }
        val direction = when {
            tpegDirection == "bothWays" || tpegDirection == "allDirections" || relative == "both" -> EventDirection.BOTH
            points.size == 2 && tpegDirection != null && tpegDirection != "unknown" -> linearDirection(points, heading)
            else -> EventDirection.UNKNOWN
        }
        val ref = group.firstDescendant("roadNumber")?.text()
            ?: group.descendants("name")
                .firstOrNull { it.firstChild("tpegOtherPointDescriptorType")?.text() == "linkName" }
                ?.firstDescendant("value")?.text()
        val pointHeading = heading.takeIf { points.size == 1 && direction != EventDirection.BOTH }
        return TrafficLocation(points, ref?.let(::normaliseRoadRef), direction, pointHeading)
    }

    /**
     * from→to gives the direction of a linear event. When the provider also gives a cardinal direction
     * and the two disagree by more than 90° (12 of 198 linear events on 16/12/2026), the direction is
     * unknown rather than guessed.
     */
    private fun linearDirection(points: List<GeoPoint>, heading: Double?): EventDirection {
        if (heading == null || points[0] == points[1]) return EventDirection.ALONG
        val bearing = TrafficMatcher.bearingDeg(points[0], points[1])
        return if (TrafficMatcher.angleDiff(bearing, heading) <= 90.0) EventDirection.ALONG else EventDirection.UNKNOWN
    }

    private val CARDINAL_HEADINGS = mapOf(
        "northBound" to 0.0,
        "northEastBound" to 45.0,
        "eastBound" to 90.0,
        "southEastBound" to 135.0,
        "southBound" to 180.0,
        "southWestBound" to 225.0,
        "westBound" to 270.0,
        "northWestBound" to 315.0,
    )

    private fun coordinates(point: Element): GeoPoint? = point.firstDescendant("pointCoordinates")?.let(::latLon)

    private fun latLon(e: Element): GeoPoint? {
        val lat = e.firstChild("latitude")?.text()?.toDoubleOrNull() ?: return null
        val lon = e.firstChild("longitude")?.text()?.toDoubleOrNull() ?: return null
        return if (lat in -90.0..90.0 && lon in -180.0..180.0) GeoPoint(lat, lon) else null
    }

    /** `A0016` → `A16`, `N0025` → `N25`, `D 8` → `D8`, `RN 25` → `N25`. Other strings are kept trimmed. */
    fun normaliseRoadRef(raw: String): String? {
        val compact = raw.replace(" ", "").uppercase()
        if (compact.isEmpty()) return null
        val match = ROAD_REF.matchEntire(compact) ?: return compact
        val prefix = match.groupValues[1].removePrefix("R")
        val number = match.groupValues[2].trimStart('0').ifEmpty { "0" }
        return prefix + number + match.groupValues[3]
    }

    private val ROAD_REF = Regex("^(A|N|D|RN|RD|M|E)0*(\\d+)([A-Z]?)$")
    private const val XSI = "http://www.w3.org/2001/XMLSchema-instance"

    private fun checkInput(bytes: ByteArray) {
        if (bytes.size > MAX_BYTES) throw TrafficFormatException("File too large: ${bytes.size} bytes")
        // A DATEX II feed never needs a DTD. Rejecting any DOCTYPE before parsing blocks external and
        // expanding entities (XXE, "billion laughs") whatever the platform parser supports: Android's
        // parser does not implement the Xerces feature flags, so they cannot be the only protection.
        if (containsDoctype(bytes)) throw TrafficFormatException("DOCTYPE refused")
    }

    private fun parse(bytes: ByteArray): Element {
        checkInput(bytes)
        val factory = DocumentBuilderFactory.newInstance()
        factory.isNamespaceAware = true
        factory.isExpandEntityReferences = false
        factory.isXIncludeAware = false
        trySecureFeature(factory, XMLConstants.FEATURE_SECURE_PROCESSING)
        trySecureFeature(factory, "http://apache.org/xml/features/disallow-doctype-decl")
        return try {
            factory.newDocumentBuilder().parse(ByteArrayInputStream(bytes)).documentElement
        } catch (e: org.xml.sax.SAXException) {
            throw TrafficFormatException("Malformed XML: ${e.message}", e)
        } catch (e: java.io.IOException) {
            throw TrafficFormatException("Unreadable XML: ${e.message}", e)
        }
    }

    /** Defence in depth only: [containsDoctype] is the guarantee. Unsupported flags are expected on Android. */
    private fun trySecureFeature(factory: DocumentBuilderFactory, feature: String) {
        try {
            factory.setFeature(feature, true)
        } catch (_: javax.xml.parsers.ParserConfigurationException) {
            // Not supported by this platform parser; the DOCTYPE pre-check still applies.
        }
    }

    internal fun containsDoctype(bytes: ByteArray): Boolean {
        // DOCTYPE must precede the root element; ASCII search is enough for UTF-8 and ISO-8859 inputs.
        val head = String(bytes, 0, minOf(bytes.size, DOCTYPE_SCAN_BYTES), Charsets.ISO_8859_1)
        return head.contains("<!DOCTYPE", ignoreCase = true) || head.contains("<!ENTITY", ignoreCase = true)
    }

    private const val DOCTYPE_SCAN_BYTES = 64 * 1024

    private fun requirePublication(root: Element, expected: String) {
        val publication = root.firstDescendant("payloadPublication")
            ?: throw TrafficFormatException("No payloadPublication")
        val type = publication.getAttributeNS(XSI, "type").substringAfter(':')
        if (type != expected) throw TrafficFormatException("Expected $expected, got '$type'")
    }

    private fun Element.text(): String = textContent.trim()

    private fun Element.children(localName: String): List<Element> {
        val result = ArrayList<Element>()
        var n = firstChild
        while (n != null) {
            if (n.nodeType == Node.ELEMENT_NODE && n.localName == localName) result += n as Element
            n = n.nextSibling
        }
        return result
    }

    private fun Element.firstChild(localName: String): Element? = children(localName).firstOrNull()

    private fun Element.descendants(localName: String): List<Element> {
        val list = getElementsByTagNameNS("*", localName)
        return (0 until list.length).map { list.item(it) as Element }
    }

    private fun Element.firstDescendant(localName: String): Element? =
        getElementsByTagNameNS("*", localName).item(0) as Element?
}

/** The file is not a usable DATEX II publication: keep the previous valid copy. */
class TrafficFormatException(message: String, cause: Throwable? = null) : Exception(message, cause)

/** Minimal ISO 8601 reader (`2026-12-16T09:03:35.821+01:00`): java.time is not available at minSdk 21. */
object Iso8601 {
    private val PATTERN = Regex(
        "^(\\d{4})-(\\d{2})-(\\d{2})T(\\d{2}):(\\d{2}):(\\d{2})(?:\\.(\\d{1,9}))?(Z|[+-]\\d{2}:?\\d{2})$",
    )

    fun parseMillis(text: String): Long? {
        val m = PATTERN.matchEntire(text.trim()) ?: return null
        val g = m.groupValues
        val days = daysFromCivil(g[1].toInt(), g[2].toInt(), g[3].toInt())
        val seconds = days * 86_400L + g[4].toInt() * 3600L + g[5].toInt() * 60L + g[6].toInt()
        val millis = g[7].padEnd(3, '0').take(3).toInt()
        val offsetSeconds = if (g[8] == "Z") {
            0
        } else {
            val digits = g[8].substring(1).replace(":", "")
            val sign = if (g[8][0] == '-') -1 else 1
            sign * (digits.substring(0, 2).toInt() * 3600 + digits.substring(2, 4).toInt() * 60)
        }
        return (seconds - offsetSeconds) * 1000L + millis
    }

    // Howard Hinnant's days_from_civil.
    private fun daysFromCivil(year: Int, month: Int, day: Int): Long {
        val y = if (month <= 2) year - 1 else year
        val era = (if (y >= 0) y else y - 399) / 400
        val yoe = y - era * 400
        val mp = (month + 9) % 12
        val doy = (153 * mp + 2) / 5 + day - 1
        val doe = yoe * 365 + yoe / 4 - yoe / 100 + doy
        return era * 146_097L + doe - 719_468L
    }
}
