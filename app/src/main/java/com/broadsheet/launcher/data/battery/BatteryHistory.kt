package com.broadsheet.launcher.data.battery

// Ported from Searchlight (same repository).

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.util.Log
import androidx.core.content.ContextCompat
import java.io.File

/**
 * The battery's own record, kept by Broadsheet from the day it's installed: the charge and the
 * charger every time either changes (and every [BatteryLog.STEADY] while they don't), and the
 * screen going on and off. Two days are kept, in a small file in the app's own storage; nothing
 * leaves the phone. The launcher runs all day, so the record has few gaps (a restart leaves one).
 */
class BatteryHistory(private val context: Context) {

    private val file = File(context.filesDir, "battery_history.txt")
    private val main = Handler(Looper.getMainLooper())

    /** The readings, oldest first. */
    @Volatile var points: List<LevelPoint> = emptyList()
        private set
    /** The screen on and off, oldest first. */
    @Volatile var screen: List<ScreenEvent> = emptyList()
        private set

    private val listeners = ArrayList<() -> Unit>()

    /** Now, in ms (tests). */
    var clock: () -> Long = System::currentTimeMillis

    fun addListener(l: () -> Unit) { listeners += l }
    fun removeListener(l: () -> Unit) { listeners -= l }

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context, intent: Intent) {
            when (intent.action) {
                Intent.ACTION_BATTERY_CHANGED -> record(intent)
                Intent.ACTION_SCREEN_ON -> screen(true)
                Intent.ACTION_SCREEN_OFF -> screen(false)
            }
        }
    }

    private val steady = object : Runnable {
        override fun run() {
            ContextCompat.registerReceiver(context, null, IntentFilter(Intent.ACTION_BATTERY_CHANGED), ContextCompat.RECEIVER_NOT_EXPORTED)
                ?.let { record(it) }
            main.postDelayed(this, BatteryLog.STEADY)
        }
    }

    /** Loads what's recorded and starts recording. */
    fun start() {
        load()
        val f = IntentFilter().apply {
            addAction(Intent.ACTION_BATTERY_CHANGED)
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_SCREEN_OFF)
        }
        ContextCompat.registerReceiver(context, receiver, f, ContextCompat.RECEIVER_NOT_EXPORTED)?.let { record(it) }
        context.getSystemService(PowerManager::class.java)?.let { screen(it.isInteractive) }
        main.postDelayed(steady, BatteryLog.STEADY)
    }

    private fun record(intent: Intent) {
        val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
        val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, 100)
        if (level < 0 || scale <= 0) return
        val pct = level * 100 / scale
        val plugged = intent.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0
        add(LevelPoint(clock(), pct, plugged))
    }

    /** Adds a reading (tests too). */
    fun add(p: LevelPoint) {
        val next = BatteryLog.append(points, p) ?: return
        points = next
        save()
        changed()
    }

    private fun screen(on: Boolean) {
        val next = BatteryLog.appendScreen(screen, ScreenEvent(clock(), on)) ?: return
        screen = next
        save()
    }

    /** Tests: replaces the whole record. */
    fun replace(points: List<LevelPoint>, screen: List<ScreenEvent>) {
        this.points = points
        this.screen = screen
        save()
        changed()
    }

    private fun changed() = main.post { for (l in listeners.toList()) l() }

    private fun load() {
        try {
            if (!file.exists()) return
            val ps = ArrayList<LevelPoint>()
            val ss = ArrayList<ScreenEvent>()
            file.forEachLine { line ->
                val f = line.split(',')
                when {
                    f.size == 4 && f[0] == "L" -> ps += LevelPoint(f[1].toLong(), f[2].toInt(), f[3] == "1")
                    f.size == 3 && f[0] == "S" -> ss += ScreenEvent(f[1].toLong(), f[2] == "1")
                }
            }
            val from = clock() - BatteryLog.KEEP
            points = ps.filter { it.time >= from }.sortedBy { it.time }
            screen = ss.filter { it.time >= from }.sortedBy { it.time }
        } catch (e: Exception) {
            Log.w(TAG, "battery history unreadable; starting again", e)
        }
    }

    private fun save() {
        try {
            val sb = StringBuilder()
            for (p in points) sb.append("L,").append(p.time).append(',').append(p.level).append(',').append(if (p.charging) 1 else 0).append('\n')
            for (s in screen) sb.append("S,").append(s.time).append(',').append(if (s.on) 1 else 0).append('\n')
            val tmp = File(file.path + ".tmp")
            tmp.writeText(sb.toString())
            tmp.renameTo(file)
        } catch (e: Exception) {
            Log.w(TAG, "battery history not saved", e)
        }
    }

    private companion object {
        const val TAG = "BatteryHistory"
    }
}
