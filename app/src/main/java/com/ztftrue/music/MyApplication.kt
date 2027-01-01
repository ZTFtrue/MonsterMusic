package com.ztftrue.music

import android.app.Application
import android.content.Intent
import android.content.ServiceConnection
import java.io.PrintWriter
import java.io.StringWriter


class MyApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        if (!BuildConfig.DEBUG) {
            val previous = Thread.getDefaultUncaughtExceptionHandler() ?: return
            Thread.setDefaultUncaughtExceptionHandler(CrashReporter(previous, ::handleUncaughtException))
        }
    }

    override fun unbindService(conn: ServiceConnection) {
        unbindRegisteredService { super.unbindService(conn) }
    }

    private fun handleUncaughtException(e: Throwable) {
        val sw = StringWriter()
        val pw = PrintWriter(sw)
        e.printStackTrace(pw)
        val sStackTrace = sw.toString() // stack trace as a string
        val intent = Intent(applicationContext, ErrorTipActivity::class.java)
        intent.putExtra("error", sStackTrace)
        intent.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP)
        intent.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TASK)
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        startActivity(intent)
    }
}

// A duplicate unbind is recoverable only at the call site. An uncaught
// exception has already terminated the throwing thread's normal execution.
internal inline fun unbindRegisteredService(unbind: () -> Unit) {
    try {
        unbind()
    } catch (e: IllegalArgumentException) {
        if (e.message?.startsWith("Service not registered:") != true) throw e
    }
}

internal class CrashReporter(
    private val previous: Thread.UncaughtExceptionHandler,
    private val report: (Throwable) -> Unit
) : Thread.UncaughtExceptionHandler {
    override fun uncaughtException(thread: Thread, error: Throwable) {
        try {
            report(error)
        } finally {
            previous.uncaughtException(thread, error)
        }
    }
}
