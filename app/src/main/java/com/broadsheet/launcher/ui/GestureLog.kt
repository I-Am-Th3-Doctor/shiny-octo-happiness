package com.broadsheet.launcher.ui

import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import java.time.LocalTime
import java.time.format.DateTimeFormatter

/**
 * Step-by-step trace of home-screen gestures: assignment read, gesture detected (or why a
 * touch didn't count), action run, panel requested, panel shown. Always written to logcat
 * (`adb logcat -s Broadsheet/Gestures`); also shown on the home screen when
 * Settings › Gestures › Show gesture log is on.
 */
object GestureLog {
    const val TAG = "Broadsheet/Gestures"
    private val fmt = DateTimeFormatter.ofPattern("HH:mm:ss")
    private val _lines = MutableStateFlow<List<String>>(emptyList())
    val lines: StateFlow<List<String>> = _lines

    fun log(msg: String) {
        try { Log.d(TAG, msg) } catch (_: Throwable) {}
        _lines.update { (it + "${LocalTime.now().format(fmt)}  $msg").takeLast(6) }
    }
}
