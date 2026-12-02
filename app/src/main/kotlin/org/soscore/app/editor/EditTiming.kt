package org.soscore.app.editor

import android.util.Log

/**
 * How long each part of an edit takes, logged under the tag `soscore-timing` when it's switched on with
 * `adb shell setprop log.tag.soscore-timing DEBUG`, so the time an edit takes can be measured on a device again.
 * Lines read "edit action 1234", in microseconds: the edit, the layout, the measure check, and the whole edit until
 * the new state is set ("shown").
 */
internal class EditTiming {
    private val on = runCatching { Log.isLoggable(TAG, Log.DEBUG) }.getOrDefault(false)
    private val start = System.nanoTime()
    private var last = start

    /** Logs the time since the last mark as [what]. */
    fun mark(what: String) {
        if (!on) return
        val now = System.nanoTime()
        Log.d(TAG, "edit $what ${(now - last) / NANOS_PER_MICRO}")
        last = now
    }

    /** Logs the time since the start as [what]. */
    fun total(what: String) {
        if (on) Log.d(TAG, "edit $what ${(System.nanoTime() - start) / NANOS_PER_MICRO}")
    }

    private companion object {
        const val TAG = "soscore-timing"
        const val NANOS_PER_MICRO = 1000
    }
}
