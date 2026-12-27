// PlaytimeReporter — keeps a Steam session that says the game is running.
//
// Steam counts hours while a signed-in client reports a game, so this signs
// in, reports, and stays connected until it is cancelled:
//
//   sign in ─ settle ─ report ─ wait ─┬─ cancelled: stop reporting, sign off
//      ▲                              ├─ connection lost: back off, again
//      └──────────────────────────────┘
//                                     └─ another device took over: give up
//
// The other device always wins: this never asks Steam to end its session.

package dev.sts2ds.launcher

import android.content.Context
import android.os.PowerManager
import `in`.dragonbra.javasteam.enums.EResult
import `in`.dragonbra.javasteam.steam.handlers.steamuser.callback.LoggedOffCallback
import `in`.dragonbra.javasteam.steam.handlers.steamuser.callback.PlayingSessionStateCallback
import `in`.dragonbra.javasteam.steam.steamclient.callbacks.DisconnectedCallback
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.withContext

class PlaytimeReporter(
    private val context: Context,
    private val credentials: TokenStore.Credentials,
) {
    /** Why a session ended by itself. */
    private enum class End { LOST, TAKEN_OVER }

    private companion object {
        /**
         * Its own login ID: Steam drops the older of two sessions that share
         * one, and the launcher's other sessions use the default.
         */
        const val LOGIN_ID = 0x53545332

        /** Time for Steam to say, after the sign-in, that another device is playing. */
        const val SETTLE_MS = 5_000L

        val TAKEN_OVER = setOf(EResult.LoggedInElsewhere, EResult.LogonSessionReplaced)
    }

    /** Reports the game until cancelled, or until there is no point in going on. */
    suspend fun run() {
        var failures = 0
        while (true) {
            if (Network.isOnline(context)) {
                try {
                    if (playOnce() == End.TAKEN_OVER) {
                        LauncherLog.log("Playtime: another device is playing; not counted here")
                        return
                    }
                    failures = 0
                } catch (e: CancellationException) {
                    throw e
                } catch (t: Throwable) {
                    // A cancelled sign-in can surface as an ordinary error.
                    currentCoroutineContext().ensureActive()
                    if (t.isSteamAuthExpired()) {
                        LauncherLog.warn("Playtime not counted: Steam sign-in expired")
                        return
                    }
                    if (failures == 0) {
                        LauncherLog.warn("Playtime not counted, will retry: ${t.message ?: t.javaClass.simpleName}")
                    }
                }
            }

            failures++
            delay(PlaytimeRetry.delayMs(failures))
        }
    }

    /** One Steam session, from sign-in until it ends. */
    private suspend fun playOnce(): End {
        // The device may go to sleep as the game leaves the screen: stay awake
        // until Steam has heard that it stopped.
        val awake = context.getSystemService(PowerManager::class.java)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "sts2ds:playtime")
        val session = SteamSession()
        awake.acquire()
        try {
            val gate = PlayGate()
            val end = CompletableDeferred<End>()
            session.subscribe(PlayingSessionStateCallback::class.java) { cb ->
                val state = if (cb.isPlayingBlocked) PlayGate.State.BLOCKED else PlayGate.State.FREE
                if (gate.update(state)) {
                    session.reportPlaying(DepotFetcher.APP_ID)
                }
            }
            session.subscribe(LoggedOffCallback::class.java) { cb ->
                end.complete(if (cb.result in TAKEN_OVER) End.TAKEN_OVER else End.LOST)
            }

            runInterruptible(Dispatchers.IO) { session.logOn(credentials, loginId = LOGIN_ID) }

            // Only now: a sign-in may itself disconnect to try another server.
            session.subscribe(DisconnectedCallback::class.java) { end.complete(End.LOST) }
            if (session.steamClient.isDisconnected) {
                return End.LOST
            }

            delay(SETTLE_MS)
            if (gate.isOpen) {
                session.reportPlaying(DepotFetcher.APP_ID)
            }
            return end.await()
        } finally {
            withContext(NonCancellable + Dispatchers.IO) {
                try {
                    session.stopPlaying()
                } finally {
                    session.close()
                    awake.release()
                }
            }
        }
    }
}
