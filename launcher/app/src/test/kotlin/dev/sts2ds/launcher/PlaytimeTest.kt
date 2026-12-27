package dev.sts2ds.launcher

import dev.sts2ds.launcher.PlayGate.State
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaytimeTest {
    @Test
    fun gateStartsOpen() {
        assertTrue(PlayGate().isOpen)
    }

    @Test
    fun playingElsewhereClosesTheGate() {
        val gate = PlayGate()
        assertFalse(gate.update(State.BLOCKED))
        assertFalse(gate.isOpen)
    }

    @Test
    fun reportsAgainOnceTheOtherDeviceStops() {
        val gate = PlayGate()
        gate.update(State.BLOCKED)
        assertTrue(gate.update(State.FREE))
        assertTrue(gate.isOpen)
    }

    @Test
    fun repeatedFreeStatesReportNothing() {
        // Steam may answer our own report with a state: reporting on it would loop.
        val gate = PlayGate()
        assertFalse(gate.update(State.FREE))
        assertFalse(gate.update(State.FREE))
    }

    @Test
    fun retriesBackOffToACap() {
        assertEquals(30_000L, PlaytimeRetry.delayMs(1))
        assertEquals(60_000L, PlaytimeRetry.delayMs(2))
        assertEquals(120_000L, PlaytimeRetry.delayMs(3))
        assertEquals(300_000L, PlaytimeRetry.delayMs(5))
        assertEquals(300_000L, PlaytimeRetry.delayMs(1000))
    }
}
