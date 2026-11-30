package com.broadsheet.launcher.data

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.update
import kotlinx.serialization.json.Json
import java.io.File

val BroadsheetJson = Json {
    ignoreUnknownKeys = true
    encodeDefaults = true
    prettyPrint = true
    allowStructuredMapKeys = true
}

/**
 * The single source of truth for everything the user sets: layout, settings, gestures,
 * renamed/hidden apps. Stored as one JSON file in app-private storage, which is also
 * exactly what the backup file contains.
 */
class Store(context: Context) {
    private val file = File(context.filesDir, "state.json")
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val _state = MutableStateFlow(load())
    val state: StateFlow<LauncherState> = _state.asStateFlow()

    init {
        @OptIn(FlowPreview::class)
        _state.drop(1).debounce(300).onEach { save(it) }.launchIn(scope)
    }

    fun update(block: (LauncherState) -> LauncherState) = _state.update(block)
    fun updateSettings(block: (Settings) -> Settings) = _state.update { it.copy(settings = block(it.settings)) }

    fun replaceAll(newState: LauncherState) {
        val upgraded = Migrations.upgrade(newState)
        _state.value = upgraded
        save(upgraded)
    }

    private fun load(): LauncherState = try {
        if (file.exists()) Migrations.upgrade(BroadsheetJson.decodeFromString(LauncherState.serializer(), file.readText()))
        else LauncherState()
    } catch (e: Exception) {
        LauncherState()
    }

    @Synchronized
    private fun save(s: LauncherState) {
        val tmp = File(file.parentFile, "state.json.tmp")
        tmp.writeText(BroadsheetJson.encodeToString(LauncherState.serializer(), s))
        tmp.renameTo(file)
    }
}

/** Grid math shared by the editor and "add tile". */
object Grid {
    fun overlaps(a: Tile, b: Tile) =
        a.col < b.col + b.w && b.col < a.col + a.w && a.row < b.row + b.h && b.row < a.row + a.h

    fun fits(t: Tile, others: List<Tile>, cols: Int, rows: Int): Boolean =
        t.col >= 0 && t.row >= 0 && t.w >= 1 && t.h >= 1 &&
            t.col + t.w <= cols && t.row + t.h <= rows &&
            others.none { it.id != t.id && overlaps(it, t) }

    /** First free spot scanning row by row, shrinking the tile if it has to. */
    fun findSpot(w: Int, h: Int, page: Page, cols: Int, rows: Int): Pair<Int, Int>? {
        for (r in 0 until rows) for (c in 0 until cols) {
            val probe = Tile("probe", TileType.APP, c, r, w.coerceAtMost(cols), h)
            if (fits(probe, page.tiles, cols, rows)) return c to r
        }
        return null
    }

    fun newId() = "t" + System.nanoTime().toString(36)
}
