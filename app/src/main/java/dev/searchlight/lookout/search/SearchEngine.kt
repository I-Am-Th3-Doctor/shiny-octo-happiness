package dev.searchlight.lookout.search

import android.Manifest
import android.content.Context
import dev.searchlight.lookout.LookoutApp
import dev.searchlight.lookout.data.SourceKind
import dev.searchlight.lookout.system.SwitchKind
import dev.searchlight.lookout.system.Switches
import java.time.LocalDate

sealed interface Row { val key: String }

data class HeaderRow(val title: String) : Row { override val key = "h:$title" }
data class HintRow(val text: String) : Row { override val key = "hint:$text" }
data class AppRow(
    val app: AppEntry,
    val fuzzy: Boolean,
    val learned: Boolean,
    val alreadyOpen: Boolean,
    val section: String,
    val subtitle: String? = null,
) : Row { override val key = "a:$section:${app.key}" }
data class DidYouMeanRow(val app: AppEntry) : Row { override val key = "dym:${app.key}" }
data class ContactRow(val c: ContactHit) : Row { override val key = "c:${c.id}" }
data class DayRow(val date: LocalDate, val count: Int) : Row { override val key = "d:$date" }
data class EventRow(val e: EventHit) : Row { override val key = "e:${e.id}:${e.begin}" }
data class SettingRow(val s: SettingEntry) : Row { override val key = "s:${s.title}" }
data class SwitchRow(val kind: SwitchKind, val desired: Boolean?) : Row { override val key = "sw:${kind.name}" }
data class CalcRow(val expr: String, val result: String) : Row { override val key = "calc" }
data class ConvRow(val from: String, val to: String) : Row { override val key = "conv" }
data class HandoffRow(val query: String, val targets: List<Handoff>) : Row { override val key = "handoff" }
data class PermissionRow(val source: SourceKind, val permission: String) : Row { override val key = "perm:${source.key}" }
/** A match in the app underneath (opt-in on-screen search). Never stored or learned from. */
data class ScreenHitRow(val hit: dev.searchlight.lookout.screen.ScreenHit) : Row { override val key = "scr:${hit.id}" }
data class ScreenStatusRow(val text: String, val unavailable: Boolean) : Row { override val key = "scrst" }
data class TabsRow(val tabs: List<Pair<String, List<AppEntry>>>) : Row { override val key = "tabs" }

data class SearchResult(val query: String, val rows: List<Row>, val switch: SwitchKind?)

class SearchEngine(private val ctx: Context) {
    private val prefs = LookoutApp.prefs
    private val index = LookoutApp.apps

    fun search(raw: String, foregroundPkg: String?, screen: dev.searchlight.lookout.screen.ScreenSession? = null): SearchResult {
        val q = Fuzzy.normalize(raw)
        val rows = ArrayList<Row>()
        val apps = index.apps.value

        if (raw.isBlank()) {
            val counts = prefs.launchCounts
            val frequent = counts.entries.sortedByDescending { it.value }
                .mapNotNull { e -> index.byPkg(e.key) }.take(6)
            if (frequent.isNotEmpty()) {
                rows += HeaderRow("Frequent")
                frequent.forEach { rows += AppRow(it, false, false, it.pkg == foregroundPkg, "freq") }
            }
            rows += HintRow("Try “/c” for categories, “/r” for recent installs, “tomorrow”, “torch on”, or “5 km to mi”.")
            return SearchResult(raw, rows, null)
        }

        // Commands
        val cmd = raw.trim().lowercase()
        if (cmd == "/c") {
            rows += TabsRow(Categories.tabs(apps))
            return SearchResult(raw, rows, null)
        }
        if (cmd == "/r") {
            rows += HeaderRow("Recently installed")
            apps.sortedByDescending { it.installedAt }.take(30).forEach {
                rows += AppRow(it, false, false, it.pkg == foregroundPkg, "recent", relative(it.installedAt))
            }
            return SearchResult(raw, rows, null)
        }

        // Switch
        var switch: SwitchKind? = null
        if (prefs.source(SourceKind.SWITCHES)) {
            Switches.parse(raw)?.let { sq ->
                if (sq.kind != SwitchKind.TORCH || dev.searchlight.lookout.system.Torch.available) {
                    switch = sq.kind
                    rows += SwitchRow(sq.kind, sq.desired)
                }
            }
        }

        // Calculator & units
        if (prefs.source(SourceKind.CALCULATOR)) {
            Units.convert(raw)?.let { rows += ConvRow(it.from, it.to) }
                ?: Calc.evaluate(raw)?.let { rows += CalcRow(raw.trim(), Calc.format(it)) }
        }

        // Apps
        if (prefs.source(SourceKind.APPS) && q.isNotEmpty()) {
            val corrections = prefs.corrections
            val learnedPkg = corrections[q]
            val prefixLearned = if (q.length >= 3) corrections.filterKeys { it != q && it.startsWith(q) }.values.toSet() else emptySet()
            val counts = prefs.launchCounts
            val scored = apps.mapNotNull { a ->
                val m = Fuzzy.match(q, a.norm, a.words, a.compact, a.initials)
                val learned = a.pkg == learnedPkg
                val score = when {
                    learned -> 2000
                    a.pkg in prefixLearned -> maxOf(m?.score ?: 0, 870)
                    m != null -> m.score
                    else -> return@mapNotNull null
                } + minOf(40, (counts[a.pkg] ?: 0) * 2)
                Triple(a, score, (m?.fuzzy ?: false) && !learned)
            }.sortedByDescending { it.second }.take(6)

            val exactish = scored.any { !it.third }
            if (scored.isNotEmpty()) {
                val first = scored.first()
                if (!exactish && first.third) {
                    rows += DidYouMeanRow(first.first)
                    scored.drop(1).forEach { rows += AppRow(it.first, it.third, false, it.first.pkg == foregroundPkg, "apps") }
                } else {
                    scored.forEach {
                        rows += AppRow(it.first, it.third, it.second >= 2000, it.first.pkg == foregroundPkg, "apps")
                    }
                }
            }

            Categories.forQuery(q)?.let { cat ->
                val inCat = apps.filter { cat.contains(it) }
                    .sortedByDescending { counts[it.pkg] ?: 0 }
                    .filter { a -> scored.none { it.first.key == a.key } }
                    .take(8)
                if (inCat.isNotEmpty()) {
                    rows += HeaderRow(cat.title)
                    inCat.forEach { rows += AppRow(it, false, false, it.pkg == foregroundPkg, "cat") }
                }
            }
        }

        // On this screen (opt-in): ranked against the app hits — a strong on-screen match goes first.
        if (screen != null && q.isNotEmpty() && switch == null) {
            val block = ArrayList<Row>()
            when (val st = screen.status.value) {
                is dev.searchlight.lookout.screen.ScreenStatus.NotHere ->
                    block += ScreenStatusRow("On-screen search unavailable here — ${st.why.label}", true)
                dev.searchlight.lookout.screen.ScreenStatus.Reading -> block += ScreenStatusRow("Reading this screen…", false)
                is dev.searchlight.lookout.screen.ScreenStatus.Ready -> screen.search(raw).forEach { block += ScreenHitRow(it) }
                dev.searchlight.lookout.screen.ScreenStatus.Off -> Unit
            }
            if (block.isNotEmpty()) {
                block.add(0, HeaderRow("On this screen"))
                val best = block.filterIsInstance<ScreenHitRow>().maxOfOrNull { it.hit.score } ?: 0
                val appRows = rows.filter { it is AppRow || it is DidYouMeanRow }
                val strongApp = rows.any { it is AppRow && !it.fuzzy && it.section == "apps" }
                val firstApp = rows.indexOfFirst { it is AppRow || it is DidYouMeanRow }
                if (best >= 800 && (!strongApp || appRows.isEmpty()) && firstApp >= 0) rows.addAll(firstApp, block)
                else rows.addAll(block)
            }
        }

        // Contacts
        if (prefs.source(SourceKind.CONTACTS) && q.length >= 2 && switch == null) {
            if (!ContactsSource.granted(ctx)) {
                if (q.length >= 3 && rows.count { it is AppRow } < 2) rows += PermissionRow(SourceKind.CONTACTS, Manifest.permission.READ_CONTACTS)
            } else {
                val hits = ContactsSource.search(ctx, raw.trim())
                if (hits.isNotEmpty()) {
                    rows += HeaderRow("Contacts")
                    hits.forEach { rows += ContactRow(it) }
                }
            }
        }

        // Calendar
        if (prefs.source(SourceKind.CALENDAR)) {
            DateParse.parse(raw)?.let { day ->
                if (!CalendarSource.granted(ctx)) {
                    rows.add(0, PermissionRow(SourceKind.CALENDAR, Manifest.permission.READ_CALENDAR))
                } else {
                    val events = CalendarSource.eventsOn(ctx, day)
                    val block = ArrayList<Row>()
                    block += DayRow(day, events.size)
                    events.forEach { block += EventRow(it) }
                    rows.addAll(0, block)
                }
            }
        }

        // Settings
        if (prefs.source(SourceKind.SETTINGS)) {
            val s = SettingsCatalog.search(ctx, q)
            if (s.isNotEmpty()) {
                rows += HeaderRow("Settings")
                s.forEach { rows += SettingRow(it) }
            }
        }

        // Handoff
        if (prefs.source(SourceKind.HANDOFF) && raw.isNotBlank()) {
            val targets = listOf(Handoff.WEB) + Handoff.entries.filter { it.pkg != null && index.isInstalled(it.pkg) }
            rows += HandoffRow(raw.trim(), targets)
        }

        // Keep the switch row on top.
        val sw = rows.filterIsInstance<SwitchRow>()
        if (sw.isNotEmpty()) { rows.removeAll(sw.toSet()); rows.addAll(0, sw) }
        return SearchResult(raw, rows, switch)
    }

    private fun relative(t: Long): String {
        if (t <= 0) return ""
        val d = (System.currentTimeMillis() - t) / 86_400_000L
        return when {
            d < 1 -> "Installed today"
            d < 2 -> "Installed yesterday"
            d < 30 -> "Installed $d days ago"
            d < 365 -> "Installed ${d / 30} months ago"
            else -> "Installed ${d / 365} years ago"
        }
    }
}
