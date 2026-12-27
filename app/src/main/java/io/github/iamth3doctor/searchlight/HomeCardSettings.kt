package io.github.iamth3doctor.searchlight

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.text.format.DateFormat
import android.view.ViewGroup
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.Toast
import io.github.iamth3doctor.searchlight.cards.CardType
import io.github.iamth3doctor.searchlight.island.IslandFeed
import io.github.iamth3doctor.searchlight.island.IslandModel
import io.github.iamth3doctor.searchlight.ui.SettingsPage
import io.github.iamth3doctor.searchlight.ui.px
import io.github.iamth3doctor.searchlight.ui.wrappingItems
import io.github.iamth3doctor.searchlight.ui.wrappingSingleChoice
import io.github.iamth3doctor.searchlight.weather.TempUnit
import java.util.Date

/**
 * The home cards, idle card, weather and Dynamic Island settings (what Widget Center held),
 * built as Material 3 groups so Settings and Widget Center show the same rows. Every row does
 * what it did: the same prefs, the same pickers, the same side effects.
 */
class HomeCardSettings(private val activity: Activity, private val page: SettingsPage) {

    private val app get() = activity.searchlight
    private val prefs get() = app.prefs
    private fun str(id: Int) = activity.getString(id)

    private var cards: SettingsPage.Group? = null
    private var idle: SettingsPage.Group? = null
    private var weather: SettingsPage.Group? = null
    private var island: SettingsPage.Group? = null
    private var diagnostics: SettingsPage.Group? = null

    fun cards(g: SettingsPage.Group) { cards = g; buildCards(g) }
    fun idle(g: SettingsPage.Group) { idle = g; buildIdle(g) }
    fun weather(g: SettingsPage.Group) { weather = g; buildWeather(g) }
    fun island(g: SettingsPage.Group) { island = g; buildIsland(g) }
    fun diagnostics(g: SettingsPage.Group) { diagnostics = g; buildDiagnostics(g) }

    /** Everything again, from prefs (after a change, on resume, when the weather updates). */
    fun refresh() {
        cards?.let { it.clear(); buildCards(it) }
        idle?.let { it.clear(); buildIdle(it) }
        weather?.let { it.clear(); buildWeather(it) }
        island?.let { it.clear(); buildIsland(it) }
        diagnostics?.let { it.clear(); buildDiagnostics(it) }
        page.apply()
    }

    // ------------------------------------------------------------------ cards

    private fun buildCards(g: SettingsPage.Group) {
        g.note(str(R.string.wc_cards_help))
        val order = prefs.cardOrder
        val off = prefs.disabledCards
        order.forEachIndexed { i, type -> cardRow(g, type, i, order, type !in off) }
    }

    private fun cardRow(g: SettingsPage.Group, type: CardType, index: Int, order: List<CardType>, on: Boolean) {
        val kit = page.kit
        val row = page.Row(str(type.title), str(type.description), "card widget")
        fun arrow(icon: Int, desc: Int, enabled: Boolean, delta: Int) = kit.iconButton(icon, str(desc)) { move(order, index, delta) }.apply {
            isEnabled = enabled
            alpha = if (enabled) 1f else 0.38f
        }
        val up = arrow(R.drawable.ic_arrow_up, R.string.move_up, index > 0, -1)
        val down = arrow(R.drawable.ic_arrow_down, R.string.move_down, index < order.lastIndex, +1)
        val sw = kit.switch(on)
        row.switch = sw
        row.trailing(up)
        row.trailing(down)
        row.trailing(sw)
        (up.layoutParams as LinearLayout.LayoutParams).marginStart = kit.dp(4f)
        (down.layoutParams as LinearLayout.LayoutParams).marginStart = 0
        (sw.layoutParams as LinearLayout.LayoutParams).marginStart = kit.dp(8f)
        row.clickable {
            sw.isChecked = !sw.isChecked
            prefs.disabledCards = if (sw.isChecked) prefs.disabledCards - type else prefs.disabledCards + type
            refresh()
        }
        row.asSwitch()
        g.add(row)
    }

    private fun move(order: List<CardType>, index: Int, delta: Int) {
        val list = order.toMutableList()
        list.add(index + delta, list.removeAt(index))
        prefs.cardOrder = list
        refresh()
    }

    // ------------------------------------------------------------------ idle card

    private fun buildIdle(g: SettingsPage.Group) {
        val enabled = prefs.enabledCards
        g.nav(str(R.string.wc_idle_card), str(prefs.idleCard.title), "idle card home") { pickIdleCard() }
        g.toggle(str(R.string.wc_music_front), null, prefs.musicAutoFront, "music") { prefs.musicAutoFront = it }
        if (enabled.isEmpty()) g.note(str(R.string.wc_no_cards))
    }

    private fun pickIdleCard() {
        val choices = prefs.enabledCards.ifEmpty { return }
        AlertDialog.Builder(activity)
            .setTitle(R.string.wc_idle_card)
            .wrappingSingleChoice(choices.map { str(it.title) }, choices.indexOf(prefs.idleCard)) { d, which ->
                prefs.idleCard = choices[which]
                d.dismiss()
                refresh()
            }
            .show()
    }

    // ------------------------------------------------------------------ weather

    private fun buildWeather(g: SettingsPage.Group) {
        val units = TempUnit.entries
        g.segmented(str(R.string.wc_units), null, units.map { it.symbol }, units.indexOf(prefs.tempUnit), "temperature fahrenheit celsius") { i ->
            prefs.tempUnit = units[i]
            refresh()
        }
        val place = prefs.manualPlace
        g.nav(
            str(R.string.wc_location),
            place?.label ?: str(if (app.weather.hasLocationPermission()) R.string.wc_location_device else R.string.wc_location_device_needs_permission),
            "weather place city",
        ) { pickLocation() }
        val data = app.weather.state.data
        g.nav(
            str(R.string.weather_refresh),
            if (data == null) str(R.string.wc_never_updated)
            else activity.getString(R.string.weather_updated, DateFormat.getTimeFormat(activity).format(Date(data.fetchedAt))) + " · " + data.locationName,
            "weather update",
            chevron = false,
        ) { app.weather.refresh() }
        g.note(str(R.string.wc_weather_privacy))
    }

    private fun pickLocation() {
        AlertDialog.Builder(activity)
            .setTitle(R.string.wc_location)
            .wrappingItems(listOf(str(R.string.wc_use_device_location), str(R.string.wc_search_place))) { _, which ->
                if (which == 0) useDeviceLocation() else searchPlace()
            }
            .show()
    }

    private fun useDeviceLocation() {
        prefs.manualPlace = null
        if (app.weather.hasLocationPermission()) {
            app.weather.refresh()
            refresh()
        } else {
            prefs.markAsked(arrayOf(Manifest.permission.ACCESS_COARSE_LOCATION))
            activity.requestPermissions(arrayOf(Manifest.permission.ACCESS_COARSE_LOCATION), REQUEST_LOCATION)
        }
    }

    /** True if it was one of ours (location for the weather, Bluetooth for headphones). */
    fun onRequestPermissionsResult(requestCode: Int): Boolean {
        when (requestCode) {
            REQUEST_BLUETOOTH -> refresh()
            REQUEST_LOCATION -> {
                if (!app.weather.hasLocationPermission()) Toast.makeText(activity, R.string.wc_location_denied, Toast.LENGTH_LONG).show()
                app.weather.refresh()
                refresh()
            }
            else -> return false
        }
        return true
    }

    private fun searchPlace() {
        val input = EditText(activity).apply {
            hint = str(R.string.wc_search_place_hint)
            setSingleLine()
        }
        val box = LinearLayout(activity).apply {
            setPadding(activity.px(R.dimen.space_l), activity.px(R.dimen.space_s), activity.px(R.dimen.space_l), 0)
            addView(input, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }
        AlertDialog.Builder(activity)
            .setTitle(R.string.wc_search_place)
            .setView(box)
            .setPositiveButton(R.string.wc_search) { _, _ ->
                val q = input.text.toString().trim()
                if (q.length < 2) return@setPositiveButton
                app.weather.searchPlaces(q) { places ->
                    when {
                        activity.isFinishing -> Unit
                        places == null -> Toast.makeText(activity, R.string.wc_search_failed, Toast.LENGTH_LONG).show()
                        places.isEmpty() -> Toast.makeText(activity, activity.getString(R.string.wc_no_places, q), Toast.LENGTH_LONG).show()
                        else -> AlertDialog.Builder(activity)
                            .setTitle(R.string.wc_pick_place)
                            .wrappingItems(places.map { it.label }) { _, which ->
                                prefs.manualPlace = places[which]
                                app.weather.refresh()
                                refresh()
                            }
                            .show()
                    }
                }
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    // ------------------------------------------------------------------ island

    private fun buildIsland(g: SettingsPage.Group) {
        g.toggle(str(R.string.wc_island_on), null, prefs.islandOn, "pill notch dynamic island") {
            prefs.islandOn = it
            IslandFeed.setEnabled(it) // off: no reading for it; on: the shade read again
        }
        g.note(str(R.string.wc_island_help), "pill")
        val idles = IslandModel.Idle.entries
        g.segmented(str(R.string.wc_island_idle), null, idles.map { str(idleLabel(it)) }, idles.indexOf(prefs.islandIdle), "pill idle") { i ->
            prefs.islandIdle = idles[i]
            refresh()
        }
        val busies = IslandModel.Busy.entries
        g.segmented(str(R.string.wc_island_busy), null, busies.map { str(busyLabel(it)) }, busies.indexOf(prefs.islandWhileBusy), "pill keyboard drawer") { i ->
            prefs.islandWhileBusy = busies[i]
            refresh()
        }
        g.toggle(str(R.string.wc_island_dynamic), null, prefs.islandDynamicColor, "pill colour color") { prefs.islandDynamicColor = it }
        g.toggle(str(R.string.wc_island_notifications), null, prefs.islandNotifications, "pill notifications") { prefs.islandNotifications = it }
        val muted = prefs.islandMutedApps.size
        g.nav(str(R.string.wc_island_muted), if (muted == 0) str(R.string.wc_island_muted_none) else activity.resources.getQuantityString(R.plurals.wc_island_muted_count, muted, muted), "pill notifications apps") { pickMutedApps() }
        val colored = prefs.islandAppColors.size
        g.nav(str(R.string.wc_island_colors), if (colored == 0) str(R.string.wc_island_colors_none) else activity.resources.getQuantityString(R.plurals.wc_island_colors_count, colored, colored), "pill colour color apps") { pickAppForColors() }
        val btOn = activity.checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) == android.content.pm.PackageManager.PERMISSION_GRANTED
        g.nav(str(R.string.wc_island_headphones), str(if (btOn) R.string.wc_island_headphones_on else R.string.wc_island_headphones_off), "bluetooth battery pill", chevron = !btOn) {
            if (!btOn) activity.requestPermissions(arrayOf(Manifest.permission.BLUETOOTH_CONNECT), REQUEST_BLUETOOTH)
        }
        g.note(str(R.string.wc_island_video_help), "video picture in picture pip")
    }

    /**
     * Diagnostics: is the listener there, what's in the shade, what the island holds, and the
     * last thing that cleared a notification (tap it with access off to turn it on); then the
     * main-thread stall and island failure log (tap to send it).
     */
    private fun buildDiagnostics(g: SettingsPage.Group) {
        val feed = IslandFeed
        val access = androidx.core.app.NotificationManagerCompat.getEnabledListenerPackages(activity).contains(activity.packageName)
        if (access && !feed.connected) io.github.iamth3doctor.searchlight.media.MediaListenerService.rebind(activity)
        fun yes(b: Boolean) = str(if (b) R.string.wc_island_diag_yes else R.string.wc_island_diag_no)
        g.nav(str(R.string.wc_island_diag), activity.getString(R.string.wc_island_diag_summary,
            yes(access), yes(feed.connected), feed.activeCount, feed.queued, feed.lastCancel ?: str(R.string.wc_island_diag_none)), "island pill notifications listener", chevron = false) {
            if (!access) io.github.iamth3doctor.searchlight.ui.Permissions.openNotificationListenerSettings(activity) else refresh()
        }.apply { summaryView.maxLines = 6 }
        val ui = io.github.iamth3doctor.searchlight.diag.UiLog
        g.nav(str(R.string.wc_ui_log), ui.last ?: str(R.string.wc_ui_log_none), "log freeze stall", chevron = false) {
            val text = ui.text()
            if (text.isBlank()) {
                Toast.makeText(activity, R.string.wc_ui_log_none, Toast.LENGTH_SHORT).show()
            } else {
                val send = android.content.Intent(android.content.Intent.ACTION_SEND).setType("text/plain")
                    .putExtra(android.content.Intent.EXTRA_SUBJECT, str(R.string.wc_ui_log))
                    .putExtra(android.content.Intent.EXTRA_TEXT, text)
                activity.startActivity(android.content.Intent.createChooser(send, str(R.string.wc_ui_log)))
            }
        }.apply { summaryView.maxLines = 4 }
    }

    private fun idleLabel(i: IslandModel.Idle) = when (i) {
        IslandModel.Idle.HIDDEN -> R.string.wc_island_idle_hidden
        IslandModel.Idle.MINIMAL -> R.string.wc_island_idle_minimal
        IslandModel.Idle.WEATHER -> R.string.wc_island_idle_weather
    }

    private fun busyLabel(b: IslandModel.Busy) = when (b) {
        IslandModel.Busy.SMALL -> R.string.wc_island_busy_small
        IslandModel.Busy.HIDE -> R.string.wc_island_busy_hide
    }

    /** Launchable apps by package (one row per app), sorted by name. */
    private fun appChoices(): List<Pair<String, String>> = app.apps.apps
        .filter { !it.isSelf }
        .distinctBy { it.component.packageName }
        .map { it.component.packageName to it.label }

    private fun pickMutedApps() {
        val apps = appChoices()
        val muted = prefs.islandMutedApps.toMutableSet()
        val checked = BooleanArray(apps.size) { apps[it].first in muted }
        AlertDialog.Builder(activity)
            .setTitle(R.string.wc_island_muted)
            .setMultiChoiceItems(apps.map { it.second }.toTypedArray(), checked) { _, which, on ->
                if (on) muted += apps[which].first else muted -= apps[which].first
            }
            .setPositiveButton(android.R.string.ok) { _, _ ->
                prefs.islandMutedApps = muted
                refresh()
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun pickAppForColors() {
        val apps = appChoices()
        val set = IslandModel.parseAppColors(prefs.islandAppColors)
        AlertDialog.Builder(activity)
            .setTitle(R.string.wc_island_colors)
            .wrappingItems(apps.map { (pkg, label) -> if (pkg in set) "$label ●" else label }) { _, which -> pickColors(apps[which]) }
            .show()
    }

    /** A background for this app's island, from a few swatches (text picks itself: white or black). */
    private fun pickColors(app: Pair<String, String>) {
        val names = activity.resources.getStringArray(R.array.wc_island_swatch_names).toList()
        val choices = listOf(str(R.string.wc_island_colors_default)) + names
        AlertDialog.Builder(activity)
            .setTitle(app.second)
            .wrappingItems(choices) { _, which ->
                val others = prefs.islandAppColors.filterNot { it.startsWith(app.first + "|") }.toSet()
                prefs.islandAppColors = if (which == 0) others else {
                    val bg = ISLAND_SWATCHES[which - 1]
                    val c = IslandModel.AppColors(bg, IslandModel.readableOn(bg))
                    others + IslandModel.formatAppColors(app.first, c)
                }
                refresh()
            }
            .show()
    }

    companion object {
        // Request codes apart from Settings' own (1, 2) and the file-access flow's (140, 141).
        const val REQUEST_LOCATION = 31
        const val REQUEST_BLUETOOTH = 32

        /** Island backgrounds, in the order of wc_island_swatch_names. */
        val ISLAND_SWATCHES = intArrayOf(
            0xFF1C1C1E.toInt(), 0xFF0A84FF.toInt(), 0xFF30B0C7.toInt(), 0xFF34C759.toInt(),
            0xFFFFD60A.toInt(), 0xFFFF9F0A.toInt(), 0xFFFF375F.toInt(), 0xFFBF5AF2.toInt(), 0xFFF2F2F7.toInt(),
        )
    }
}
