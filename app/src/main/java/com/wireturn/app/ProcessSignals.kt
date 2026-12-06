package com.wireturn.app

import android.os.Build
import java.io.File
import java.util.Collections
import java.util.WeakHashMap

/**
 * SIGTERM for a process this app started: Process.destroy() is a SIGKILL, which gives a Go core no
 * chance to clean up (TURN allocations left held, ...) and closes its streams under whoever is
 * still reading them - "Stream closed".
 */
object ProcessSignals {
    private const val SIGTERM = 15

    // What each process was started as (its argv[0]), to find it in /proc - see pidOf.
    private val started = Collections.synchronizedMap(WeakHashMap<Process, String>())

    fun register(proc: Process, executable: String): Process {
        started[proc] = executable
        return proc
    }

    /** Asks [proc] to stop with SIGTERM - or, with no pid to send it to, destroys it. */
    fun terminate(proc: Process) {
        val pid = pidOf(proc)
        if (pid != null) android.os.Process.sendSignal(pid, SIGTERM) else proc.destroy()
    }

    // Process.pid() is public from SDK 37.2 - where the ProcessImpl field this used to read by
    // reflection is blocked at targetSdk 37 (seen live on Android 17: every stop fell back to
    // destroy()). Before it: this app's child started as that executable, from /proc.
    private fun pidOf(proc: Process): Int? {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.BAKLAVA &&
            Build.VERSION.SDK_INT_FULL >= Build.VERSION_CODES_FULL.CINNAMON_BUN_2
        ) {
            return runCatching { proc.pid().toInt() }.getOrNull()
        }
        if (!proc.isAlive) return null
        val executable = started[proc] ?: return null
        val self = android.os.Process.myPid()
        return File("/proc").list()?.asSequence()
            ?.mapNotNull { it.toIntOrNull() }
            ?.firstOrNull { pid -> parentOf(pid) == self && argv0(pid) == executable }
    }

    // stat's 4th field; the 2nd, the name in parentheses, may itself hold spaces or ")".
    private fun parentOf(pid: Int): Int? = runCatching {
        File("/proc/$pid/stat").readText().substringAfterLast(") ").split(' ')[1].toInt()
    }.getOrNull()

    private fun argv0(pid: Int): String? = runCatching {
        val cmdline = File("/proc/$pid/cmdline").readBytes()
        val end = cmdline.indexOf(0.toByte()).let { if (it < 0) cmdline.size else it }
        String(cmdline, 0, end)
    }.getOrNull()
}
