package dev.searchlight.lookout.system

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Persistent log of the accessibility service turning on and off (kept across restarts, last 30).
 * Android doesn't tell a service *who* switched it off, so OFF entries say what could have.
 */
object ServiceLog {
    data class Entry(val at: Long, val on: Boolean, val source: String)

    private const val KEY = "entries"
    private const val MAX = 30
    private var ctx: Context? = null
    val entries = MutableStateFlow<List<Entry>>(emptyList())

    fun init(c: Context) {
        ctx = c.applicationContext
        entries.value = read()
    }

    private fun sp() = ctx?.getSharedPreferences("service_log", Context.MODE_PRIVATE)

    private fun read(): List<Entry> = sp()?.getString(KEY, null).orEmpty().lines().mapNotNull { l ->
        val p = l.split('|', limit = 3)
        if (p.size < 3) null else runCatching { Entry(p[0].toLong(), p[1] == "1", p[2]) }.getOrNull()
    }

    @Synchronized
    fun log(on: Boolean, source: String) {
        val last = entries.value.lastOrNull()
        // Collapse repeats seen by two observers (service callback + settings observer) within 3 s.
        if (last != null && last.on == on && System.currentTimeMillis() - last.at < 3000) return
        val list = (entries.value + Entry(System.currentTimeMillis(), on, source.replace('\n', ' ').replace('|', '/'))).takeLast(MAX)
        entries.value = list
        sp()?.edit()?.putString(KEY, list.joinToString("\n") { "${it.at}|${if (it.on) 1 else 0}|${it.source}" })?.apply()
        Diag.info("Service ${if (on) "ON" else "OFF"}: $source")
    }

    fun fmt(t: Long): String = SimpleDateFormat("MMM d HH:mm:ss", Locale.getDefault()).format(Date(t))
}
