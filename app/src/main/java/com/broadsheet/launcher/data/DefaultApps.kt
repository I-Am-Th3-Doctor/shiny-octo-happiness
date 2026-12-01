package com.broadsheet.launcher.data

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.MediaStore
import android.provider.Settings as AndroidSettings
import android.provider.Telephony
import android.telecom.TelecomManager
import kotlin.math.ceil
import kotlin.math.floor

/**
 * Upgrades saved state from older versions. Pure (no Android calls), so it also runs on
 * restored backups.
 */
object Migrations {
    fun upgrade(s0: LauncherState): LauncherState {
        var s = s0
        if (s.version < 2) s = v1to2(s)
        if (s.version < 3) s = v2to3(s)
        return s.copy(version = CURRENT_VERSION)
    }

    /**
     * v2 -> v3: the top six become six fixed slots, and the six default app tiles are bound to
     * their slot so the tiles and the panel always show the same apps.
     */
    private fun v2to3(s: LauncherState): LauncherState {
        if (s.topSix.isEmpty() || s.topSix.any { it?.role == null }) return s.copy(version = 3)
        val slots: List<Shortcut?> = AppRole.entries.map { r -> s.topSix.firstOrNull { it?.role == r } }
        val pages = s.pages.map { pg ->
            pg.copy(tiles = pg.tiles.map { t ->
                if (t.type == TileType.APP && t.role != null && t.slot == null) t.copy(slot = t.role.ordinal) else t
            })
        }
        return s.copy(topSix = slots, pages = pages, version = 3)
    }

    /**
     * v1 -> v2: the grid goes from 4 to 6 columns (same look: every tile keeps its share of
     * the width) and gains two rows at the bottom for the six app tiles. Triple tap opens the
     * top-six panel unless the user had already given it an action.
     */
    private fun v1to2(s: LauncherState): LauncherState {
        val oldCols = s.settings.columns
        val newCols = if (oldCols == 4) 6 else oldCols
        val newRows = s.settings.rows + 2
        val scale = newCols.toDouble() / oldCols
        val pages = s.pages.map { pg ->
            val scaled = pg.tiles.map { t ->
                if (scale == 1.0) t else {
                    val start = floor(t.col * scale + 1e-9).toInt()
                    val end = ceil((t.col + t.w) * scale - 1e-9).toInt()
                    t.copy(col = start, w = (end - start).coerceAtLeast(1))
                }
            }
            // Any tile that would now overlap goes to the next free spot.
            val kept = mutableListOf<Tile>()
            for (t in scaled) {
                if (Grid.fits(t, kept, newCols, newRows)) kept += t
                else Grid.findSpot(t.w, t.h, Page(kept), newCols, newRows)?.let { (c, r) -> kept += t.copy(col = c, row = r) }
                    ?: run { kept += t } // leave it; reflow in Settings can fix anything left over
            }
            Page(kept)
        }
        val g = s.settings.gestures.toMutableMap()
        if ((g[Gesture.TRIPLE_TAP]?.type ?: ActionType.NONE) == ActionType.NONE) g[Gesture.TRIPLE_TAP] = GestureAction(ActionType.TOP_SIX)
        return s.copy(
            pages = pages,
            settings = s.settings.copy(columns = newCols, rows = newRows, gestures = g),
            defaultAppsPlaced = false,
        )
    }
}

/**
 * Finds the phone's own Phone, Messages, Browser, Settings, Photos and Camera apps and puts
 * them on the home screen (3 across, 2 down, at the foot of page one) and in the top-six panel.
 */
object DefaultApps {

    /** Packages to try for each role, after the phone's own default for that job. */
    private val knownPackages = mapOf(
        AppRole.PHONE to listOf("com.google.android.dialer", "com.android.dialer", "com.samsung.android.dialer"),
        AppRole.MESSAGES to listOf("com.google.android.apps.messaging", "com.android.mms", "com.samsung.android.messaging"),
        AppRole.BROWSER to listOf("com.android.chrome", "org.mozilla.firefox", "com.sec.android.app.sbrowser"),
        AppRole.SETTINGS to listOf("com.android.settings"),
        AppRole.PHOTOS to listOf("com.google.android.apps.photos", "com.motorola.gallery", "com.sec.android.gallery3d", "com.android.gallery3d"),
        AppRole.CAMERA to listOf("com.motorola.camera3", "com.motorola.camera2", "com.google.android.GoogleCamera", "com.sec.android.app.camera", "com.android.camera2"),
    )

    /** The phone's own idea of which package does each job (default apps first). */
    private fun systemCandidates(ctx: Context, role: AppRole): List<String> {
        val pm = ctx.packageManager
        val out = mutableListOf<String>()
        fun resolve(i: Intent) {
            try {
                pm.resolveActivity(i, PackageManager.MATCH_DEFAULT_ONLY)?.activityInfo?.packageName
                    ?.takeIf { it != "android" }?.let { out += it } // "android" = the chooser, no default set
                pm.queryIntentActivities(i, 0).mapTo(out) { it.activityInfo.packageName }
            } catch (_: Exception) {}
        }
        when (role) {
            AppRole.PHONE -> {
                try { ctx.getSystemService(TelecomManager::class.java)?.defaultDialerPackage?.let { out += it } } catch (_: Exception) {}
                resolve(Intent(Intent.ACTION_DIAL))
            }
            AppRole.MESSAGES -> {
                try { Telephony.Sms.getDefaultSmsPackage(ctx)?.let { out += it } } catch (_: Exception) {}
                resolve(Intent.makeMainSelectorActivity(Intent.ACTION_MAIN, Intent.CATEGORY_APP_MESSAGING))
            }
            AppRole.BROWSER -> {
                resolve(Intent(Intent.ACTION_VIEW, Uri.parse("https://example.com")).addCategory(Intent.CATEGORY_BROWSABLE))
                resolve(Intent.makeMainSelectorActivity(Intent.ACTION_MAIN, Intent.CATEGORY_APP_BROWSER))
            }
            AppRole.SETTINGS -> resolve(Intent(AndroidSettings.ACTION_SETTINGS))
            AppRole.PHOTOS -> {
                // Google Photos first when it's there (Paper Launcher's "Photos"), then the gallery default.
                out += "com.google.android.apps.photos"
                resolve(Intent.makeMainSelectorActivity(Intent.ACTION_MAIN, Intent.CATEGORY_APP_GALLERY))
            }
            AppRole.CAMERA -> resolve(Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA))
        }
        return out
    }

    /**
     * Picks a launchable app for each role: the first candidate package that has an entry in
     * the app list (main profile preferred). Roles with no match are left out.
     */
    fun pick(candidates: Map<AppRole, List<String>>, apps: List<AppEntry>): Map<AppRole, String> {
        val byPkg = apps.sortedBy { it.isWork }.groupBy { it.component.packageName }
        val used = mutableSetOf<String>()
        val out = LinkedHashMap<AppRole, String>()
        for (role in AppRole.entries) {
            val pkgs = (candidates[role].orEmpty() + knownPackages[role].orEmpty()).distinct()
            val entry = pkgs.firstNotNullOfOrNull { p -> byPkg[p]?.firstOrNull { it.key !in used } } ?: continue
            used += entry.key
            out[role] = entry.key
        }
        return out
    }

    /**
     * Places the six tiles at the foot of page one, 3 across and 2 down, and fills the
     * top-six panel. Pure; [picked] comes from [pick].
     */
    fun place(s: LauncherState, picked: Map<AppRole, String>): LauncherState {
        val cols = s.settings.columns
        val rows = s.settings.rows
        val w = (cols / 3).coerceAtLeast(1)
        val page = s.pages.firstOrNull() ?: Page()
        val tiles = page.tiles.toMutableList()
        AppRole.entries.forEachIndexed { i, role ->
            val key = picked[role] ?: return@forEachIndexed
            if (tiles.any { it.type == TileType.APP && it.appKey == key && it.role == role }) return@forEachIndexed
            val want = Tile(Grid.newId() + i, TileType.APP, (i % 3) * w, rows - 2 + i / 3, w, 1, key, role, slot = i)
            val t = if (Grid.fits(want, tiles, cols, rows)) want
            else Grid.findSpot(w, 1, Page(tiles), cols, rows)?.let { (c, r) -> want.copy(col = c, row = r) }
            if (t != null) tiles += t
        }
        val pages = s.pages.toMutableList().ifEmpty { mutableListOf(Page()) }
        pages[0] = Page(tiles)
        return s.copy(
            pages = pages,
            topSix = AppRole.entries.map { r -> picked[r]?.let { Shortcut(it, r) } },
            defaultAppsPlaced = true,
        )
    }

    /** Settings › Top six › Reset: the phone's Phone, Messages, Browser, Settings, Photos, Camera again. */
    fun resetTopSix(ctx: Context, store: Store, apps: List<AppEntry>) {
        val picked = pick(AppRole.entries.associateWith { systemCandidates(ctx, it) }, apps)
        store.update { s -> s.copy(topSix = AppRole.entries.map { r -> picked[r]?.let { Shortcut(it, r) } }) }
    }

    /** Runs once per install (and after upgrading from v1), as soon as the app list is known. */
    fun ensurePlaced(ctx: Context, store: Store, apps: List<AppEntry>) {
        if (store.state.value.defaultAppsPlaced || apps.isEmpty()) return
        val picked = pick(AppRole.entries.associateWith { systemCandidates(ctx, it) }, apps)
        store.update { s -> if (s.defaultAppsPlaced) s else place(s, picked) }
    }
}
