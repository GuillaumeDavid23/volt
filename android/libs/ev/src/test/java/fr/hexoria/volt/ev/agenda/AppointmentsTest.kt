package fr.hexoria.volt.ev.agenda

import java.time.Instant
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AppointmentsTest {
    private val paris = ZoneId.of("Europe/Paris")

    /** A winter hour of Paris, with the only calls the iPhone build has too. */
    private fun ms(text: String) = Instant.parse("$text:00Z").toEpochMilli() - 3_600_000L
    private fun address(text: String) = AppointmentPlace.parse(text) as AppointmentPlace.Address

    private val leclerc = "25 rue du Marechal Leclerc 62000 Arras"

    @Test
    fun readsAnAddressWithoutCommas() {
        val a = address(leclerc)
        assertEquals(
            AppointmentPlace.Address("25", "rue du Marechal Leclerc", "62000", "Arras", leclerc),
            a,
        )
    }

    @Test
    fun readsTheAddressAfterTheNameOfThePlace() {
        val google = address("Cabinet Martin, 12 bis Av. de la Gare, 80000 Amiens, France")
        assertEquals("12 bis", google.number)
        assertEquals("Av. de la Gare", google.street)
        assertEquals("12 bis Av. de la Gare 80000 Amiens", google.query)
        assertEquals("Amiens", address("Cabinet Martin\n3 place Vogel\nAmiens").town)
    }

    @Test
    fun aDateInTheStreetIsNotItsNumber() {
        val a = address("5 rue du 8 Mai 1945, 59000 Lille")
        assertEquals("5", a.number)
        assertEquals("rue du 8 Mai 1945", a.street)
    }

    @Test
    fun aCedexIsNotThePostcodeOfTheStreet() {
        val a = address("1 place Foch 62003 Arras Cedex")
        assertNull(a.postcode)
        assertEquals("Arras", a.town)
    }

    @Test
    fun aNameIsLeftToTheSearch() {
        assertEquals(AppointmentPlace.Named("Mairie d'Arras"), AppointmentPlace.parse("Mairie d'Arras, France"))
    }

    @Test
    fun aPointIsAPlace() {
        val p = AppointmentPlace.parse("50.2910, 2.7775") as AppointmentPlace.Point
        assertEquals(50.2910, p.lat, 0.0)
        assertEquals(2.7775, p.lon, 0.0)
        assertNull(AppointmentPlace.parse("95.0, 1.8"))
    }

    @Test
    fun nowhereToGo() {
        val nowhere = listOf(
            null,
            "",
            "  ",
            "https://meet.google.com/abc-defg-hij",
            "Réunion Microsoft Teams",
            "Zoom",
            "01 23 45 67 89",
            "Visio",
        )
        nowhere.forEach { assertNull(it, AppointmentPlace.parse(it)) }
        assertTrue(AppointmentPlace.parse("Teams ou $leclerc") is AppointmentPlace.Address)
    }

    @Test
    fun theSameAddressIsRecognisedAsTheSearchWritesIt() {
        val a = address(leclerc)
        val pack = FoundPlace("25 Rue du Maréchal Leclerc", "62000 Arras", 50.29, 2.77)
        val map = FoundPlace("Rue du Maréchal Leclerc, 25", "Arras, Pas-de-Calais, France", 50.29001, 2.77)
        assertEquals(pack, AppointmentMatch.sure(a, listOf(pack, map)))
        assertEquals(map, AppointmentMatch.sure(a, listOf(map)))
        val short = address("25 rue du Mal Leclerc, Arras")
        assertEquals(map, AppointmentMatch.sure(short, listOf(map)))
    }

    @Test
    fun anythingLessIsNotCertain() {
        val a = address(leclerc)
        val others = listOf(
            FoundPlace("Rue du Maréchal Leclerc", "Arras, Pas-de-Calais", 50.29, 2.77),
            FoundPlace("25 bis Rue du Maréchal Leclerc", "62000 Arras", 50.29, 2.77),
            FoundPlace("2 Rue du Maréchal Leclerc", "62000 Arras", 50.29, 2.77),
            FoundPlace("25 Avenue du Maréchal Leclerc", "62000 Arras", 50.29, 2.77),
            FoundPlace("25 Rue du Maréchal Leclerc", "80000 Amiens", 49.9, 2.3),
            FoundPlace("25 Rue du Maréchal Leclerc", "Arras-en-Lavedan, Hautes-Pyrénées", 42.9, -0.1),
        )
        others.forEach { assertNull(it.toString(), AppointmentMatch.sure(a, listOf(it))) }
        val noTown = address("25 rue du Marechal Leclerc")
        val row = FoundPlace("25 Rue du Maréchal Leclerc", "Arras", 50.29, 2.77)
        assertNull(AppointmentMatch.sure(noTown, listOf(row)))
    }

    @Test
    fun twoPlacesOfTheSameAddressAreNotCertain() {
        val a = address("3 rue de l'Église, Saint-Martin")
        val one = FoundPlace("3 Rue de l'Église", "Saint-Martin, Gers", 43.5, 0.3)
        assertEquals(one, AppointmentMatch.sure(a, listOf(one)))
        val other = FoundPlace("3 Rue de l'Eglise", "St Martin, Somme", 50.1, 1.8)
        assertNull(AppointmentMatch.sure(a, listOf(one, other)))
    }

    @Test
    fun keepsWhatIsAheadSoonestFirst() {
        val now = ms("2026-12-31T12:00")
        val shop = CalendarEvent("Atelier", leclerc, ms("2027-02-09T09:00"), ms("2027-02-09T12:00"))
        val under = CalendarEvent(" ", "Mairie d'Amiens", ms("2026-12-31T11:00"), ms("2026-12-31T13:00"))
        val list = Appointments.upcoming(
            listOf(
                shop,
                shop.copy(),
                under,
                shop.copy(title = "Annulé", off = true),
                shop.copy(title = "Appel", location = null),
                shop.copy(title = "Hier", startMs = ms("2026-12-30T09:00"), endMs = ms("2026-12-30T10:00")),
            ),
            now,
            paris,
        )
        assertEquals(listOf("Mairie d'Amiens", "Atelier"), list.map { it.title })
        assertNull(list[0].arriveByMs(now))
        assertEquals(ms("2027-02-09T09:00"), list[1].arriveByMs(now))
        assertEquals(list[0], Appointments.soon(list, now))
        assertNull(Appointments.soon(list.drop(1), now))
        assertEquals(list[1], Appointments.soon(list, ms("2027-02-08T21:00")))
    }

    @Test
    fun aWholeDayIsTheDayOfThePhone() {
        fun utc(day: String) = Instant.parse("${day}T00:00:00Z").toEpochMilli()
        val fair = CalendarEvent("Salon", "Lille Grand Palais", utc("2027-01-02"), utc("2027-01-03"), allDay = true)
        val now = ms("2027-01-01T12:00")
        val a = Appointments.upcoming(listOf(fair), now, paris).single()
        assertEquals(ms("2027-01-02T00:00"), a.startMs)
        assertNull(a.arriveByMs(now))
        assertNull(Appointments.soon(listOf(a), now))
        assertTrue(Appointments.upcoming(listOf(fair), ms("2027-01-03T00:30"), paris).isEmpty())
    }
}
