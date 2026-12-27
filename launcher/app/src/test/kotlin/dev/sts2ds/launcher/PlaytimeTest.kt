package dev.sts2ds.launcher

import dev.sts2ds.launcher.PlayGate.State
import org.junit.Assert.assertEquals
import dev.sts2ds.launcher.PlayGate.End
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Test

class PlaytimeTest {
    @Test
    fun reportsOnceAfterSettlingAndOnceOnReopen() = runBlocking {
        var reports = 0
        val gate = PlayGate { reports++ }
        gate.update(State.BLOCKED)
        gate.update(State.FREE)
        assertEquals(0, reports)
        val result = async(start = CoroutineStart.UNDISPATCHED) { gate.run(0) }
        assertEquals(1, reports)
        gate.update(State.FREE)
        gate.update(State.BLOCKED)
        gate.update(State.FREE)
        gate.update(State.FREE)
        assertEquals(2, reports)
        gate.finish(End.LOST)
        assertEquals(End.LOST, result.await())
    }

    @Test
    fun blockedAtStartupWaitsForOtherDevice() = runBlocking {
        var reports = 0
        val gate = PlayGate { reports++ }
        gate.update(State.BLOCKED)
        val result = async(start = CoroutineStart.UNDISPATCHED) { gate.run(0) }
        assertEquals(0, reports)
        gate.update(State.FREE)
        assertEquals(1, reports)
        gate.update(State.BLOCKED)
        gate.finish(End.TAKEN_OVER)
        gate.update(State.FREE)
        assertEquals(1, reports)
        assertEquals(End.TAKEN_OVER, result.await())
    }

    @Test
    fun disconnectPreservesEarlierTakeover() = runBlocking {
        val gate = PlayGate { error("reported after takeover") }
        gate.finish(End.TAKEN_OVER)
        gate.finish(End.LOST)
        assertEquals(End.TAKEN_OVER, gate.run(0))
    }

    @Test
    fun takeoverInterruptsSettling() = runBlocking {
        val gate = PlayGate { error("reported during takeover") }
        val result = async(start = CoroutineStart.UNDISPATCHED) { gate.run(60_000) }
        gate.finish(End.TAKEN_OVER)
        assertEquals(End.TAKEN_OVER, withTimeout(1_000) { result.await() })
    }

    @Test
    fun stopFrameEntersQueueBeforeLogoffWithoutWaitingForReader() = runBlocking {
        val writer = Job()
        val reader = Job(writer)
        val events = mutableListOf<String>()
        try {
            withTimeout(1_000) {
                drainSend(writer) { launch(writer) { events.add("stop") } }
                events.add("logoff")
            }
            assertEquals(listOf("stop", "logoff"), events)
        } finally {
            reader.cancel()
            writer.cancel()
        }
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
