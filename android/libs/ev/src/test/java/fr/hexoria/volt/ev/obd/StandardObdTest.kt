package fr.hexoria.volt.ev.obd

import fr.hexoria.volt.ev.ConnectionState
import fr.hexoria.volt.ev.DataOrigin
import fr.hexoria.volt.ev.garage.FuelType
import fr.hexoria.volt.ev.garage.Garage
import fr.hexoria.volt.ev.garage.GarageEntries
import fr.hexoria.volt.ev.garage.ObdOwnership
import fr.hexoria.volt.ev.garage.Powertrain
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class StandardObdTest {
    private var now = 1_000_000L
    private val sent = mutableListOf<String>()
    private val sim = SimulatedElm327(StandardObd.PROFILE, latencyMs = 0, sleeper = {})
    private val adapter = object : ObdTransport by sim {
        override fun exchange(command: String, timeoutMs: Long): String {
            sent += command
            return sim.exchange(command, timeoutMs)
        }
    }
    private val provider =
        ObdVehicleDataProvider(adapter, StandardObd.PROFILE, DataOrigin.MEASURED, ObdLog(), { now }, { now += it })

    private fun drive(seconds: Int) = repeat(seconds) {
        provider.pollOnce()
        now += 1_000
    }

    @Test
    fun readsWhatTheCarDeclares() {
        sim.state.fuelPercent = 40.0
        sim.state.fuelLh = 7.35
        drive(10)
        assertEquals(40.0, provider.readings.getValue(Signal.FUEL_LEVEL).value, 0.3)
        assertEquals(7.35, provider.readings.getValue(Signal.FUEL_RATE).value, 0.03)
        assertEquals(StandardObd.CODE_PETROL, provider.readings.getValue(Signal.FUEL_TYPE).value.toInt())
        assertEquals(ConnectionState.CONNECTED, provider.connectionState)
        // No battery: nothing may look like a battery level.
        assertNull(provider.lastBattery)
        sent.forEach { assertTrue(it, Elm327.isAllowed(it)) }
        assertTrue(sent.filterNot { it.startsWith("AT") }.all { it.startsWith("01") })
    }

    @Test
    fun neverAsksForAParameterTheCarDoesNotHave() {
        sim.state.pids = setOf(StandardObd.PID_LEVEL)
        drive(60)
        assertTrue(provider.standardPidsKnown)
        assertFalse(sent.any { it.startsWith("015E") || it.startsWith("0151") || it.startsWith("0140") })
        assertEquals(SignalStatus.ABSENT, provider.availability.status(Signal.FUEL_RATE))
        assertEquals(SignalStatus.AVAILABLE, provider.availability.status(Signal.FUEL_LEVEL))
    }

    @Test
    fun aCarSwitchedOffIsLeftAlone() {
        drive(5)
        sim.scenario = SimulatedElm327.Scenario.ASLEEP
        drive(150)
        assertEquals(ObdVehicleDataProvider.Dormancy.VEHICLE_ASLEEP, provider.dormancy)
        val before = sent.size
        drive(60)
        assertEquals(before, sent.size)
    }

    @Test
    fun aRealAnswerIsDecodedFromItsBytes() {
        // Header 7E8, 3 bytes, 41 2F 80: 128 / 255.
        val level = StandardObd.PROFILE.requests.first { it.did == "2F" }
        val data = level.dataBytes(Elm327.parsePayload("7E803412F80\r\r>", "7E8")!!)!!
        assertEquals(50.2, level.signals.single().decode(data)!!, 0.05)
        assertEquals("012F1", level.command)
        assertNull(level.dataBytes(byteArrayOf(0x41, 0x0D, 0x10)))
    }

    @Test
    fun onlyTheVehicleThatOwnsTheAdapterIsRead() {
        val clio = GarageEntries.manualFuel("clio", "Clio", Powertrain.PETROL, FuelType.SP95_E10, null)
        assertSame(ObdMatch.Standard, ObdCompatibility.forVehicle(clio))
        val garage = ObdCompatibility.associate(Garage().put(clio).select("clio", false), StandardObd.PROFILE, false) {
            "x"
        }
        val car = garage.selected!!
        val id = StandardObd.PROFILE.id
        assertEquals(id, car.obdProfileId)
        assertFalse(ObdOwnership.mayRead(car, "AA", id))
        assertTrue(ObdOwnership.mayRead(car.copy(obdAdapter = "AA"), "AA", id))
        assertFalse(ObdOwnership.mayRead(car.copy(obdAdapter = "BB"), "AA", id))
        assertFalse(ObdOwnership.mayRead(clio.copy(obdAdapter = "AA"), "AA", id))
    }

    @Test
    fun anAdapterMovedToAnotherCarIsNoticed() {
        assertTrue(StandardObd.isAnotherCar(StandardObd.CODE_DIESEL, FuelType.SP98))
        assertTrue(StandardObd.isAnotherCar(StandardObd.CODE_PETROL, FuelType.DIESEL))
        assertFalse(StandardObd.isAnotherCar(StandardObd.CODE_PETROL, FuelType.E85))
        assertFalse(StandardObd.isAnotherCar(17, FuelType.DIESEL))
    }
}
