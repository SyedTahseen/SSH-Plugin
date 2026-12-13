package com.rk.sshmanager

import android.app.Activity
import android.app.ActivityManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import com.rk.TerminalLauncher
import com.rk.activities.terminal.Terminal
import com.rk.exec.TerminalCommand
import com.rk.exec.pendingCommand
import com.rk.terminal.SessionService
import com.rk.terminal.changeSession
import com.rk.utils.toast
import java.util.concurrent.atomic.AtomicBoolean

internal object TerminalBridge {
    private const val BIND_TIMEOUT_MS = 1_500L

    fun open(
        activity: Activity,
        sessionId: String,
        exe: String,
        args: Array<String>,
        env: () -> Array<String>,
    ) {
        if (TerminalLauncher.handler == null) {
            toast("The terminal is not available in this build of Xed-Editor.")
            return
        }

        val live = liveTerminal()
        val liveBinder = live?.sessionBinder?.get()

        if (live != null && liveBinder != null) {
            openInLiveTerminal(activity, live, liveBinder, sessionId, exe, args, env)
        } else {
            openFromCold(activity, sessionId, exe, args, env)
        }
    }

    fun runningSessions(context: Context, sessionIds: List<String>, block: (Set<String>) -> Unit) {
        withRunningBinder(context.applicationContext) { binder ->
            block(sessionIds.filter { binder?.getSession(it)?.isRunning == true }.toSet())
        }
    }

    fun terminate(context: Context, sessionId: String) {
        withRunningBinder(context.applicationContext) { binder ->
            if (binder?.getSession(sessionId) != null) binder.terminateSession(sessionId)
        }
    }

    private fun openInLiveTerminal(
        activity: Activity,
        terminal: Terminal,
        binder: SessionService.SessionBinder,
        sessionId: String,
        exe: String,
        args: Array<String>,
        env: () -> Array<String>,
    ) {
        val existing = binder.getSession(sessionId)

        if (existing != null && existing.isRunning) {
            terminal.changeSession(sessionId)
            bringToFront(activity)
            return
        }

        var staleId: String? = null
        if (existing != null) {
            staleId = uniqueStaleId(binder, sessionId)
            binder.renameSession(sessionId, staleId)
        }

        pendingCommand =
            TerminalCommand(
                sandbox = true,
                exe = exe,
                args = args,
                id = sessionId,
                terminatePreviousSession = false,
                workingDir = null,
                env = env(),
            )
        terminal.changeSession(sessionId)

        if (binder.getSession(sessionId) == null) {
            pendingCommand = null
            staleId?.let { binder.renameSession(it, sessionId) }
            toast("The terminal is not ready yet. Open it once and try again.")
            return
        }

        staleId?.let { binder.terminateSession(it) }
        bringToFront(activity)
    }

    private fun uniqueStaleId(binder: SessionService.SessionBinder, sessionId: String): String {
        val taken = binder.getService().sessionList.value
        var candidate = "$sessionId (ended)"
        var n = 2
        while (candidate in taken) candidate = "$sessionId (ended $n)".also { n++ }
        return candidate
    }

    private fun openFromCold(
        activity: Activity,
        sessionId: String,
        exe: String,
        args: Array<String>,
        env: () -> Array<String>,
    ) {
        withRunningBinder(activity.applicationContext) { binder ->
            try {
                val existing = binder?.getSession(sessionId)

                if (binder != null && existing != null && existing.isRunning) {
                    binder.getService().currentSession.value = sessionId
                    bringToFront(activity)
                } else {
                    if (binder != null && existing != null) binder.terminateSession(sessionId)

                    TerminalLauncher.launch(
                        activity = activity,
                        sandbox = true,
                        exe = exe,
                        args = args,
                        id = sessionId,
                        terminatePreviousSession = false,
                        workingDir = null,
                        env = env(),
                    )
                }
            } catch (t: Throwable) {
                toast("Could not open the terminal: ${t.message}")
            }
        }
    }

    private fun liveTerminal(): Terminal? = Terminal.instance?.takeIf { !it.isDestroyed && !it.isFinishing }

    private fun withRunningBinder(context: Context, block: (SessionService.SessionBinder?) -> Unit) {
        val live = liveTerminal()?.sessionBinder?.get()
        if (live != null) {
            block(live)
            return
        }

        if (!isSessionServiceRunning(context)) {
            block(null)
            return
        }

        val done = AtomicBoolean(false)
        val handler = Handler(Looper.getMainLooper())
        lateinit var connection: ServiceConnection

        fun finish(binder: SessionService.SessionBinder?) {
            if (!done.compareAndSet(false, true)) return
            handler.removeCallbacksAndMessages(null)
            try {
                block(binder)
            } finally {
                runCatching { context.unbindService(connection) }
            }
        }

        connection =
            object : ServiceConnection {
                override fun onServiceConnected(name: ComponentName?, service: IBinder?) {
                    finish(service as? SessionService.SessionBinder)
                }

                override fun onServiceDisconnected(name: ComponentName?) {
                    finish(null)
                }
            }

        val bound =
            runCatching {
                    context.bindService(Intent(context, SessionService::class.java), connection, Context.BIND_AUTO_CREATE)
                }
                .getOrDefault(false)

        if (!bound) {
            finish(null)
            return
        }
        handler.postDelayed({ finish(null) }, BIND_TIMEOUT_MS)
    }

    @Suppress("DEPRECATION")
    private fun isSessionServiceRunning(context: Context): Boolean =
        runCatching {
                val manager = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
                manager.getRunningServices(Int.MAX_VALUE).any { it.service.className == SessionService::class.java.name }
            }
            .getOrDefault(false)

    private fun bringToFront(activity: Activity) {
        runCatching { activity.startActivity(Intent(activity, Terminal::class.java)) }
            .onFailure { toast("Could not open the terminal: ${it.message}") }
    }
}
