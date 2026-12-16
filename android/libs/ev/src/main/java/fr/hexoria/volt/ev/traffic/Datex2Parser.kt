package fr.hexoria.volt.ev.traffic

import java.io.InputStream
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
 * DOM parsing keeps the code short; the national event file is about 2.5 MB (16/12/2026). A streaming
 * parser is a possible optimisation once the feed is fetched in the app.
 */
object Datex2Parser {
    data class Situations(val publishedAtMs: Long?, val events: List<TrafficEvent>)

    data class Measurements(val publishedAtMs: Long?, val values: List<RawSpeed>)

    /** A speed before its site is located: DATEX II puts site coordinates in a separate table. */
    data class RawSpeed(val siteId: String, val speedKmh: Double, val flowVehPerHour: Int?, val measuredAtMs: Long)

    fun parseSituations(input: InputStream, source: TrafficSource): Situations {
        val root = parse(input)
        val publishedAt = root.firstDescendant("publicationTime")?.text()?.let(Iso8601::parseMillis)
        val events = ArrayList<TrafficEvent>()
        for (situation in root.descendants("situation")) {
            for (record in situation.children("situationRecord")) {
                toEvent(record, source)?.let(events::add)
            }
        }
        return Situations(publishedAt, events)
    }

    fun parseMeasurements(input: InputStream): Measurements {
        val root = parse(input)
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
                "probable" -> EventCertainty.PROBABLE
                "riskOf" -> EventCertainty.RISK_OF
                else -> EventCertainty.CERTAIN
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
        )
    }

    private fun eventType(record: Element): TrafficEventType {
        val xsiType = record.getAttributeNS(XSI, "type").substringAfter(':')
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
        val direction = when {
            tpegDirection == "bothWays" || tpegDirection == "allDirections" || relative == "both" -> EventDirection.BOTH
            points.size == 2 && tpegDirection != null && tpegDirection != "unknown" -> EventDirection.ALONG
            else -> EventDirection.UNKNOWN
        }
        val ref = group.firstDescendant("roadNumber")?.text()
            ?: group.descendants("name")
                .firstOrNull { it.firstChild("tpegOtherPointDescriptorType")?.text() == "linkName" }
                ?.firstDescendant("value")?.text()
        return TrafficLocation(points, ref?.let(::normaliseRoadRef), direction)
    }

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

    private fun parse(input: InputStream): Element {
        val factory = DocumentBuilderFactory.newInstance()
        factory.isNamespaceAware = true
        // The feed never needs external entities or a DTD: refuse them (XXE).
        runCatching { factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true) }
        factory.isExpandEntityReferences = false
        return factory.newDocumentBuilder().parse(input).documentElement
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
