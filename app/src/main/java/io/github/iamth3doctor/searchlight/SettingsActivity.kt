package io.github.iamth3doctor.searchlight

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.app.role.RoleManager
import android.content.Context
import android.content.Intent
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.text.InputType
import android.text.format.DateUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import io.github.iamth3doctor.searchlight.cards.QuickAction
import io.github.iamth3doctor.searchlight.data.FavoritesMode
import io.github.iamth3doctor.searchlight.data.Prefs
import io.github.iamth3doctor.searchlight.data.WebEngine
import io.github.iamth3doctor.searchlight.data.WebSearchUrl
import io.github.iamth3doctor.searchlight.focus.FocusRules
import io.github.iamth3doctor.searchlight.gestures.GestureAction
import io.github.iamth3doctor.searchlight.gestures.GestureService
import io.github.iamth3doctor.searchlight.gestures.HomeGesture
import io.github.iamth3doctor.searchlight.iconpack.IconPackActivity
import io.github.iamth3doctor.searchlight.media.MusicApps
import io.github.iamth3doctor.searchlight.ui.FrostedDrawable
import io.github.iamth3doctor.searchlight.ui.GlassTint
import io.github.iamth3doctor.searchlight.ui.Permissions
import io.github.iamth3doctor.searchlight.ui.SettingsKit
import io.github.iamth3doctor.searchlight.ui.SettingsKit.Font
import io.github.iamth3doctor.searchlight.ui.SettingsPage
import io.github.iamth3doctor.searchlight.ui.SettingsScheme
import io.github.iamth3doctor.searchlight.ui.edgeToEdge
import io.github.iamth3doctor.searchlight.ui.px
import io.github.iamth3doctor.searchlight.ui.pxF
import io.github.iamth3doctor.searchlight.ui.wrappingItems
import io.github.iamth3doctor.searchlight.ui.wrappingSingleChoice
import java.text.NumberFormat

/** Tags each empty favorite slot row in Settings (tests). */
internal const val FAVORITE_EMPTY_SLOT_TAG = "favorite_empty_slot"

/**
 * Settings, in Material 3: Appearance, Home screen, Search, Dynamic Island, Gestures & input,
 * Advanced & diagnostics, About, with a search over all of it. Every row keeps what it did:
 * the same prefs, defaults, pickers and side effects; only where it sits and how it looks
 * changed.
 */
class SettingsActivity : Activity() {

    private val app get() = searchlight
    private val prefs get() = app.prefs
    private lateinit var page: SettingsPage
    private lateinit var kit: SettingsKit
    private val s get() = kit.s
    private lateinit var home: HomeCardSettings
    private val favoritesChanged: () -> Unit = { renderFavorites() }
    private val filesChanged: () -> Unit = { renderIndexStatus() }
    private val weatherChanged: () -> Unit = { home.refresh() }

    private lateinit var defaultRow: SettingsPage.Row
    private lateinit var greetingRow: SettingsPage.Row
    private lateinit var webEngineRow: SettingsPage.Row
    private lateinit var customEngineRow: SettingsPage.Row
    private lateinit var customEngineName: EditText
    private lateinit var customEngineNameError: TextView
    private lateinit var customEngineUrl: EditText
    private lateinit var customEngineUrlError: TextView
    private lateinit var iconPackRow: SettingsPage.Row
    private lateinit var iconThemeRow: SettingsPage.Row
    private lateinit var glassSlider: SeekBar
    private lateinit var glassValue: TextView
    private lateinit var calendarTargetRow: SettingsPage.Row
    private lateinit var calendarMoveRow: SettingsPage.Row
    private lateinit var musicGroup: SettingsPage.Group
    private lateinit var quickGroup: SettingsPage.Group
    private lateinit var favoritesGroup: SettingsPage.Group
    private lateinit var focusGroup: SettingsPage.Group
    private lateinit var searchAccessRow: SettingsPage.Row
    private lateinit var filesGroup: SettingsPage.Group
    private lateinit var gesturesGroup: SettingsPage.Group
    private lateinit var permissionsGroup: SettingsPage.Group
    private lateinit var indexGroup: SettingsPage.Group

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(newBase)
        // Light/dark as set in Appearance (or the system's): the theme, dialogs and night resources follow it.
        val prefs = runCatching { (newBase.applicationContext as SearchlightApp).prefs }.getOrNull()
        SettingsPage.themedContext(newBase, prefs)?.let { applyOverrideConfiguration(it) }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val scheme = SettingsScheme.of(this, prefs.settingsDynamicColor, prefs.settingsSeed)
        kit = SettingsKit(this, scheme)
        page = SettingsPage(this, kit, getString(R.string.settings_title))
        home = HomeCardSettings(this, page)

        buildAppearance()
        buildHome()
        buildSearch()
        buildIsland()
        buildGestures()
        buildAdvanced()
        buildAbout()

        setContentView(page.root)
        edgeToEdge(lightBackground = !scheme.dark)
        page.ready()
        page.restore(savedInstanceState)

        prefs.addFavoritesListener(favoritesChanged)
        app.apps.addListener(favoritesChanged)
        app.files.addListener(filesChanged)
        app.weather.addListener(weatherChanged)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        page.save(outState)
    }

    override fun onDestroy() {
        prefs.removeFavoritesListener(favoritesChanged)
        app.apps.removeListener(favoritesChanged)
        app.files.removeListener(filesChanged)
        app.weather.removeListener(weatherChanged)
        super.onDestroy()
    }

    override fun onResume() {
        super.onResume()
        app.startSources()
        app.autoFavorites.refreshIfStale() // usage access may have just been granted
        render()
        renderCalendarWidget()
    }

    // ------------------------------------------------------------------ 1. Appearance

    private fun buildAppearance() {
        val sec = page.section("appearance", getString(R.string.settings_section_appearance), R.drawable.ic_palette)
        val look = sec.group(getString(R.string.settings_group_colors))
        look.segmented(
            getString(R.string.settings_theme), getString(R.string.settings_theme_summary),
            listOf(getString(R.string.settings_theme_system), getString(R.string.settings_theme_light), getString(R.string.settings_theme_dark)),
            prefs.settingsTheme, "dark light night mode theme",
        ) { i -> prefs.settingsTheme = i; recreate() }
        val available = SettingsScheme.dynamicAvailable
        look.toggle(
            getString(R.string.settings_dynamic_color),
            getString(if (available) R.string.settings_dynamic_color_summary else R.string.settings_dynamic_color_unavailable),
            prefs.settingsDynamicColor && available, "material you wallpaper colour monet",
        ) { on -> prefs.settingsDynamicColor = on; recreate() }.apply { enabled = available }
        if (!available || !prefs.settingsDynamicColor) {
            val seeds = SettingsScheme.SEEDS
            val chosen = prefs.settingsSeed.coerceIn(0, seeds.lastIndex)
            look.add(page.Row(getString(R.string.settings_seed), getString(seeds[chosen].name), "seed colour color accent " +
                seeds.joinToString(" ") { getString(it.name) }).apply { below(seedSwatches(chosen)) })
        }

        val walls = sec.group(getString(R.string.settings_group_wallpaper_icons))
        walls.nav(getString(R.string.wallpapers_title), getString(R.string.settings_wallpapers_summary), "background lock screen") {
            io.github.iamth3doctor.searchlight.wallpaper.WallpaperActivity.open(this)
        }
        iconPackRow = walls.nav(getString(R.string.icon_pack_title), null, "icons") { startActivity(Intent(this, IconPackActivity::class.java)) }
        iconThemeRow = walls.toggle(getString(R.string.icon_theme_title), null, app.iconThemes.enabled, "icons") { on ->
            if (on == app.iconThemes.enabled) return@toggle
            app.iconThemes.enabled = on
            renderIconTheme()
        }

        // Glass transparency: how clear or solid every frosted surface is, live.
        val glass = sec.group()
        val row = page.Row(getString(R.string.glass_title), null, "transparency blur frosted glass")
        glassValue = kit.text(Font.LABEL_LARGE, s.primary)
        row.trailing(glassValue)
        glassSlider = kit.slider(SeekBar(this)).apply { contentDescription = getString(R.string.glass_title) }
        row.below(glassSlider)
        row.below(LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            addView(kit.text(Font.BODY_MEDIUM, s.onSurfaceVariant, getString(R.string.glass_clear)), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            addView(kit.text(Font.BODY_MEDIUM, s.onSurfaceVariant, getString(R.string.glass_solid)).apply { gravity = Gravity.END },
                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        })
        glass.add(row)
        setupGlassSlider()
    }

    /** The seed colors as 40dp swatches (48dp touch); the chosen one ringed and checked. */
    private fun seedSwatches(chosen: Int): View {
        val bar = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        SettingsScheme.SEEDS.forEachIndexed { i, seed ->
            val on = i == chosen
            val dot = TextView(this).apply {
                gravity = Gravity.CENTER
                text = if (on) "✓" else null
                setTextColor(0xFFFFFFFF.toInt())
                background = android.graphics.drawable.InsetDrawable(GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(seed.color)
                    if (on) setStroke(kit.dp(3f), s.onSurface)
                }, kit.dp(4f))
                contentDescription = getString(seed.name)
                isSelected = on
                setOnClickListener { if (!on) { prefs.settingsSeed = i; recreate() } }
            }
            bar.addView(dot, LinearLayout.LayoutParams(kit.dp(48f), kit.dp(48f)).apply { marginEnd = kit.dp(4f) })
        }
        return android.widget.HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; addView(bar) }
    }

    /** The icon theme's line: how many apps it draws, or that it's off. */
    private fun renderIconTheme() {
        iconThemeRow.switch?.isChecked = app.iconThemes.enabled
        iconThemeRow.summary = if (app.iconThemes.enabled) {
            val n = app.iconThemes.themedCount()
            resources.getQuantityString(R.plurals.icon_theme_count, n, n)
        } else getString(R.string.icon_theme_off)
    }

    /** "Glass transparency": moving it redraws the glass here at once; home redraws on return. */
    private fun setupGlassSlider() {
        val slider = glassSlider
        FrostedDrawable.setGlassLevel(prefs.glassLevel)
        slider.max = GlassTint.LEVEL_MAX
        slider.progress = prefs.glassLevel
        showGlassLevel(prefs.glassLevel)
        slider.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(s: SeekBar, value: Int, fromUser: Boolean) {
                if (!fromUser) return
                prefs.setGlassLevelByUser(value) // (in Focus, this level then stays after leaving it)
                FrostedDrawable.setGlassLevel(value) // every glass surface redraws, here and on home
                showGlassLevel(value)
            }
            override fun onStartTrackingTouch(s: SeekBar) = Unit
            override fun onStopTrackingTouch(s: SeekBar) = Unit
        })
    }

    private fun showGlassLevel(value: Int) {
        val text = getString(R.string.glass_value, value)
        glassValue.text = text
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            glassSlider.stateDescription = "$text, ${getString(R.string.glass_clear)} to ${getString(R.string.glass_solid)}"
        }
    }

    // ------------------------------------------------------------------ 2. Home screen

    private fun buildHome() {
        val sec = page.section("home", getString(R.string.settings_sec_home), R.drawable.ic_home)
        val general = sec.group()
        defaultRow = general.nav(getString(R.string.settings_default_home), null, "launcher default") { requestDefaultHome() }
        greetingRow = general.nav(getString(R.string.settings_greeting), null, "hello name") { editGreeting() }

        home.cards(sec.group(getString(R.string.wc_section_cards)))
        home.idle(sec.group(getString(R.string.wc_section_idle)))
        home.weather(sec.group(getString(R.string.wc_section_weather)))

        val calendar = sec.group(getString(R.string.settings_section_calendar))
        calendarTargetRow = calendar.nav(getString(R.string.settings_calendar_target), null, "calendar events google") { pickCalendarTarget() }
        calendarMoveRow = calendar.nav(getString(R.string.settings_calendar_move), null, "calendar events phone only local", chevron = false) { confirmMoveLocal() }
            .apply { enabled = false }

        musicGroup = sec.group(getString(R.string.settings_section_music))
        quickGroup = sec.group(getString(R.string.settings_section_quick_actions))
        favoritesGroup = sec.group(getString(R.string.settings_section_favorites))
        focusGroup = sec.group(getString(R.string.focus_settings_header))
    }

    private fun roleManager(): RoleManager? =
        getSystemService(RoleManager::class.java)?.takeIf { it.isRoleAvailable(RoleManager.ROLE_HOME) }

    private fun isDefaultHome() = roleManager()?.isRoleHeld(RoleManager.ROLE_HOME) == true

    private fun requestDefaultHome() {
        val rm = roleManager()
        if (rm != null && !rm.isRoleHeld(RoleManager.ROLE_HOME)) {
            @Suppress("DEPRECATION")
            startActivityForResult(rm.createRequestRoleIntent(RoleManager.ROLE_HOME), REQUEST_HOME_ROLE)
        } else {
            startActivity(Intent(Settings.ACTION_HOME_SETTINGS))
        }
    }

    private fun editGreeting() {
        val input = EditText(this).apply {
            setText(prefs.greeting)
            hint = getString(R.string.settings_greeting_hint)
            setSingleLine()
        }
        val pad = px(R.dimen.space_l)
        val container = LinearLayout(this).apply {
            setPadding(pad, px(R.dimen.space_s), pad, 0)
            addView(input, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        }
        AlertDialog.Builder(this)
            .setTitle(R.string.settings_greeting)
            .setView(container)
            .setPositiveButton(android.R.string.ok) { _, _ ->
                prefs.greeting = input.text.toString()
                render()
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    // Calendar widget

    private val calendarWriter by lazy { io.github.iamth3doctor.searchlight.calendar.CalendarWriter(this) }
    private val calendarWorker by lazy { java.util.concurrent.Executors.newSingleThreadExecutor() }

    /** Where new events go, and any events stranded on phone-only calendars (with the move). */
    private fun renderCalendarWidget() {
        calendarWorker.execute {
            val target = calendarWriter.target(prefs.calendarTarget)
            val chosen = calendarWriter.writable().firstOrNull { it.id == prefs.calendarTarget }
            val local = calendarWriter.localEventCount()
            val readable = calendarWriter.canRead()
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                calendarTargetRow.summary = when {
                    !readable -> getString(R.string.settings_calendar_needs_access)
                    chosen != null -> chosen.name
                    target != null -> getString(R.string.settings_calendar_target_default) + " (" + target.name + ")"
                    else -> getString(R.string.cal_no_google)
                }
                calendarMoveRow.summary = if (local > 0) resources.getQuantityString(R.plurals.settings_calendar_move_count, local, local)
                else getString(R.string.settings_calendar_move_none)
                calendarMoveRow.enabled = local > 0 && target != null
                calendarMoveRow.shown = readable
            }
        }
    }

    /** Synced calendars only: a phone-only calendar is never offered. */
    private fun pickCalendarTarget() {
        calendarWorker.execute {
            val cals = calendarWriter.writable()
            runOnUiThread {
                if (cals.isEmpty()) {
                    Toast.makeText(this, if (calendarWriter.canRead()) R.string.cal_no_google else R.string.settings_calendar_needs_access, Toast.LENGTH_LONG).show()
                    return@runOnUiThread
                }
                val labels = listOf(getString(R.string.settings_calendar_target_default)) +
                    cals.map { if (it.account.isNotEmpty() && it.account != it.name) "${it.name} · ${it.account}" else it.name }
                val checked = cals.indexOfFirst { it.id == prefs.calendarTarget }.let { if (it < 0) 0 else it + 1 }
                AlertDialog.Builder(this).setTitle(R.string.settings_calendar_target)
                    .wrappingSingleChoice(labels, checked) { d, which ->
                        d.dismiss()
                        prefs.calendarTarget = if (which == 0) -1L else cals[which - 1].id
                        renderCalendarWidget()
                    }.show()
            }
        }
    }

    /** One time: events on phone-only calendars to the Google calendar (copied, then the originals removed). */
    private fun confirmMoveLocal() {
        if (!calendarWriter.canWrite()) {
            requestPermissions(arrayOf(Manifest.permission.READ_CALENDAR, Manifest.permission.WRITE_CALENDAR), REQUEST_RUNTIME)
            return
        }
        calendarWorker.execute {
            val target = calendarWriter.target(prefs.calendarTarget)
            runOnUiThread {
                if (target == null) return@runOnUiThread
                moveDialog = AlertDialog.Builder(this)
                    .setTitle(R.string.settings_calendar_move)
                    .setMessage(getString(R.string.settings_calendar_move_confirm, target.name))
                    .setPositiveButton(R.string.settings_calendar_move_go) { _, _ ->
                        calendarWorker.execute {
                            val result = calendarWriter.moveLocalEvents(target.id)
                            runOnUiThread {
                                var msg = resources.getQuantityString(R.plurals.settings_calendar_moved, result.moved, result.moved, target.name)
                                if (result.failed > 0) msg += " " + getString(R.string.settings_calendar_move_failed, result.failed)
                                Toast.makeText(this, msg, Toast.LENGTH_LONG).show()
                                renderCalendarWidget()
                            }
                        }
                    }
                    .setNegativeButton(android.R.string.cancel, null)
                    .show()
            }
        }
    }

    /** The move confirmation last shown (tests). */
    internal var moveDialog: AlertDialog? = null

    // Music Player + Quick Actions

    private fun renderTileSettings() {
        musicGroup.clear()
        val pkg = prefs.defaultMusicPackage
        val current = when {
            pkg == null -> getString(R.string.music_default_auto)
            MusicApps.isInstalled(this, pkg) -> MusicApps.label(this, pkg)
            else -> getString(R.string.music_default_missing, pkg)
        }
        musicGroup.nav(getString(R.string.music_default_player), current, "music player app") { pickMusicPlayer() }

        quickGroup.clear()
        prefs.quickActionSlots.forEachIndexed { i, action ->
            quickGroup.nav(getString(R.string.qa_slot, i + 1), getString(action.label), "quick action tile") { pickQuickAction(i) }
        }
        page.apply()
    }

    /** "Automatic" + every installed media app found on the device. */
    private fun pickMusicPlayer() {
        val apps = MusicApps.installed(this)
        val labels = listOf(getString(R.string.music_default_auto)) + apps.map { it.label }
        val checked = apps.indexOfFirst { it.packageName == prefs.defaultMusicPackage }.let { if (it < 0) 0 else it + 1 }
        AlertDialog.Builder(this)
            .setTitle(R.string.music_default_player)
            .wrappingSingleChoice(labels, checked) { d, which ->
                prefs.defaultMusicPackage = if (which == 0) null else apps[which - 1].packageName
                d.dismiss()
                render()
            }
            .apply { if (apps.isEmpty()) setMessage(R.string.music_no_apps) }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun pickQuickAction(slot: Int) {
        val actions = QuickAction.entries
        AlertDialog.Builder(this)
            .setTitle(getString(R.string.qa_slot, slot + 1))
            .wrappingSingleChoice(actions.map { getString(it.label) }, actions.indexOf(prefs.quickActionSlots[slot])) { d, which ->
                prefs.setQuickActionSlot(slot, actions[which])
                d.dismiss()
                render()
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    // Favorites

    /** Manual or Automatic: the same as the old picker, side effects and all. */
    private fun setFavoritesMode(mode: FavoritesMode) {
        if (mode == prefs.favoritesMode) return
        prefs.favoritesMode = mode
        if (mode == FavoritesMode.AUTOMATIC) {
            if (app.autoFavorites.hasAccess()) app.autoFavorites.refresh() else askUsageAccess()
        }
        renderFavorites()
    }

    private fun askUsageAccess(message: Int = R.string.usage_access_prompt) {
        AlertDialog.Builder(this)
            .setTitle(R.string.usage_access_prompt_title)
            .setMessage(message)
            .setPositiveButton(R.string.usage_access_open) { _, _ -> Permissions.openUsageAccessSettings(this) }
            .setNegativeButton(R.string.not_now, null)
            .show()
    }

    private fun renderFavorites() {
        val g = favoritesGroup
        g.clear()
        val automatic = prefs.favoritesMode == FavoritesMode.AUTOMATIC
        g.note(getString(if (prefs.autoFavoritesActive) R.string.settings_favorites_help_auto else R.string.settings_favorites_help))
        val modes = FavoritesMode.entries
        fun modeLabel(m: FavoritesMode) = getString(if (m == FavoritesMode.AUTOMATIC) R.string.favorites_mode_automatic else R.string.favorites_mode_manual)
        g.segmented(
            getString(R.string.settings_favorites_mode),
            getString(if (automatic) R.string.favorites_mode_automatic_desc else R.string.favorites_mode_manual_desc),
            modes.map(::modeLabel), modes.indexOf(prefs.favoritesMode), "favourites favorites apps",
        ) { i -> setFavoritesMode(modes[i]) }
        // The predicted slot is Manual mode's: hidden in Automatic, where all six come from usage.
        if (!automatic) {
            g.toggle(getString(R.string.settings_predicted_slot), getString(R.string.settings_predicted_slot_desc), prefs.predictedSlot, "prediction suggested") { on ->
                if (on == prefs.predictedSlot) return@toggle
                prefs.predictedSlot = on
                if (on) {
                    if (app.autoFavorites.hasAccess()) app.autoFavorites.refreshPrediction() else askUsageAccess(R.string.usage_access_prompt_predicted)
                }
            }
        }
        val needsUsage = automatic || prefs.predictedSlotActive
        if (needsUsage && !app.autoFavorites.hasAccess()) {
            g.nav(getString(R.string.usage_access_needed), getString(R.string.usage_access_needed_desc), "usage access") { Permissions.openUsageAccessSettings(this) }
        }

        if (prefs.autoFavoritesActive) {
            // Read-only: the six the home screen shows (installed only), best first.
            prefs.favorites.mapNotNull(app.apps::find).take(Prefs.MAX_FAVORITES).forEach { entry ->
                listRow(favoriteRow(entry.key))
            }
            page.apply()
            return
        }
        val keys = prefs.manualFavorites
        keys.forEachIndexed { index, key ->
            val row = favoriteRow(key)
            val label = row.getChildAt(1) as TextView
            row.addView(button(R.drawable.ic_arrow_up, R.string.move_up, label, enabled = index > 0) {
                prefs.moveFavorite(key, -1)
            })
            row.addView(button(R.drawable.ic_arrow_down, R.string.move_down, label, enabled = index < keys.lastIndex) {
                prefs.moveFavorite(key, +1)
            })
            row.addView(button(R.drawable.ic_close, R.string.remove, label, enabled = true) {
                prefs.removeFavorite(key)
            })
            listRow(row)
        }
        // A free slot for each favorite missing, each with "+". With the predicted 6th slot on,
        // slot 6 is the prediction's (a manual pick can't go there), so five are offered.
        val capacity = io.github.iamth3doctor.searchlight.apps.FavoriteSlots.capacity(prefs.predictedSlotActive)
        repeat((capacity - keys.size).coerceAtLeast(0)) { listRow(emptySlotRow()) }
        page.apply()
    }

    private fun listRow(content: LinearLayout) {
        val label = (content.getChildAt(1) as? TextView)?.text?.toString().orEmpty()
        favoritesGroup.custom(content, "favourite favorite $label").view.setPadding(kit.dp(16f), kit.dp(4f), kit.dp(8f), kit.dp(4f))
    }

    /** "Empty slot" with a "+": tap either to pick an app for the first free slot. */
    private fun emptySlotRow(): LinearLayout {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = kit.dp(56f)
            tag = FAVORITE_EMPTY_SLOT_TAG
        }
        val dim = s.onSurfaceVariant
        row.addView(View(this).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setStroke(px(R.dimen.stroke_hairline), dim, pxF(R.dimen.stroke_dash), pxF(R.dimen.stroke_dash))
            }
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            layoutParams = LinearLayout.LayoutParams(px(R.dimen.size_avatar), px(R.dimen.size_avatar))
        })
        val label = kit.text(Font.BODY_LARGE, dim, getString(R.string.settings_empty_slot)).apply {
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = kit.dp(16f) }
        }
        row.addView(label)
        val add = button(R.drawable.ic_add, R.string.settings_add_favorite, label, enabled = true) { pickFavorite() }
        add.imageTintList = android.content.res.ColorStateList.valueOf(s.primary)
        row.addView(add)
        row.background = kit.ripple(null)
        row.setOnClickListener { pickFavorite() }
        return row
    }

    /** The installed apps that aren't favorites yet; the pick fills the first empty slot. */
    private fun pickFavorite() {
        val collator = java.text.Collator.getInstance()
        val taken = prefs.manualFavorites.toSet()
        val apps = app.apps.apps.filter { !it.isSelf && it.key !in taken }.distinctBy { it.key }
            .sortedWith { a, b -> collator.compare(a.label, b.label) }
        favoritePicker = AlertDialog.Builder(this)
            .setTitle(R.string.settings_add_favorite)
            .wrappingItems(apps.map { it.label }) { d, which ->
                d.dismiss()
                prefs.addFavorite(apps[which].key) // the listener re-renders the list
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    /** The app picker last opened from an empty slot (tests). */
    internal var favoritePicker: AlertDialog? = null

    /** Icon + label; the manual list adds its reorder/remove buttons after. */
    private fun favoriteRow(key: String): LinearLayout {
        val entry = app.apps.find(key)
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = kit.dp(56f)
        }
        val label = kit.text(Font.BODY_LARGE, s.onSurface, entry?.label ?: key.substringAfter('/').substringBefore('/')).apply {
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = kit.dp(16f) }
        }
        val icon = ImageView(this).apply {
            layoutParams = LinearLayout.LayoutParams(px(R.dimen.size_avatar), px(R.dimen.size_avatar))
            if (entry != null) setImageBitmap(app.apps.icon(entry) { setImageBitmap(it) })
        }
        row.addView(icon)
        row.addView(label)
        return row
    }

    private fun button(icon: Int, desc: Int, tintFrom: TextView, enabled: Boolean, onClick: () -> Unit) =
        ImageButton(this).apply {
            setImageResource(icon)
            contentDescription = getString(desc)
            imageTintList = tintFrom.textColors
            background = kit.ripple(null, GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(0xFFFFFFFF.toInt()) })
            isEnabled = enabled
            alpha = if (enabled) 1f else 0.3f
            layoutParams = LinearLayout.LayoutParams(kit.dp(48f), kit.dp(48f))
            setOnClickListener { onClick() }
        }

    // Focus mode: allowed and restricted apps

    private fun renderFocus() {
        val g = focusGroup
        g.clear()
        g.toggle(getString(R.string.settings_focus), null, prefs.focusMode, "focus distraction") { checked ->
            prefs.focusMode = checked
            // Focus clears the glass, leaving it restores it: show (and draw) where it is now.
            glassSlider.progress = prefs.glassLevel
            showGlassLevel(prefs.glassLevel)
            FrostedDrawable.setGlassLevel(prefs.glassLevel)
        }
        g.note(getString(R.string.settings_focus_help), "focus")
        val names = prefs.focusAllowlist.mapNotNull { app.apps.findByPackage(it)?.label }.sorted()
        g.nav(getString(R.string.focus_allowed_apps), if (names.isEmpty()) getString(R.string.focus_allowed_none) else names.joinToString(", "), "focus") { pickFocusApps() }
        val choices = FocusRules.Restriction.entries
        val current = prefs.focusRestriction
        fun label(r: FocusRules.Restriction) = getString(if (r == FocusRules.Restriction.BLOCKED) R.string.focus_restricted_blocked else R.string.focus_restricted_hidden)
        g.segmented(
            getString(R.string.focus_restricted_apps),
            getString(if (current == FocusRules.Restriction.BLOCKED) R.string.focus_restricted_blocked_desc else R.string.focus_restricted_hidden_desc),
            choices.map(::label), choices.indexOf(current), "focus",
        ) { i ->
            prefs.focusRestriction = choices[i] // applies at once, mid-focus too
            renderFocus()
        }
        page.apply()
    }

    /** Which apps stay available in Focus: every app, ticked if allowed. Applies at once (mid-focus too). */
    private fun pickFocusApps() {
        val collator = java.text.Collator.getInstance()
        val apps = app.apps.apps.filter { !it.isSelf }.distinctBy { it.packageName }.sortedWith { a, b -> collator.compare(a.label, b.label) }
        val checked = BooleanArray(apps.size) { apps[it].packageName in prefs.focusAllowlist }
        focusAppsDialog = AlertDialog.Builder(this)
            .setTitle(R.string.focus_allowed_apps)
            .setMultiChoiceItems(apps.map { it.label }.toTypedArray(), checked) { _, i, on -> checked[i] = on }
            .setPositiveButton(android.R.string.ok) { _, _ ->
                prefs.focusAllowlist = apps.filterIndexed { i, _ -> checked[i] }.map { it.packageName }.toSet()
                renderFocus()
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    /** The open allowlist dialog (device tests). */
    internal var focusAppsDialog: AlertDialog? = null

    // ------------------------------------------------------------------ 3. Search

    private fun buildSearch() {
        val sec = page.section("search", getString(R.string.settings_sec_search), R.drawable.ic_search)
        val web = sec.group(getString(R.string.settings_group_web))
        webEngineRow = web.nav(getString(R.string.settings_web_engine), null, "google duckduckgo bing provider engine web") { pickWebEngine() }
        customEngineRow = web.custom(customEngineForm(), "custom engine url").apply { shown = false }

        val access = sec.group(getString(R.string.settings_group_search_access))
        searchAccessRow = access.nav(getString(R.string.settings_search_access), null, "permissions contacts calendar messages files photos music apps") {
            permissionsGroup.rows.firstOrNull()?.let { page.jumpTo(it) }
        }.apply { summaryView.maxLines = 3 }

        filesGroup = sec.group(getString(R.string.settings_group_files))
    }

    /** Custom engine: its name and URL in outlined fields, with errors under each, and Save. */
    private fun customEngineForm(): View {
        fun error() = kit.text(Font.BODY_MEDIUM, s.error).apply { visibility = View.GONE; setPadding(kit.dp(16f), kit.dp(4f), kit.dp(16f), 0) }
        customEngineName = kit.outlined(EditText(this)).apply {
            hint = getString(R.string.custom_engine_name_hint)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_WORDS
            setAutofillHints(View.AUTOFILL_HINT_NAME)
        }
        customEngineNameError = error()
        customEngineUrl = kit.outlined(EditText(this)).apply {
            hint = getString(R.string.custom_engine_url_hint)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
            importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO
        }
        customEngineUrlError = error()
        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(customEngineName)
            addView(customEngineNameError)
            addView(customEngineUrl, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = kit.dp(12f) })
            addView(customEngineUrlError)
            addView(kit.button(getString(R.string.custom_engine_save)) { saveCustomEngine() },
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { gravity = Gravity.END; topMargin = kit.dp(8f) })
        }
    }

    /**
     * The engine list: the presets, then Custom (with its saved name). A preset is picked at
     * once; Custom opens its two fields, filled with what was saved (and is picked at once if
     * there is a saved one). Nothing touches the network: the URL only opens on a search.
     */
    private fun pickWebEngine() {
        val engines = WebEngine.entries
        val labels = engines.map {
            if (it != WebEngine.CUSTOM) it.label
            else if (prefs.hasCustomEngine) getString(R.string.custom_engine_named, prefs.customEngineName) else getString(R.string.custom_engine)
        }
        engineDialog = AlertDialog.Builder(this)
            .setTitle(R.string.settings_web_engine)
            .wrappingSingleChoice(labels, engines.indexOf(prefs.webEngine)) { d, which ->
                val e = engines[which]
                if (e == WebEngine.CUSTOM) {
                    if (prefs.hasCustomEngine) prefs.webEngine = WebEngine.CUSTOM
                    showCustomEngineForm()
                } else {
                    prefs.webEngine = e // the saved custom engine stays, for switching back
                    customEngineRow.shown = false
                }
                render()
                d.dismiss()
            }
            .show()
    }

    /** The open engine list (device tests). */
    internal var engineDialog: AlertDialog? = null

    private fun showCustomEngineForm() {
        customEngineName.setText(prefs.customEngineName)
        customEngineUrl.setText(prefs.customEngineUrl)
        customEngineNameError.visibility = View.GONE
        customEngineUrlError.visibility = View.GONE
        customEngineRow.shown = true
    }

    /** Checked first: a wrong field gets its error underneath and nothing is saved. */
    private fun saveCustomEngine() {
        val name = customEngineName.text.toString()
        val url = customEngineUrl.text.toString()
        val problem = WebSearchUrl.check(name, url)
        customEngineNameError.visibility = if (problem == WebSearchUrl.Problem.NAME_MISSING) View.VISIBLE else View.GONE
        customEngineNameError.setText(R.string.custom_engine_error_name)
        val urlError = when (WebSearchUrl.checkUrl(url)) {
            WebSearchUrl.Problem.NOT_HTTPS -> R.string.custom_engine_error_https
            WebSearchUrl.Problem.NO_PLACEHOLDER -> R.string.custom_engine_error_none
            WebSearchUrl.Problem.MANY_PLACEHOLDERS -> R.string.custom_engine_error_many
            else -> null
        }
        customEngineUrlError.visibility = if (urlError != null) View.VISIBLE else View.GONE
        urlError?.let { customEngineUrlError.setText(it) }
        if (problem != null || urlError != null) return
        prefs.saveCustomEngine(name, url)
        customEngineRow.shown = false
        render()
    }

    /** Granted folders (with what's in them, and a Remove), "Grant folder access", and Rebuild. */
    private fun renderFileFolders() {
        val files = app.files
        val nf = NumberFormat.getIntegerInstance()
        val g = filesGroup
        g.clear()
        val read = files.trees.associateBy { it.uri }
        for (uri in files.grantedTrees()) {
            val tree = read[uri]
            val row = page.Row(
                tree?.label ?: getString(R.string.file_folders_loading),
                when {
                    tree == null -> null
                    tree.error != null -> getString(R.string.file_folder_row_error, tree.label, tree.error)
                    else -> getString(R.string.file_folder_row, tree.label, nf.format(tree.index.entries.size))
                },
                "folder file search",
            )
            row.leading(kit.icon(R.drawable.ic_folder, s.onSurfaceVariant))
            row.trailing(kit.button(getString(R.string.file_folder_remove), SettingsKit.ButtonStyle.TEXT) { files.removeTree(uri) })
            g.add(row)
        }
        g.nav(getString(R.string.file_grant_folder), null, "folder file search access documents") {
            io.github.iamth3doctor.searchlight.files.FileAccessFlow.pickFolder(this)
        }.apply { leading(kit.icon(R.drawable.ic_add, s.onSurfaceVariant)) }
        val scanning = files.scanning
        g.nav(getString(R.string.index_rebuild), null, "index rescan file search", chevron = false) { app.files.rescan() }.apply {
            leading(kit.icon(R.drawable.ic_refresh, s.onSurfaceVariant))
            shown = files.hasSomeAccess()
            enabled = scanning == null
        }
        page.apply()
    }

    // ------------------------------------------------------------------ 4. Dynamic Island

    private fun buildIsland() {
        val sec = page.section("island", getString(R.string.settings_sec_island), R.drawable.ic_island)
        home.island(sec.group())
    }

    // ------------------------------------------------------------------ 5. Gestures & input

    private fun buildGestures() {
        val sec = page.section("gestures", getString(R.string.settings_sec_gestures), R.drawable.ic_gesture_hand)
        val input = sec.group(getString(R.string.settings_group_input))
        input.toggle(getString(R.string.settings_auto_keyboard), null, prefs.autoOpenKeyboard, "keyboard search ime") { prefs.autoOpenKeyboard = it }
        gesturesGroup = sec.group(getString(R.string.settings_section_gestures))
    }

    private fun renderGestures() {
        val g = gesturesGroup
        g.clear()
        g.note(getString(R.string.settings_gestures_help))
        val accessibility = GestureService.isEnabled(this)
        for (hg in HomeGesture.entries) {
            val action = prefs.gestureAction(hg)
            val appPackage = prefs.gestureApp(hg)
            val target = appPackage?.let(app.apps::findByPackage)
            val summary = when {
                action != GestureAction.LAUNCH_APP -> getString(action.label)
                target != null -> getString(R.string.gesture_launch_named, target.label)
                else -> getString(action.label)
            }
            val problem = when {
                action.needsAccessibility && !accessibility -> R.string.gesture_needs_access
                action == GestureAction.LAUNCH_APP && target == null -> R.string.gesture_app_missing
                else -> 0
            }
            val row = g.nav(getString(hg.title), summary, "gesture swipe tap") { pickGestureAction(hg) }
            if (problem != 0) {
                row.below(LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    addView(kit.text(Font.LABEL_LARGE, s.error, getString(problem)), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                    if (problem == R.string.gesture_needs_access) {
                        addView(kit.button(getString(R.string.gesture_open_accessibility), SettingsKit.ButtonStyle.TONAL) { Permissions.openAccessibilitySettings(this@SettingsActivity) })
                    }
                })
            }
        }
        page.apply()
    }

    private fun pickGestureAction(g: HomeGesture) {
        val actions = GestureAction.entries
        AlertDialog.Builder(this)
            .setTitle(g.title)
            .wrappingSingleChoice(actions.map { getString(it.label) }, actions.indexOf(prefs.gestureAction(g))) { d, which ->
                d.dismiss()
                val action = actions[which]
                if (action == GestureAction.LAUNCH_APP) {
                    pickGestureApp(g)
                } else {
                    prefs.setGesture(g, action)
                    renderGestures()
                }
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    /** Launch App: every app, A–Z; the gesture keeps the package so it survives app updates. */
    private fun pickGestureApp(g: HomeGesture) {
        val apps = app.apps.apps.filter { !it.isSelf }.distinctBy { it.packageName }
        val current = prefs.gestureApp(g)
        AlertDialog.Builder(this)
            .setTitle(R.string.gesture_pick_app)
            .wrappingSingleChoice(apps.map { it.label }, apps.indexOfFirst { it.packageName == current }) { d, which ->
                d.dismiss()
                prefs.setGesture(g, GestureAction.LAUNCH_APP, apps[which].packageName)
                renderGestures()
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    // ------------------------------------------------------------------ 6. Advanced & diagnostics

    private fun buildAdvanced() {
        val sec = page.section("advanced", getString(R.string.settings_sec_advanced), R.drawable.ic_shield)
        permissionsGroup = sec.group(getString(R.string.settings_section_permissions))
        indexGroup = sec.group(getString(R.string.settings_group_index))
        home.diagnostics(sec.group(getString(R.string.settings_group_island_diag)))
    }

    /**
     * One row per thing Searchlight can be allowed to do. The switch always shows the real
     * state; tapping it starts the grant flow (or opens Android's page to revoke it).
     */
    private inner class Perm(
        val title: Int,
        val description: Int,
        val granted: () -> Boolean,
        val runtime: Array<String>? = null,
        val openSpecial: (() -> Unit)? = null,
        val comingLater: Boolean = false,
        val search: Boolean = false,
    )

    private fun permissions(): List<Perm> {
        val t33 = Build.VERSION.SDK_INT >= 33
        return listOf(
            Perm(R.string.perm_contacts, R.string.perm_contacts_desc, app.contacts::hasPermission,
                runtime = arrayOf(Manifest.permission.READ_CONTACTS), search = true),
            Perm(R.string.perm_calendar, R.string.perm_calendar_desc, app.calendar::hasPermission,
                runtime = arrayOf(Manifest.permission.READ_CALENDAR), search = true),
            Perm(R.string.perm_messages, R.string.perm_messages_desc, app.messages::hasPermission,
                runtime = arrayOf(Manifest.permission.READ_SMS), search = true),
            Perm(R.string.perm_music, R.string.perm_music_desc, app.media::hasMusicPermission,
                runtime = arrayOf(if (t33) Manifest.permission.READ_MEDIA_AUDIO else Manifest.permission.READ_EXTERNAL_STORAGE), search = true),
            Perm(R.string.perm_photos, R.string.perm_photos_desc, app.media::hasPhotosPermission,
                runtime = if (t33) arrayOf(Manifest.permission.READ_MEDIA_IMAGES, Manifest.permission.READ_MEDIA_VIDEO)
                else arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE), search = true),
            Perm(R.string.perm_files, R.string.perm_files_desc, app.files::hasPermission,
                runtime = if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE) else null,
                openSpecial = { Permissions.openAllFilesSettings(this) }, search = true),
            Perm(R.string.perm_location, R.string.perm_location_desc, app.weather::hasLocationPermission,
                runtime = arrayOf(Manifest.permission.ACCESS_COARSE_LOCATION)),
            Perm(R.string.perm_media_controls, R.string.perm_media_controls_desc, { Permissions.hasMediaAccess(this) },
                openSpecial = { Permissions.openNotificationListenerSettings(this) }),
            Perm(R.string.perm_dnd, R.string.perm_dnd_desc, { Permissions.hasDndAccess(this) },
                openSpecial = { Permissions.openDndAccessSettings(this) }),
            Perm(R.string.perm_brightness, R.string.perm_brightness_desc, { Permissions.hasWriteSettings(this) },
                openSpecial = { Permissions.openWriteSettings(this) }),
            Perm(R.string.perm_accessibility, R.string.perm_accessibility_desc, { GestureService.isEnabled(this) },
                openSpecial = { Permissions.openAccessibilitySettings(this) }),
        )
    }

    private fun renderPermissions() {
        val g = permissionsGroup
        g.clear()
        g.note(getString(R.string.settings_permissions_help), "privacy access")
        val all = permissions()
        for (p in all) {
            val granted = p.granted()
            val row = page.Row(getString(p.title), getString(if (granted && !p.comingLater) R.string.perm_granted_tap_to_change else p.description), "permission access")
            val sw = kit.switch(granted)
            row.switch = sw
            row.trailing(sw)
            row.clickable {
                sw.isChecked = p.granted() // the switch mirrors reality, not the tap
                request(p)
            }
            row.asSwitch()
            row.summaryView.maxLines = 3
            g.add(row)
            if (p.comingLater) row.enabled = false
        }
        // Search's own line: what it can read, at a glance (tap: to these switches).
        searchAccessRow.summary = all.filter { it.search }.joinToString(" · ") {
            getString(if (it.granted()) R.string.settings_access_on else R.string.settings_access_off, getString(it.title))
        }
        page.apply()
    }

    private fun request(p: Perm) {
        val runtime = p.runtime
        when {
            p.openSpecial != null && runtime == null -> p.openSpecial.invoke()
            runtime == null -> Unit
            p.granted() -> Permissions.openAppDetails(this) // apps can't revoke their own permissions
            runtime.any { prefs.wasAsked(it) } && runtime.none { shouldShowRequestPermissionRationale(it) } ->
                // Denied before: Android won't show the prompt again, so go to the app's page.
                Permissions.openAppDetails(this)
            else -> {
                prefs.markAsked(runtime)
                requestPermissions(runtime, REQUEST_RUNTIME)
            }
        }
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        if (!io.github.iamth3doctor.searchlight.files.FileAccessFlow.onActivityResult(this, requestCode, resultCode, data)) {
            super.onActivityResult(requestCode, resultCode, data)
        }
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (home.onRequestPermissionsResult(requestCode)) return
        app.startSources()
        render()
    }

    /** The file index: how many files and when (with All Files Access), then what search sees. */
    private fun renderIndexStatus() {
        val files = app.files
        val nf = NumberFormat.getIntegerInstance()
        val scanning = files.scanning
        val index = files.index
        val g = indexGroup
        g.clear()
        if (files.hasPermission()) {
            val status = when {
                scanning != null -> getString(R.string.index_status_scanning, nf.format(scanning))
                index.builtAt == 0L -> getString(R.string.index_status_none)
                else -> getString(
                    R.string.index_status_done,
                    nf.format(index.entries.size),
                    DateUtils.getRelativeTimeSpanString(index.builtAt, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS),
                )
            }
            g.add(page.Row(getString(R.string.settings_index_status), status, "index files count"))
        }
        g.add(page.Row(getString(R.string.settings_file_diag), fileDiagnostics(), "file search diagnostics excluded folders indexed count last query results").apply {
            summaryView.maxLines = Int.MAX_VALUE
            summaryView.setTextIsSelectable(true)
        })
        renderFileFolders()
        page.apply()
    }

    /** What file search can see, left out and found: the lines to read when it finds nothing. */
    private fun fileDiagnostics(): String {
        val files = app.files
        val nf = NumberFormat.getIntegerInstance()
        fun yn(b: Boolean) = getString(if (b) R.string.file_diag_yes else R.string.file_diag_no)
        val full = files.hasPermission()
        val media = files.hasMediaAccess()
        val trees = files.trees
        val lines = ArrayList<String>()
        val photos = if (Build.VERSION.SDK_INT >= 33) checkSelfPermission(Manifest.permission.READ_MEDIA_IMAGES) == android.content.pm.PackageManager.PERMISSION_GRANTED
        else checkSelfPermission(Manifest.permission.READ_EXTERNAL_STORAGE) == android.content.pm.PackageManager.PERMISSION_GRANTED
        val music = if (Build.VERSION.SDK_INT >= 33) checkSelfPermission(Manifest.permission.READ_MEDIA_AUDIO) == android.content.pm.PackageManager.PERMISSION_GRANTED
        else photos
        lines += getString(R.string.file_diag_permissions, yn(photos), yn(music), nf.format(files.grantedTrees().size), yn(full))
        val volumes = files.storeVolumes
        lines += if (volumes.isEmpty()) getString(R.string.file_diag_volumes_none)
        else getString(R.string.file_diag_volumes, volumes.entries.joinToString(" · ") { (v, n) -> "$v ${nf.format(n)}" })
        val inStore = files.store.entries.size
        val inTrees = trees.sumOf { it.index.entries.size }
        val inWalk = files.index.entries.size
        lines += getString(R.string.file_diag_total, nf.format(inStore + inTrees + inWalk), nf.format(inStore), nf.format(inTrees), nf.format(inWalk))
        val excluded = IntArray(io.github.iamth3doctor.searchlight.files.FileJunk.Rule.entries.size)
        for (ix in files.sources()) ix.excluded.forEachIndexed { i, n -> if (i < excluded.size) excluded[i] += n }
        val ruleNames = listOf(R.string.file_rule_thumbnails, R.string.file_rule_cache, R.string.file_rule_trash, R.string.file_rule_app_private, R.string.file_rule_markers)
        lines += getString(R.string.file_diag_excluded, nf.format(excluded.sum()),
            ruleNames.mapIndexed { i, res -> getString(res, nf.format(excluded.getOrElse(i) { 0 })) }.joinToString(" · "))
        val last = files.lastResultCount
        lines += if (last < 0) getString(R.string.file_diag_last_none) else getString(R.string.file_diag_last, files.lastQuery, nf.format(last))
        files.storeError?.let { lines += getString(R.string.file_diag_error, it) }
        val skipped = ArrayList<String>()
        if (!full) {
            skipped += getString(R.string.file_diag_skip_documents)
            skipped += getString(R.string.file_diag_skip_roots)
            skipped += getString(R.string.file_diag_skip_hidden)
            if (!media) skipped += getString(R.string.file_diag_skip_media)
        }
        skipped += getString(R.string.file_diag_skip_private)
        trees.filter { it.error != null }.forEach { skipped += "• " + getString(R.string.file_folder_row_error, it.label, it.error) }
        lines += getString(R.string.file_diag_skipped)
        lines += skipped
        return lines.joinToString("\n")
    }

    // ------------------------------------------------------------------ 7. About

    private fun buildAbout() {
        val sec = page.section("about", getString(R.string.settings_section_about), R.drawable.ic_info)
        val g = sec.group()
        g.add(page.Row(getString(R.string.settings_version), BuildConfig.VERSION_NAME, "version about"))
        g.add(page.Row(getString(R.string.settings_build), BuildConfig.VERSION_CODE.toString(), "build number apk about"))
        g.note(getString(R.string.settings_about_privacy), "privacy about")
    }

    // ------------------------------------------------------------------ everything, from prefs

    private fun render() {
        defaultRow.summary = getString(if (isDefaultHome()) R.string.settings_is_default else R.string.settings_set_default)
        greetingRow.summary = prefs.greeting.ifEmpty { getString(R.string.settings_greeting_auto) }
        webEngineRow.summary = prefs.webTarget.label
        iconPackRow.summary = app.iconPacks.selected
            ?.let { pkg -> runCatching { packageManager.getApplicationLabel(packageManager.getApplicationInfo(pkg, 0)) }.getOrNull() }
            ?: getString(R.string.icon_pack_system)
        renderIconTheme()

        renderTileSettings()
        renderFocus()
        renderGestures()
        renderPermissions()
        renderIndexStatus()
        renderFavorites()
        home.refresh()
    }

    private companion object {
        const val REQUEST_HOME_ROLE = 1
        const val REQUEST_RUNTIME = 2
    }
}
