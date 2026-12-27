// Playtime — the decisions behind counting hours on Steam, without Android or
// a connection. PlaytimeReporter acts on them.

package dev.sts2ds.launcher

/**
 * Whether this session may tell Steam the game is running.
 *
 * Steam allows one playing session per account, so another device's game
 * closes the gate until it stops.
 */
class PlayGate {
    enum class State { FREE, BLOCKED }

    private var state = State.FREE

    @get:Synchronized
    val isOpen: Boolean get() = state == State.FREE

    /**
     * Takes Steam's latest [next] state. True when the gate has just reopened
     * and the game has to be reported again; a repeated FREE is not that.
     */
    @Synchronized
    fun update(next: State): Boolean {
        val reopened = state == State.BLOCKED && next == State.FREE
        state = next
        return reopened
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
