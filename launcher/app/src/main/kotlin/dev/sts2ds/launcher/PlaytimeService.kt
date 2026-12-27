// PlaytimeService — counts Steam hours for as long as the game is on screen.
//
//   game process                      ":launcher" process
//   GodotApp ─ PlaytimeLink ──bind──► PlaytimeService ─ PlaytimeReporter ─► Steam
//
// Bound, not started: the binding keeps Android from freezing the launcher's
// process behind the game, and Android drops it by itself when the game
// crashes or is swiped away, so the hours stop with the game in every case.

package dev.sts2ds.launcher

import android.app.Service
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.Binder
import android.os.IBinder
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

class PlaytimeService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    override fun onBind(intent: Intent?): IBinder {
        val credentials = TokenStore(this).read()
        if (credentials != null) {
            scope.launch { PlaytimeReporter(applicationContext, credentials).run() }
        }
        return Binder()
    }

    // The last (only) client is gone. The reporter signs off as it is cancelled.
    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }
}

/** The game's end of [PlaytimeService]: held while the game is on screen. */
class PlaytimeLink(private val context: Context) {

    private var bound = false

    // The binding itself is the signal; nothing is called across it.
    private val connection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, service: IBinder?) = Unit
        override fun onServiceDisconnected(name: ComponentName?) = Unit
    }

    fun onStart() {
        if (bound) {
            return
        }
        // Unbound even when this fails: Android keeps the connection either way.
        bound = true
        if (!context.bindService(Intent(context, PlaytimeService::class.java), connection, Context.BIND_AUTO_CREATE)) {
            LauncherLog.warn("Playtime not counted: the service did not start")
        }
    }

    fun onStop() {
        if (!bound) {
            return
        }
        bound = false
        context.unbindService(connection)
    }
}
