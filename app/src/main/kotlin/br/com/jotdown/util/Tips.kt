package br.com.jotdown.util

import android.content.SharedPreferences

/** One-time hints for gestures nobody would guess: each shown once ever, at most one per app run. */
object Tips {
    private var shownThisRun = false

    /** Text resource of the first tip (key to text) not shown yet, already marked as shown; null if none is due. */
    fun claim(prefs: SharedPreferences, tips: List<Pair<String, Int>>): Int? {
        if (shownThisRun) return null
        val (key, textRes) = tips.firstOrNull { !prefs.getBoolean("tip_${it.first}", false) } ?: return null
        shownThisRun = true
        prefs.edit().putBoolean("tip_$key", true).apply()
        return textRes
    }
}
