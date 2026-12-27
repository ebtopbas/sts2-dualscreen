// Playtime — the decisions behind counting hours on Steam, without Android or
// a connection. PlaytimeReporter acts on them.

package dev.sts2ds.launcher

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Whether this session may tell Steam the game is running.
 *
 * Steam allows one playing session per account, so another device's game
 * closes the gate until it stops.
 */
class PlayGate(private val report: () -> Unit) {
    enum class State { FREE, BLOCKED }

    enum class End { LOST, TAKEN_OVER }

    private val end = CompletableDeferred<End>()
    private var state = State.FREE
    private var settled = false

    // The callback pump and the reporting coroutine share this lock. Once
    // finish returns, a late FREE cannot race the empty games list.
    @Synchronized
    fun finish(reason: End) {
        end.complete(reason)
    }

    @Synchronized
    fun update(next: State) {
        val reopened = state == State.BLOCKED && next == State.FREE
        state = next
        if (reopened && settled && !end.isCompleted) report()
    }

    suspend fun run(settleMs: Long): End {
        withTimeoutOrNull(settleMs) { end.await() }?.let { return it }
        synchronized(this) {
            settled = true
            if (state == State.FREE && !end.isCompleted) report()
        }
        return end.await()
    }
}

/** How long to wait before the next connection: 30 s, doubling to 5 minutes. */
object PlaytimeRetry {
    private const val FIRST_MS = 30_000L
    private const val MAX_MS = 300_000L

    /** Enough doublings to pass [MAX_MS]; more would overflow. */
    private const val MAX_DOUBLINGS = 4

    /** [attempt] counts from 1. */
    fun delayMs(attempt: Int): Long =
        minOf(MAX_MS, FIRST_MS shl (attempt - 1).coerceIn(0, MAX_DOUBLINGS))
}
