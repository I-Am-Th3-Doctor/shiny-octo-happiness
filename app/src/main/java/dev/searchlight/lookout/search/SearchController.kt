package dev.searchlight.lookout.search

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.CalendarContract
import android.widget.Toast
import dev.searchlight.lookout.LookoutApp
import dev.searchlight.lookout.PermissionActivity
import dev.searchlight.lookout.system.Haptics
import dev.searchlight.lookout.system.SwitchKind
import dev.searchlight.lookout.system.Switches
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Owns the query and results for one open search, and performs every action a row offers.
 * [close] is called after anything that leaves Lookout.
 */
class SearchController(
    val ctx: Context,
    private val scope: CoroutineScope,
    private val foregroundPkg: () -> String?,
    private val close: () -> Unit,
    /** This search's view of the screen underneath (opt-in), or null. */
    val screen: dev.searchlight.lookout.screen.ScreenSession? = null,
    /** Receives the action for a tapped on-screen result; it runs after search has closed. */
    private val stashScreenAction: (dev.searchlight.lookout.screen.PendingScreenAction) -> Unit = {},
) {
    val query = MutableStateFlow("")
    private val _result = MutableStateFlow(SearchResult("", emptyList(), null))
    val result: StateFlow<SearchResult> = _result
    private val engine = SearchEngine(ctx)
    private val refresh = MutableStateFlow(0)

    init {
        scope.launch {
            val screenState = screen?.status ?: kotlinx.coroutines.flow.flowOf(null)
            combine(query, LookoutApp.apps.apps, refresh, screenState) { q, _, _, _ -> q }.collectLatest { q ->
                if (q.isNotEmpty()) delay(30)
                _result.value = withContext(Dispatchers.Default) { engine.search(q, foregroundPkg(), screen) }
            }
        }
    }

    fun rerun() { refresh.value++ }

    private fun start(i: Intent): Boolean = runCatching {
        ctx.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); true
    }.getOrElse {
        Toast.makeText(ctx, "Couldn't open that", Toast.LENGTH_SHORT).show(); false
    }

    private fun leave(i: Intent) {
        Haptics.launch(ctx)
        if (start(i)) close()
    }

    fun launchApp(app: AppEntry, row: Row?) {
        val q = Fuzzy.normalize(query.value)
        val rows = _result.value.rows
        val firstApp = rows.firstOrNull { it is AppRow || it is DidYouMeanRow }
        val wasFirst = when (firstApp) {
            is AppRow -> firstApp.app.key == app.key
            is DidYouMeanRow -> false
            else -> true
        }
        // Learn the correction when the tap needed typo tolerance or wasn't the top hit.
        if (q.isNotEmpty() && !q.startsWith("/") &&
            (row is DidYouMeanRow || (row is AppRow && (row.fuzzy || (!wasFirst && row.section == "apps"))))
        ) LookoutApp.prefs.learn(q, app.pkg)
        LookoutApp.prefs.recordLaunch(app.pkg)
        if (app.pkg == foregroundPkg()) { Haptics.close(ctx); close(); return }
        leave(LookoutApp.apps.launchIntent(app))
    }

    fun call(c: ContactHit) {
        val granted = ctx.checkSelfPermission(Manifest.permission.CALL_PHONE) == PackageManager.PERMISSION_GRANTED
        val uri = Uri.fromParts("tel", c.number, null)
        leave(Intent(if (granted) Intent.ACTION_CALL else Intent.ACTION_DIAL, uri))
    }

    fun text(c: ContactHit) = leave(Intent(Intent.ACTION_SENDTO, Uri.fromParts("smsto", c.number, null)))

    fun openContact(c: ContactHit) {
        val uri = ContentUris.withAppendedId(android.provider.ContactsContract.Contacts.CONTENT_URI, c.id)
        leave(Intent(Intent.ACTION_VIEW, uri))
    }

    fun openEvent(e: EventHit) = leave(
        Intent(Intent.ACTION_VIEW, ContentUris.withAppendedId(CalendarContract.Events.CONTENT_URI, e.id))
            .putExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, e.begin)
            .putExtra(CalendarContract.EXTRA_EVENT_END_TIME, e.end)
    )

    fun openDay(day: java.time.LocalDate) {
        val t = day.atStartOfDay(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()
        val uri = CalendarContract.CONTENT_URI.buildUpon().appendPath("time").also { ContentUris.appendId(it, t) }.build()
        leave(Intent(Intent.ACTION_VIEW, uri))
    }

    fun join(url: String) = leave(Intent(Intent.ACTION_VIEW, Uri.parse(url)))

    fun openSetting(s: SettingEntry) {
        val i = s.resolve(ctx) ?: return Toast.makeText(ctx, "That page isn't available on this phone", Toast.LENGTH_SHORT).show()
        leave(i)
    }

    fun toggle(kind: SwitchKind, desired: Boolean? = null) {
        val target = desired ?: !Switches.isOn(ctx, kind)
        val fallback = Switches.set(ctx, kind, target)
        Haptics.tick(ctx)
        if (fallback != null) leave(fallback)
        else scope.launch { delay(250); rerun() }
    }

    fun copy(text: String) {
        ctx.getSystemService(ClipboardManager::class.java)?.setPrimaryClip(ClipData.newPlainText("Lookout", text.replace(",", "")))
        Haptics.tick(ctx)
        Toast.makeText(ctx, "Copied $text", Toast.LENGTH_SHORT).show()
    }

    fun handoff(h: Handoff, q: String) = leave(h.intent(ctx, q))

    fun requestPermission(perm: String) {
        Haptics.tick(ctx)
        start(Intent(ctx, PermissionActivity::class.java).putExtra(PermissionActivity.EXTRA_PERMISSION, perm))
        close()
    }

    /**
     * An "On this screen" result: close search, then click/scroll-to/highlight that element.
     * Nothing about it is recorded — no launch count, no learned correction, no history.
     */
    fun openScreenHit(hit: dev.searchlight.lookout.screen.ScreenHit) {
        val s = screen ?: return
        dev.searchlight.lookout.screen.PendingScreenAction.from(s, hit.id)?.let(stashScreenAction)
        close()
    }

    fun openLookoutSettings() = leave(Intent(ctx, dev.searchlight.lookout.MainActivity::class.java))

    /** Enter key: flip an explicit switch command, else take the first actionable row. */
    fun submit() {
        val r = _result.value
        for (row in r.rows) {
            when (row) {
                is SwitchRow -> { toggle(row.kind, row.desired); if (Switches.isDirect(row.kind)) close(); return }
                is DidYouMeanRow -> { launchApp(row.app, row); return }
                is AppRow -> { launchApp(row.app, row); return }
                is CalcRow -> { copy(row.result); return }
                is ConvRow -> { copy(row.to); return }
                is ContactRow -> { openContact(row.c); return }
                is EventRow -> { openEvent(row.e); return }
                is SettingRow -> { openSetting(row.s); return }
                is HandoffRow -> { handoff(row.targets.first(), row.query); return }
                else -> Unit
            }
        }
    }
}
