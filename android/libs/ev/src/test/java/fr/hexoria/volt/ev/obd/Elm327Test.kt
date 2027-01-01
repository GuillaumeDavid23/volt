package fr.hexoria.volt.ev.obd

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class Elm327Test {
    private val ecmpSoc = ObdProfiles.PEUGEOT_E208_2020.requests.first { it.did == "D410" }
    private val ecmpVoltage = ObdProfiles.PEUGEOT_E208_2020.requests.first { it.did == "D815" }

    @Test
    fun allowsOnlyReadServicesAndAdapterCommands() {
        listOf("22D410", "22D4101", "220101", "0100", "ATSH6B4", "ATCRA694", "ATSP6", "ATFCSD300000", "ATST96", "ATRV")
            .forEach { assertTrue(it, Elm327.isAllowed(it)) }
        // Session control, reset, clear DTC, write, actuate, routine, tester present, security access, raw junk.
        listOf("1003", "1101", "14FFFFFF", "2ED41000", "2F123403", "3101FF00", "3E00", "2701", "04", "0400")
            .plus(listOf("ATMA", "ATBD", "ATPP", "ATCS", "XYZ", "22"))
            .forEach { assertFalse(it, Elm327.isAllowed(it)) }
    }

    @Test
    fun everyProfileCommandIsAllowed() {
        ObdProfiles.ALL.forEach { profile ->
            val commands = profile.init + profile.requests.flatMap { profile.selectEcu(it) + it.command }
            commands.forEach { assertTrue("${profile.id}: $it", Elm327.isAllowed(it)) }
            profile.requests.forEach { assertTrue(it.command.startsWith("22")) }
        }
    }

    @Test
    fun parsesSingleFrameSocFromGoingElectricSample() {
        // 0x6E3D / 512 = 55.1 %, reading reported with 56 % shown in the Opel app.
        val payload = Elm327.parsePayload("694 05 62 D4 10 6E 3D\r\r>", "694")!!
        val data = ecmpSoc.dataBytes(payload)!!
        assertEquals(55.12, ecmpSoc.signals.single().decode(data)!!, 0.01)
    }

    @Test
    fun parsesMultiFrame() {
        val raw = "694 10 10 62 D8 60 64 00 11\r694 21 22 33 44 55 66 77 88\r694 22 99 AA BB 00 00 00 00\r>"
        val payload = Elm327.parsePayload(raw, "694")!!
        assertEquals(16, payload.size)
        assertEquals(0x62, payload[0].toInt() and 0xFF)
    }

    @Test
    fun rejectsNegativeNoDataAndOtherEcu() {
        assertNull(Elm327.parsePayload("694 03 7F 22 31\r>", "694"))
        assertNull(Elm327.parsePayload("NO DATA\r>", "694"))
        assertNull(Elm327.parsePayload("682 05 62 D4 10 6E 3D\r>", "694"))
    }

    @Test
    fun dataBytesChecksDid() {
        val payload = Elm327.parsePayload("694 05 62 D8 15 0D 80\r>", "694")!!
        assertNull(ecmpSoc.dataBytes(payload))
        assertEquals(216.0, ecmpVoltage.signals.single().decode(ecmpVoltage.dataBytes(payload)!!)!!, 1e-9)
    }

    @Test
    fun classifiesAdapterAnswers() {
        assertEquals(ResponseKind.NO_DATA, Elm327.classify("NO DATA\r\r>"))
        assertEquals(ResponseKind.BUS_ERROR, Elm327.classify("CAN ERROR\r>"))
        assertEquals(ResponseKind.BUS_ERROR, Elm327.classify("UNABLE TO CONNECT\r>"))
        assertEquals(ResponseKind.INTERRUPTED, Elm327.classify("STOPPED\r>"))
        assertEquals(ResponseKind.UNKNOWN_COMMAND, Elm327.classify("?\r>"))
        assertEquals(ResponseKind.OK, Elm327.classify("ATE0\rOK\r\r>"))
        assertEquals(ResponseKind.EMPTY, Elm327.classify("\r\r>"))
        assertEquals(ResponseKind.NEGATIVE, Elm327.classify("694037F2231\r>"))
        assertEquals(0x31, Elm327.negativeResponseCode("694 03 7F 22 31\r>"))
        assertEquals(ResponseKind.DATA, Elm327.classify("6940562D4106E3D\r>"))
    }

    /** Bluetooth or the CAN bus can cut a line anywhere, and the adapter writes its own errors after the header. */
    @Test
    fun aDamagedAnswerIsNoAnswerAndNeverAnException() {
        val damaged = listOf(
            "7E8<DATA ERROR\r>",
            "7E8ZZ\r>",
            "7E81\r>",
            "7E810\r>",
            "7E8100\r>",
            "7E810GG620101AABBCC\r>",
            "7E8100B620101AABBCC\r7E82\r>",
            "7E8100B620101AABBCC\r7E8\r>",
        )
        for (raw in damaged) assertNull(raw, Elm327.parsePayload(raw, "7E8"))
        val whole = "7E8100B620101AABBCC\r7E821DDEEFF00112233\r>"
        for (n in 0..whole.length) Elm327.parsePayload(whole.take(n), "7E8")
        assertEquals(11, Elm327.parsePayload(whole, "7E8")!!.size)
    }

    @Test
    fun aPendingAnswerDoesNotHideTheRealOne() {
        val payload = Elm327.parsePayload("694037F2278\r6940562D4106E3D\r>", "694")!!
        assertEquals(55.12, ecmpSoc.signals.single().decode(ecmpSoc.dataBytes(payload)!!)!!, 0.01)
        assertNull(Elm327.parsePayload("694037F2278\r>", "694"))
        assertNull(Elm327.parsePayload("694037F2278\r694037F2231\r>", "694"))
        val long = "7EC037F2278\r7EC100B620101AABBCC\r7EC21DDEEFF00112233\r>"
        assertEquals(11, Elm327.parsePayload(long, "7EC")!!.size)
    }

    @Test
    fun framesOutOfOrderAreNoAnswer() {
        val first = "7EC1012620101AABBCC\r"
        val a = "7EC2101020304050607\r"
        val b = "7EC2208090A0B0C0D0E\r"
        assertEquals(18, Elm327.parsePayload(first + a + b, "7EC")!!.size)
        for (raw in listOf(first + b + a, first + a + a, first + b + b, first + a + first)) {
            assertNull(raw, Elm327.parsePayload(raw, "7EC"))
        }
        // The number goes back to 0 after 15.
        val long = StringBuilder("7EC1076620101000000\r")
        for (i in 1..16) long.append("7EC2%X00000000000000\r".format(i and 0x0F))
        assertEquals(118, Elm327.parsePayload(long.toString(), "7EC")!!.size)
    }

    @Test
    fun anEchoMeansTheAdapterRestarted() {
        assertTrue(Elm327.wasReset("22D4101", "22D4101\rNO DATA\r\r"))
        assertFalse(Elm327.wasReset("22D4101", "6940562D4106E3D\r\r"))
        assertFalse(Elm327.wasReset("22D4101", "NO DATA\r\r"))
    }
}
