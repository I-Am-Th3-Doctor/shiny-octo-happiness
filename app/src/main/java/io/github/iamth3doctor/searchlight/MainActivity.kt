package io.github.iamth3doctor.searchlight

import android.accessibilityservice.AccessibilityService
import android.app.Activity
import android.app.WallpaperManager
import android.appwidget.AppWidgetManager
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Outline
import android.os.Bundle
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.widget.TextView
import android.view.ViewOutlineProvider
import android.view.inputmethod.EditorInfo
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.PopupMenu
import android.widget.Toast
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isInvisible
import androidx.core.view.isVisible
import androidx.core.widget.doAfterTextChanged
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import androidx.viewpager2.widget.ViewPager2
import io.github.iamth3doctor.searchlight.apps.AppEntry
import io.github.iamth3doctor.searchlight.apps.FavoriteSlots
import io.github.iamth3doctor.searchlight.ui.Permissions
import io.github.iamth3doctor.searchlight.focus.PausedActivity
import io.github.iamth3doctor.searchlight.focus.FocusRules
import io.github.iamth3doctor.searchlight.ui.TwoFingerTap
import io.github.iamth3doctor.searchlight.apps.Badges
import io.github.iamth3doctor.searchlight.cards.BatteryCard
import io.github.iamth3doctor.searchlight.cards.CalendarCard
import io.github.iamth3doctor.searchlight.cards.CardType
import io.github.iamth3doctor.searchlight.cards.CardsAdapter
import io.github.iamth3doctor.searchlight.cards.HomeCard
import io.github.iamth3doctor.searchlight.cards.MusicCard
import io.github.iamth3doctor.searchlight.island.IslandController
import io.github.iamth3doctor.searchlight.cards.NextUpCard
import io.github.iamth3doctor.searchlight.cards.QuickActionsCard
import io.github.iamth3doctor.searchlight.cards.WeatherCard
import io.github.iamth3doctor.searchlight.databinding.ActivityMainBinding
import io.github.iamth3doctor.searchlight.search.ResultLayout
import io.github.iamth3doctor.searchlight.search.SearchEngine
import io.github.iamth3doctor.searchlight.search.SearchResult
import io.github.iamth3doctor.searchlight.ui.Actions
import io.github.iamth3doctor.searchlight.files.FileAccessFlow
import io.github.iamth3doctor.searchlight.search.FileMatches
import io.github.iamth3doctor.searchlight.ui.AppTableAdapter
import io.github.iamth3doctor.searchlight.ui.AppMenu
import io.github.iamth3doctor.searchlight.ui.AppMenuRows
import io.github.iamth3doctor.searchlight.ui.FavoritesPopup
import io.github.iamth3doctor.searchlight.ui.FavoritesRail
import io.github.iamth3doctor.searchlight.ui.FrostedDrawable
import io.github.iamth3doctor.searchlight.ui.GlassTint
import io.github.iamth3doctor.searchlight.ui.Posture
import io.github.iamth3doctor.searchlight.ui.ResultsAdapter
import io.github.iamth3doctor.searchlight.ui.SearchSwitch
import io.github.iamth3doctor.searchlight.ui.Swipe
import io.github.iamth3doctor.searchlight.ui.SwipeTracker
import io.github.iamth3doctor.searchlight.gestures.GestureAction
import io.github.iamth3doctor.searchlight.gestures.GestureService
import io.github.iamth3doctor.searchlight.gestures.HomeGesture
import io.github.iamth3doctor.searchlight.ui.WallpaperBlur
import io.github.iamth3doctor.searchlight.ui.color
import io.github.iamth3doctor.searchlight.ui.px
import io.github.iamth3doctor.searchlight.ui.pxF
import io.github.iamth3doctor.searchlight.ui.setOnHoldListener
import io.github.iamth3doctor.searchlight.widgets.WidgetController
import java.text.Collator
import java.util.Calendar
import kotlin.math.abs
import kotlin.math.max

/**
 * The home screen: wallpaper and one frosted home card (tiles with page dots + the search row).
 * No dock. Typing folds the tiles away; results appear above the card: a grid of every matching
 * app, then contacts / files / actions as rows under section headers. The list scrolls only
 * when it's taller than the space above the card.
 */
class MainActivity : Activity(), ResultsAdapter.Callbacks {

    private lateinit var binding: ActivityMainBinding
    private lateinit var engine: SearchEngine
    private lateinit var adapter: ResultsAdapter
    internal lateinit var favoritesPopup: FavoritesPopup // internal: the device tests long-press its cells
    private lateinit var widgets: WidgetController
    /** The Calendar widget's add / details / edit / delete (tests reach it too). */
    internal lateinit var calendarActions: io.github.iamth3doctor.searchlight.widgets.CalendarEventActions

    /** Tests: the home grid's widgets. */
    internal val widgetController: WidgetController get() = widgets
    private lateinit var appTable: AppTableAdapter

    private val app get() = searchlight
    private val prefs get() = app.prefs

    private var openMenu: PopupMenu? = null
    internal val appMenu by lazy { AppMenu(this) } // internal: the device tests tap its rows
    private var launchedSomething = false

    /** Results for the current query: [local] is instant, [slowResults] arrives a moment later. */
    private var local: List<SearchResult> = emptyList()
    private var slowResults: List<SearchResult> = emptyList()
    /** Every file matching the query (or the recent files, with nothing typed); the Files section pages through them. */
    private var fileMatches: FileMatches = FileMatches.NONE
    /** How many of [fileMatches] the Files section shows; "Show more" adds a page. */
    private var fileShown = FILE_PAGE
    /** The recent files are showing (search open, nothing typed). */
    private var showingRecent = false

    private var cards: List<HomeCard> = emptyList()
    private var posture = Posture.FOLDED
    private lateinit var rail: FavoritesRail
    private lateinit var allApps: AppTableAdapter
    /** Unfolded the search row is hidden until the rail's magnifier (or Home + auto-keyboard) asks for it. */
    private var searchOpen = false
    private val favoritesChanged: () -> Unit = {
        rail.render()
        favoritesPopup.rerenderIfShowing() // e.g. a fresh automatic ranking landed while it's open
    }
    private var cardsStarted = false
    /** Home's island: calls, alarms, timers, media, navigation, charging and more, at the top (see [IslandController]). */
    private lateinit var island: IslandController
    private val musicDocked get() = ::island.isInitialized && island.docked

    private val sourcesChanged: () -> Unit = {
        refreshResults()
        if (posture == Posture.UNFOLDED) rail.render()
        if (binding.appTable.isVisible) appTable.submit(sortedApps())
        if (binding.allApps.isVisible) allApps.submit(sortedApps()) // e.g. a new icon pack
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        engine = SearchEngine(prefs, app.apps, app.contacts, app.currency, object : SearchEngine.Format {
            override fun unitDetail(query: String) = getString(R.string.convert_unit_detail, query)
            override fun currencyDetail(rate: String, from: String, to: String, date: String) =
                getString(R.string.convert_currency_detail, from, rate, to, date)
            override fun currencyPending(query: String) = getString(R.string.convert_currency_pending, query)
        })
        app.currency.onUpdated = { if (query().isNotBlank()) refreshResults() } // fresh rates: re-answer
        adapter = ResultsAdapter(app.apps, app.contacts, app.thumbnails, this)
        favoritesPopup = FavoritesPopup(this, app.apps, prefs, ::launchApp, ::showAppMenu)
        widgets = WidgetController(
            this, binding.widgetGrid, prefs, { editing ->
                binding.editBar.isVisible = editing
                if (::island.isInitialized) island.setEditing(editing) // the edit pill takes its lane
            }, app.calendarEvents,
            decorate = { shadeTexts(it, GlassTint.textShadow(FrostedDrawable.glassLevel)) },
        )
        savedInstanceState?.getInt(KEY_PENDING_WIDGET)?.let { widgets.pendingId = it }
        island = IslandController(
            this, binding.root,
            music = { cards.firstOrNull { it is MusicCard } as MusicCard? },
            musicInStrip = { tiles().any { it is MusicCard } },
            onDockChanged = ::onMusicDockChanged,
        )
        // While the drawer or search is up the island keeps to a small pill: their content starts below it.
        island.onReserve = { r ->
            binding.appTableList.let { it.setPadding(it.paddingLeft, px(R.dimen.space_m) + r, it.paddingRight, it.paddingBottom) }
            binding.allAppsList.let { it.setPadding(it.paddingLeft, px(R.dimen.space_s) + r, it.paddingRight, it.paddingBottom) }
            binding.resultsStack.let { it.setPadding(it.paddingLeft, r, it.paddingRight, it.paddingBottom) }
        }
        calendarActions = io.github.iamth3doctor.searchlight.widgets.CalendarEventActions(
            this, prefs, io.github.iamth3doctor.searchlight.calendar.CalendarWriter(this),
            refresh = { widgets.refreshCalendars() },
            arrangeWidgets = { binding.widgetGrid.setEditMode(true) },
        )
        widgets.eventActions = calendarActions
        widgets.cleanUpOrphans()

        setupResultsGrid()

        applyInsets()
        setupPager()
        rebuildCardsIfChanged()
        goToIdleCard()
        setupHomeCard()
        setupWidgetPage()
        setupAppTable()
        setupRail()
        setupHomeGestures()
        applyPosture(Posture.of(resources.configuration))

        placeRequestedWidget(intent)
        app.apps.addListener(sourcesChanged)
        prefs.addFavoritesListener(favoritesChanged)
        app.contacts.addListener(sourcesChanged)
        app.files.addListener(sourcesChanged)
        WallpaperManager.getInstance(this).addOnColorsChangedListener(wallpaperChanged, android.os.Handler(mainLooper))
        FrostedDrawable.setGlassLevel(prefs.glassLevel)
        FrostedDrawable.addListener(glassChanged)
        Badges.addListener(badgesChanged)
        prefs.addFocusListener(focusChanged)
        applyFocus()
        for (list in listOf(binding.results, binding.allAppsList)) {
            list.addOnChildAttachStateChangeListener(object : RecyclerView.OnChildAttachStateChangeListener {
                override fun onChildViewAttachedToWindow(view: View) = shadeTexts(view, GlassTint.textShadow(FrostedDrawable.glassLevel))
                override fun onChildViewDetachedFromWindow(view: View) = Unit
            })
        }
        applyGlassShadows()
    }

    override fun onDestroy() {
        app.apps.removeListener(sourcesChanged)
        prefs.removeFavoritesListener(favoritesChanged)
        app.contacts.removeListener(sourcesChanged)
        app.files.removeListener(sourcesChanged)
        WallpaperManager.getInstance(this).removeOnColorsChangedListener(wallpaperChanged)
        FrostedDrawable.removeListener(glassChanged)
        Badges.removeListener(badgesChanged)
        prefs.removeFocusListener(focusChanged)
        super.onDestroy()
    }

    override fun onStart() {
        super.onStart()
        // The main thread's heartbeat while home is in front: a stall of 2s or more is recorded
        // with the stuck thread's stack, there and then (see the Widget Center's "UI log").
        io.github.iamth3doctor.searchlight.diag.UiWatchdog.context = ::watchdogContext
        io.github.iamth3doctor.searchlight.diag.UiWatchdog.start()
        rebuildCardsIfChanged()
        startCards()
        island.start()
        widgets.start()
        searchSwitch.start()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putInt(KEY_PENDING_WIDGET, widgets.pendingId)
    }

    /** Widget picker → bind permission → the widget's configure screen all report back here. */
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        if (FileAccessFlow.onActivityResult(this, requestCode, resultCode, data)) return
        if (!widgets.onActivityResult(requestCode, resultCode, data)) super.onActivityResult(requestCode, resultCode, data)
    }

    /** The Calendar widget's "Allow": granted or not, every Calendar widget shows the new state. */
    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == WidgetController.REQUEST_CALENDAR_PERMISSION) widgets.refreshCalendars()
        if (requestCode == FileAccessFlow.REQUEST_MEDIA) {
            app.startSources()
            refreshResults()
        }
        if (requestCode == REQUEST_CALL_PHONE) {
            val number = pendingCall ?: return
            pendingCall = null
            val granted = grantResults.isNotEmpty() && grantResults[0] == android.content.pm.PackageManager.PERMISSION_GRANTED
            // Allowed: the call they tapped for. Not allowed: the dialer with the number, so they still can.
            opened { if (granted) Actions.call(this, number) else Actions.dial(this, number) }
        }
        if (requestCode == io.github.iamth3doctor.searchlight.widgets.CalendarEventActions.REQUEST_WRITE) {
            widgets.refreshCalendars() // reading may have been granted with it
            calendarActions.onPermissionResult(grantResults.isNotEmpty() && grantResults.all { it == android.content.pm.PackageManager.PERMISSION_GRANTED })
        }
    }

    override fun onResume() {
        super.onResume()
        FrostedDrawable.setGlassLevel(prefs.glassLevel) // the glass setting, as saved: redraws every surface
        applyGlassShadows()
        badgesChanged() // counts may have changed while away
        askBadgeAccessOnce()
        app.focusDnd.sync() // DND access may have been granted while away
        isResumedNow = true
        focusDndPromptIfNeeded()
        // Permissions may have been granted in Settings since last time.
        app.startSources()
        app.weather.refreshIfOlderThan(WEATHER_MAX_AGE_MS)
        applyTripleTap() // the gestures may have changed in Settings
        app.shortcuts.refreshIfAccessChanged() // e.g. just made the default home: shortcuts become readable
        app.autoFavorites.refreshIfStale() // daily, and picks up usage access granted (or revoked) in Settings
        app.autoFavorites.refreshPrediction() // the predicted 6th favorite follows the time of day
        app.wallpapers.syncTheme(io.github.iamth3doctor.searchlight.wallpaper.WallpaperStore.isNight(resources.configuration))
        widgets.refreshCalendars() // events (and calendar access) may have changed while away
        cards.forEach { it.render() } // e.g. °F/°C changed in the Widget Center
        WallpaperBlur.retryIfUnavailable() // photo access may have been granted in Settings
        binding.searchInput.hint = greeting()
        if (prefs.autoOpenKeyboard && !binding.appTable.isVisible) binding.searchInput.post { showKeyboard() }
        // The themed icons come alive: each makes its move as Home opens, then now and then.
        io.github.iamth3doctor.searchlight.iconpack.IconMotion.homeOpened()
        io.github.iamth3doctor.searchlight.iconpack.IconMotion.startPeriodic()
    }

    /** What home was doing, for a stall's record (read on the watchdog's thread: a plain field). */
    private fun watchdogContext(): String = if (::island.isInitialized) island.summary else ""

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        io.github.iamth3doctor.searchlight.diag.UiLog.note("Home window attached")
    }

    override fun onDetachedFromWindow() {
        io.github.iamth3doctor.searchlight.diag.UiLog.note("Home window detached")
        super.onDetachedFromWindow()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        // The IME can only be shown once the window has focus; onResume is sometimes too early.
        if (hasFocus && prefs.autoOpenKeyboard && openMenu == null && !appMenu.isShowing && !binding.appTable.isVisible) showKeyboard()
    }

    override fun onStop() {
        super.onStop()
        io.github.iamth3doctor.searchlight.diag.UiWatchdog.stop()
        island.stop()
        stopCards()
        widgets.stop()
        searchSwitch.stop()
        dismissPopups()
        // Coming back after opening something should start fresh.
        if (launchedSomething) {
            launchedSomething = false
            resetHome()
        }
    }

    /** Pressing Home (from another app, or on the home screen itself) lands here. */
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        placeRequestedWidget(intent)
        if (intent.action == Intent.ACTION_MAIN && intent.hasCategory(Intent.CATEGORY_HOME)) {
            widgets.exitEditMode()
            dismissPopups()
            resetHome()
            if (prefs.autoOpenKeyboard) showKeyboard()
            if (isResumedNow) io.github.iamth3doctor.searchlight.iconpack.IconMotion.homeOpened()
        }
    }

    /** A widget an app pinned ("Add to home screen"), handed over by PinWidgetActivity. */
    private fun placeRequestedWidget(intent: Intent?) {
        val id = intent?.getIntExtra(EXTRA_PLACE_WIDGET, AppWidgetManager.INVALID_APPWIDGET_ID) ?: return
        if (id == AppWidgetManager.INVALID_APPWIDGET_ID) return
        intent.removeExtra(EXTRA_PLACE_WIDGET) // once, not again on recreate
        widgets.placePinned(id)
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        // Fold/unfold: views re-measure themselves; popups are anchored to stale coordinates.
        dismissPopups()
        // Any icon mid-move goes back in place, to move again at its new size.
        io.github.iamth3doctor.searchlight.iconpack.IconMotion.settle()
        measureHomeSwipe()
        applyPosture(Posture.of(newConfig))
    }

    /**
     * Folded: one tile at a time (swipe, dots), 4 app columns, the folded widget layout.
     * Unfolded: every tile side by side, 7 app columns, the unfolded widget layout.
     */
    private fun applyPosture(p: Posture) {
        val changed = p != posture
        posture = p
        widgets.posture = p
        adapter.columns = appColumns()
        (binding.appTableList.layoutManager as? GridLayoutManager)?.spanCount = appColumns()
        if (changed) applyTileMode()
        val unfolded = p == Posture.UNFOLDED
        binding.rail.isVisible = unfolded && !binding.appTable.isVisible
        if (unfolded) rail.render() else closeAllApps(animate = false)
        updateSearchRow()
        layoutColumn()
    }

    /** Folded: always there. Unfolded: once search is asked for (the rail's magnifier), or there's a query. */
    private fun updateSearchRow() {
        binding.searchPill.isVisible = posture == Posture.FOLDED || searchOpen || query().isNotEmpty()
        syncHomeCard()
    }

    /**
     * The card holds the tiles and the search row: with neither showing (unfolded, in Focus,
     * search not asked for yet) it goes too, rather than leave an empty frame.
     */
    private fun syncHomeCard() {
        binding.homeCard.isVisible = binding.cardArea.isVisible || binding.searchPill.isVisible
    }

    /**
     * Unfolded, the home column (card, widgets, results) sits beside the rail: capped at
     * home_max_width and centered in the space left of it. Folded: centered on screen as before.
     */
    private fun layoutColumn() {
        val root = binding.root
        val lp = binding.column.layoutParams as FrameLayout.LayoutParams
        val gravity: Int
        val width: Int
        val left: Int
        if (posture == Posture.UNFOLDED && root.width > 0) {
            val avail = root.width - root.paddingLeft - root.paddingRight - FavoritesRail.reservedWidth(this)
            width = minOf(px(R.dimen.home_max_width), avail)
            gravity = Gravity.START
            left = (avail - width) / 2
        } else {
            width = ViewGroup.LayoutParams.MATCH_PARENT
            gravity = Gravity.CENTER_HORIZONTAL
            left = 0
        }
        if (lp.gravity != gravity || lp.width != width || lp.leftMargin != left) {
            lp.gravity = gravity
            lp.width = width
            lp.leftMargin = left
            binding.column.layoutParams = lp
        }
    }

    private fun appColumns() = if (posture == Posture.UNFOLDED) UNFOLDED_APP_COLUMNS else FOLDED_APP_COLUMNS

    /**
     * Puts the tile views in the pager (folded) or the side-by-side row (unfolded). In Focus,
     * the row holds only the Quick Actions tile showing just its Focus button: the way back out.
     * [restorePage]: the folded page to land on (leaving Focus: where you were), else the idle card.
     */
    private fun applyTileMode(restorePage: Int = -1) {
        val row = binding.tileRow
        row.removeAllViews()
        val focusTile = cards.firstOrNull { it is QuickActionsCard } as QuickActionsCard?
        val focusOnly = prefs.focusMode && focusTile != null
        focusTile?.setFocusOnly(focusOnly)
        val tiles = tiles()
        if (posture == Posture.UNFOLDED || focusOnly) {
            binding.cards.adapter = null // releases the tile views to the row
            for (card in if (focusOnly) listOfNotNull(focusTile) else tiles) {
                row.addView(card.viewFor(row).apply {
                    minimumWidth = if (card.minRowWidth != 0 && !focusOnly) px(card.minRowWidth) else 0
                    setTag(R.id.tile_flexible, card.rowFlexible)
                })
                card.setInRow(true)
            }
            binding.cards.isVisible = false
            binding.dots.isVisible = false
            row.isVisible = true
        } else {
            row.isVisible = false
            tiles.forEach { it.setInRow(false) }
            binding.cards.isVisible = true
            binding.cards.adapter = CardsAdapter(tiles)
            buildDots(tiles.size)
            binding.dots.isVisible = tiles.size > 1
            if (restorePage in tiles.indices) {
                binding.cards.setCurrentItem(restorePage, false)
                updateDots(restorePage)
            } else {
                goToIdleCard()
            }
        }
    }

    @Deprecated("Launcher: Back never leaves home; it clears the search and drops the keyboard.")
    override fun onBackPressed() {
        when {
            binding.allApps.isVisible -> closeAllApps()
            binding.appTable.isVisible -> closeAppTable()
            widgets.editing -> widgets.exitEditMode()
            favoritesPopup.isShowing -> favoritesPopup.dismiss()
            else -> resetHome()
        }
    }

    // ------------------------------------------------------------------ setup

    private fun applyInsets() {
        ViewCompat.setOnApplyWindowInsetsListener(binding.root) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            val ime = insets.getInsets(WindowInsetsCompat.Type.ime())
            v.setPadding(bars.left, bars.top, bars.right, max(bars.bottom, ime.bottom))
            binding.widgetGrid.imeVisible = ime.bottom > 0
            val wasOpen = imeOpen
            imeOpen = ime.bottom > 0
            if (!imeOpen) askedForSearch = false
            islandBusy()
            if (wasOpen != imeOpen && query().isEmpty() && ::adapter.isInitialized) refreshResults()
            if (::island.isInitialized) island.onInsets(insets) // full screen hides it; the cutout places it
            WindowInsetsCompat.CONSUMED
        }
    }

    private fun setupPager() {
        binding.cards.offscreenPageLimit = CardType.entries.size
        binding.cards.registerOnPageChangeCallback(object : ViewPager2.OnPageChangeCallback() {
            override fun onPageSelected(position: Int) = updateDots(position)
        })
    }

    /** Builds the card pages from the Widget Center settings; no-op if nothing changed. */
    private fun rebuildCardsIfChanged() {
        val types = prefs.enabledCards
        if (types == cards.map { it.type }) return
        val wasStarted = cardsStarted
        stopCards()
        cards = types.map { type ->
            when (type) {
                CardType.WEATHER -> WeatherCard(this)
                CardType.CALENDAR -> CalendarCard(this)
                CardType.BATTERY -> BatteryCard(this)
                CardType.MUSIC -> MusicCard(this).also {
                    it.onStartedPlaying = ::onMusicStarted
                    it.onMediaChanged = { if (cardsStarted) island.mediaChanged() } // not the tile stopping
                    it.dragHandler = island
                }
                CardType.QUICK_ACTIONS -> QuickActionsCard(this)
            }
        }
        if (musicDocked && cards.none { it is MusicCard }) island.undock() // Music turned off while in the island
        applyTileMode()
        if (wasStarted) startCards()
        goToIdleCard()
        island.render()
        refreshResults()
    }

    private fun startCards() {
        if (cardsStarted) return
        cardsStarted = true
        cards.forEach { it.onStart() }
        nextUp.onStart() // watches the calendar whether or not it's in the strip
    }

    private fun stopCards() {
        if (!cardsStarted) return
        cardsStarted = false
        cards.forEach { it.onStop() }
        nextUp.onStop()
    }

    // ------------------------------------------------------------------ "Next up"

    /** The event tile: first in the strip while an event is in progress or starts within the hour. */
    private val nextUp: NextUpCard by lazy {
        NextUpCard(this).also {
            it.onActiveChanged = ::onNextUpChanged
        }
    }

    /**
     * The strip as it shows now: the Widget Center's tiles, in order; while "Next up" is active,
     * the event tile first, the Weather tile in Calendar & Date's place, and Calendar & Date out
     * (the event tile stands for it). Without a Calendar & Date tile, Weather stays where it is.
     */
    private fun tiles(): List<HomeCard> {
        // The Music tile dragged into the island is out of the strip until it's put back.
        val cards = if (musicDocked) cards.filterNot { it is MusicCard } else cards
        if (!nextUp.active) return cards
        val weather = cards.firstOrNull { it is WeatherCard }
        val calendar = cards.firstOrNull { it is CalendarCard }
        val rest = cards.mapNotNull {
            when {
                it === calendar -> weather
                it === weather && calendar != null -> null
                else -> it
            }
        }
        return listOf(nextUp) + rest
    }

    /** An event came into the window: it's the front tile. It left: the usual order, the idle tile. */
    private fun onNextUpChanged(active: Boolean) {
        applyTileMode(restorePage = if (active) 0 else -1)
        applyGlassShadows()
    }

    /** One page dot per tile in the strip. */
    private fun buildDots(n: Int) {
        if (binding.dots.childCount == n) return
        binding.dots.removeAllViews()
        val dotSize = px(R.dimen.size_dot)
        val dotGap = px(R.dimen.space_xs)
        repeat(n) {
            binding.dots.addView(View(this).apply {
                setBackgroundResource(R.drawable.bg_dot)
                layoutParams = LinearLayout.LayoutParams(dotSize, dotSize).apply { marginStart = dotGap; marginEnd = dotGap }
            })
        }
    }

    /**
     * The page dots: the current tile's bright. The "Next up" tile's dot is gold and always
     * bright: an event is coming up even when you've swiped to another tile.
     */
    private fun updateDots(position: Int) {
        val gold = android.content.res.ColorStateList.valueOf(getColor(R.color.gold))
        val tiles = tiles()
        for (i in 0 until binding.dots.childCount) {
            val dot = binding.dots.getChildAt(i)
            val event = tiles.getOrNull(i) is NextUpCard
            dot.backgroundTintList = if (event) gold else null
            dot.alpha = if (i == position || event) 1f else 0.35f
            dot.tag = if (event) DOT_EVENT else null
        }
    }

    /** Tests: the "Next up" tile (in the strip or not). */
    internal val nextUpTile: NextUpCard get() = nextUp

    /** Tests: the tiles as the strip shows them now. */
    internal val homeCards: List<HomeCard> get() = tiles()

    /** Idle card from the Widget Center, unless music is playing and should be in front. */
    private fun goToIdleCard() {
        val tiles = tiles()
        val music = tiles.firstOrNull { it is MusicCard } as MusicCard?
        val target = if (prefs.musicAutoFront && music?.isPlaying == true) CardType.MUSIC else prefs.idleCard
        // "Next up" is the front tile while it shows; otherwise the idle tile.
        val index = when {
            nextUp.active && target != CardType.MUSIC -> 0
            else -> tiles.indexOfFirst { it.type == target && it !is NextUpCard }.coerceAtLeast(0)
        }
        if (tiles.isNotEmpty()) binding.cards.setCurrentItem(index, false)
        updateDots(index)
    }

    /** The Music tile went into the island (out of the strip) or came back (its page in front). */
    private fun onMusicDockChanged(docked: Boolean) {
        applyTileMode(restorePage = if (docked) -1 else tiles().indexOfFirst { it is MusicCard })
        applyGlassShadows()
    }

    private fun onMusicStarted() {
        if (!prefs.musicAutoFront || query().isNotBlank()) return
        val index = tiles().indexOfFirst { it.type == CardType.MUSIC }
        if (index >= 0) binding.cards.setCurrentItem(index, true)
    }

    private fun setupHomeCard() {
        // Tiles open their own app/view; anywhere else on the card means "I want to search".
        // Frosted glass (see FrostedDrawable) tinted with the wallpaper's own hue (GlassTint):
        // dark enough for white text, the search row one step lighter than the card, both with
        // a light hairline. Color not sampled: near-black at 50% / 35% over the blur. No blur at
        // all: a 75% card, and the row a faint light inset on it.
        val border = color(R.color.glass_border)
        val borderWidth = pxF(R.dimen.stroke_glass)
        binding.homeCard.background = FrostedDrawable(
            binding.homeCard, pxF(R.dimen.radius_home_card),
            color(R.color.glass_card), color(R.color.glass_card_fallback), border, borderWidth,
            adaptive = GlassTint.Layer.CARD,
        )
        binding.searchPill.background = FrostedDrawable(
            binding.searchPill, pxF(R.dimen.radius_pill), // a full pill: half its height
            color(R.color.glass_row), color(R.color.surface_inset), border, borderWidth,
            adaptive = GlassTint.Layer.ROW, fallbackSolid = false, // without a blur: a light inset on the card
        )
        binding.homeCard.clipToOutline = true
        // The tile strip's tap ripples follow the card's corners too.
        val rowRadius = pxF(R.dimen.radius_home_row)
        binding.cardArea.outlineProvider = object : ViewOutlineProvider() {
            override fun getOutline(view: View, outline: Outline) = outline.setRoundRect(0, 0, view.width, view.height, rowRadius)
        }
        binding.cardArea.clipToOutline = true
        val focusSearch = View.OnClickListener { askedForSearch = true; showKeyboard() }
        binding.homeCard.setOnClickListener(focusSearch)
        binding.searchPill.setOnClickListener(focusSearch)

        val input = binding.searchInput
        input.doAfterTextChanged {
            favoritesPopup.dismiss()
            onQueryChanged()
        }
        // Search open with nothing typed shows the recent files; closing it puts home back.
        input.setOnFocusChangeListener { _, _ -> if (query().isEmpty()) refreshResults() }
        input.setOnTouchListener { _, ev ->
            if (ev.actionMasked == android.view.MotionEvent.ACTION_UP && !askedForSearch) {
                askedForSearch = true
                if (query().isEmpty()) input.post { refreshResults() }
            }
            false
        }
        input.setOnEditorActionListener { _, actionId, event ->
            val enter = actionId == EditorInfo.IME_ACTION_GO || actionId == EditorInfo.IME_ACTION_DONE ||
                (event?.keyCode == KeyEvent.KEYCODE_ENTER && event.action == KeyEvent.ACTION_DOWN)
            if (enter && searchSwitch.runCommand(query())) {
                // "torch on", "wifi off" …: the switch does it; results stay as they are.
            } else if (enter) {
                // The highlighted result, or the web search when nothing else matched.
                val result = adapter.selectedResult() ?: SearchResult.Web(query().trim(), prefs.webTarget)
                onClick(result, binding.results.findViewHolderForAdapterPosition(adapter.selectedPosition())?.itemView ?: input)
            }
            enter
        }
        input.setOnKeyListener { _, keyCode, event -> event.action == KeyEvent.ACTION_DOWN && navigateResults(keyCode, event) }
        binding.clearButton.setOnClickListener { binding.searchInput.text = null }
        // Only a tap on these ever calls or messages: the same flow as the contact row's buttons.
        binding.barCall.setOnClickListener { barContact?.number?.let { call(it) } }
        binding.barMessage.setOnClickListener { barContact?.number?.let { n -> opened { Actions.message(this, n) } } }
        binding.settingsButton.setOnClickListener { startActivity(Intent(this, SettingsActivity::class.java)) }
        binding.searchIcon.setOnClickListener { showKeyboard() }
        // Hold the magnifier for the favorites: 250ms, quicker than the system long-press.
        // Hold the magnifier: the favorites row; keep the finger down and slide along it to launch.
        binding.searchIcon.setOnHoldListener(
            FAVORITES_HOLD_MS,
            onHold = { showTopSix() },
            onHeldMove = favoritesPopup::slideMove,
            onHeldEnd = favoritesPopup::slideEnd,
        )
    }

    /**
     * The top six. Holding the magnifier: the row over the home card. A home gesture set to the
     * top six: a small box at the screen point [at] where it landed (null: over the card).
     */
    private fun showTopSix(at: android.graphics.PointF? = null) {
        app.autoFavorites.refreshIfStale()
        app.autoFavorites.refreshPrediction()
        if (at == null) favoritesPopup.show(binding.homeCard) else favoritesPopup.showAt(binding.root, at.x, at.y)
    }

    /** Test hook: the top six as a gesture at the screen point ([x], [y]) opens them. */
    internal fun showTopSixAt(x: Float, y: Float) = showTopSix(android.graphics.PointF(x, y))

    /** Debug/test hook: what the last triple tap on empty space did. */
    internal var lastTripleTap: String? = null

    /** Edit mode (long-press a widget or empty space) shows a small bar: add, settings, done. */
    // ------------------------------------------------------------------ app table

    /**
     * Swipe up on empty home space opens every app, A–Z, in the search grid's cells. Swipe down
     * from the top of the list, or Back, closes it. Launching an app closes it on the way out.
     */
    private fun setupAppTable() {
        appTable = AppTableAdapter(app.apps, ::launchApp, ::showAppMenu)
        val list = binding.appTableList
        list.layoutManager = GridLayoutManager(this, appColumns())
        // The table is clear glass over the wallpaper: it must never take focus (hiding the home
        // card moves focus off the search field), or Android paints its focus highlight over it.
        for (v in listOf(binding.appTable, list)) {
            v.isFocusable = false
            v.isFocusableInTouchMode = false
            v.defaultFocusHighlightEnabled = false
        }
        list.descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS
        list.adapter = appTable
        // Swipe up is a home gesture like the others (setupHomeGestures): the app table by default.

        // Swipe down closes, but only from the top: otherwise it's an ordinary scroll back up.
        val distance = pxF(R.dimen.size_swipe)
        list.addOnItemTouchListener(object : RecyclerView.SimpleOnItemTouchListener() {
            private var downX = 0f
            private var downY = 0f
            private var atTop = false
            override fun onInterceptTouchEvent(rv: RecyclerView, e: MotionEvent): Boolean {
                when (e.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        downX = e.x
                        downY = e.y
                        atTop = !rv.canScrollVertically(-1)
                    }
                    MotionEvent.ACTION_MOVE ->
                        if (atTop && Swipe.vertical(e.x - downX, e.y - downY, distance) == Swipe.Direction.DOWN) {
                            closeAppTable()
                            return true
                        }
                }
                return false
            }
        })
    }

    private var imeOpen = false

    /**
     * The drawer, the all-apps panel, search or the keyboard is up: the island yields (a small
     * pill, or hidden, as set) and their content keeps clear of it. Closing passes the state it's
     * going to, as the panels stay visible while they slide away.
     */
    private fun islandBusy(tableOpen: Boolean = binding.appTable.isVisible, allOpen: Boolean = binding.allApps.isVisible) {
        if (!::island.isInitialized) return
        island.setBusy(tableOpen || allOpen || query().isNotBlank() || imeOpen)
    }

    fun openAppTable() {
        if (binding.appTable.isVisible) return
        hideKeyboard()
        dismissPopups()
        appTable.submit(sortedApps())
        binding.appTableList.scrollToPosition(0)
        binding.appTable.isVisible = true
        islandBusy()
        binding.appTable.translationY = binding.root.height.toFloat()
        binding.appTable.animate().translationY(0f).setDuration(TABLE_ANIM_MS).start()
        showHome(false)
    }

    private fun closeAppTable(animate: Boolean = true) {
        if (!binding.appTable.isVisible) return
        binding.appTable.animate().cancel()
        islandBusy(tableOpen = false)
        showHome(true, animate)
        if (!animate) {
            binding.appTable.isVisible = false
            return
        }
        binding.appTable.animate().translationY(binding.root.height.toFloat()).setDuration(TABLE_ANIM_MS)
            .withEndAction { binding.appTable.isVisible = false }.start()
    }

    /**
     * The app table has no background of its own: while it's open the home card and widgets
     * fade out, leaving just the wallpaper and the apps. They come back exactly as they were.
     */
    private fun showHome(show: Boolean, animate: Boolean = true) {
        val views = listOfNotNull(binding.column, binding.rail.takeIf { posture == Posture.UNFOLDED })
        for (home in views) {
            home.animate().cancel()
            if (show) home.isVisible = true
            if (!animate) {
                home.alpha = if (show) 1f else 0f
                home.isInvisible = !show
                continue
            }
            home.animate().alpha(if (show) 1f else 0f).setDuration(TABLE_ANIM_MS)
                .withEndAction { home.isInvisible = !show }.start()
        }
    }

    // ------------------------------------------------------------------ unfolded rail

    /**
     * Unfolded: a frosted rail on the right with search, the six favorites (one tap each, no
     * long-press) and all apps, which slides in a two-column panel of every app.
     */
    private fun setupRail() {
        rail = FavoritesRail(this, app.apps, prefs, binding.railFavorites, ::launchApp, ::showAppMenu)
        binding.rail.background = frosted(binding.rail, R.dimen.radius_pill)
        binding.rail.clipToOutline = true
        binding.railSearch.setOnClickListener { showKeyboard() }
        binding.railAllApps.setOnClickListener { openAllApps() }
        binding.root.addOnLayoutChangeListener { _, l, _, r, _, ol, _, or_, _ -> if (r - l != or_ - ol) layoutColumn() }

        // Hold: the app menu, with a drag armed; moving the held finger closes it and drags instead.
        allApps = AppTableAdapter(app.apps, ::launchApp) { entry, view ->
            heldApp = entry to view
            showAppMenu(entry, view)
        }
        val list = binding.allAppsList
        list.layoutManager = GridLayoutManager(this, 2)
        list.adapter = allApps
        list.isFocusable = false
        list.descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS
        binding.allApps.background = frosted(binding.allApps, R.dimen.radius_card)
        binding.allApps.clipToOutline = true

        // Swipe toward the right edge closes; once an app is held, the same finger drags it.
        val distance = pxF(R.dimen.size_swipe)
        list.addOnItemTouchListener(object : RecyclerView.OnItemTouchListener {
            private var downX = 0f
            private var downY = 0f
            private val slop = ViewConfiguration.get(this@MainActivity).scaledTouchSlop * 2
            override fun onInterceptTouchEvent(rv: RecyclerView, e: MotionEvent): Boolean {
                if (dragged != null) return true
                heldApp?.let { (entry, view) ->
                    when (e.actionMasked) {
                        MotionEvent.ACTION_MOVE -> if (abs(e.x - downX) > slop || abs(e.y - downY) > slop) {
                            heldApp = null
                            dismissPopups() // the app menu: the finger is dragging, not choosing
                            startDrag(entry, view)
                            return true
                        }
                        MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> heldApp = null // keep the menu
                    }
                }
                when (e.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        heldApp = null
                        downX = e.x
                        downY = e.y
                    }
                    MotionEvent.ACTION_MOVE ->
                        if (Swipe.horizontal(e.x - downX, e.y - downY, distance) == Swipe.Direction.RIGHT) {
                            closeAllApps()
                            return true
                        }
                }
                return false
            }

            override fun onTouchEvent(rv: RecyclerView, e: MotionEvent) {
                if (dragged == null) return
                when (e.actionMasked) {
                    MotionEvent.ACTION_MOVE -> moveDrag(e.rawX, e.rawY)
                    MotionEvent.ACTION_UP -> endDrag(e.rawX)
                    MotionEvent.ACTION_CANCEL -> endDrag(null)
                }
            }

            override fun onRequestDisallowInterceptTouchEvent(disallow: Boolean) = Unit
        })
    }

    fun openAllApps() {
        if (binding.allApps.isVisible) return
        hideKeyboard()
        dismissPopups()
        allApps.submit(sortedApps())
        binding.allAppsList.scrollToPosition(0)
        binding.allApps.isVisible = true
        islandBusy()
        binding.allApps.translationX = binding.allApps.width.takeIf { it > 0 }?.toFloat() ?: px(R.dimen.size_all_apps_panel).toFloat()
        binding.allApps.animate().translationX(0f).setDuration(TABLE_ANIM_MS).start()
    }

    private fun closeAllApps(animate: Boolean = true) {
        if (!binding.allApps.isVisible) return
        endDrag(null)
        binding.allApps.animate().cancel()
        islandBusy(allOpen = false)
        if (!animate) {
            binding.allApps.isVisible = false
            return
        }
        binding.allApps.animate().translationX(binding.allApps.width + px(R.dimen.inset_home_card).toFloat())
            .setDuration(TABLE_ANIM_MS).withEndAction { binding.allApps.isVisible = false }.start()
    }

    // Dragging an app out of the all-apps panel onto a screen edge opens it side by side.
    /** An app being held (its menu is showing) whose drag starts if the finger moves. */
    private var heldApp: Pair<AppEntry, View>? = null
    private var dragged: AppEntry? = null
    private var dragGhost: ImageView? = null

    private fun startDrag(entry: AppEntry, from: View) {
        dragged = entry
        val size = px(R.dimen.size_grid_icon)
        dragGhost = ImageView(this).apply {
            setImageBitmap(app.apps.icon(entry) { setImageBitmap(it) })
            elevation = pxF(R.dimen.elevation_raised) * 2
            alpha = 0.9f
            binding.root.addView(this, FrameLayout.LayoutParams(size, size))
        }
        val loc = IntArray(2)
        from.getLocationOnScreen(loc)
        moveDrag(loc[0] + from.width / 2f, loc[1] + from.height / 2f)
        binding.dropLeft.isVisible = true
        binding.dropRight.isVisible = true
    }

    private fun moveDrag(rawX: Float, rawY: Float) {
        val ghost = dragGhost ?: return
        val root = IntArray(2).also { binding.root.getLocationOnScreen(it) }
        ghost.x = rawX - root[0] - ghost.layoutParams.width / 2f
        ghost.y = rawY - root[1] - ghost.layoutParams.height / 2f
        val side = edgeAt(rawX)
        binding.dropLeft.alpha = if (side == Gravity.START) 1f else 0.4f
        binding.dropRight.alpha = if (side == Gravity.END) 1f else 0.4f
    }

    /** Ends a drag: dropped on an edge ([rawX] inside a drop zone) opens the app side by side. */
    private fun endDrag(rawX: Float?) {
        val entry = dragged ?: return
        dragged = null
        dragGhost?.let { binding.root.removeView(it) }
        dragGhost = null
        binding.dropLeft.isVisible = false
        binding.dropRight.isVisible = false
        if (rawX != null && edgeAt(rawX) != null) {
            dismissPopups()
            launchedSomething = true
            app.apps.launchAdjacent(entry, this)
        }
    }

    /** Gravity.START / END if [rawX] is over the left / right drop zone, else null. */
    private fun edgeAt(rawX: Float): Int? {
        val loc = IntArray(2).also { binding.root.getLocationOnScreen(it) }
        val zone = px(R.dimen.size_drop_zone)
        return when {
            rawX < loc[0] + zone -> Gravity.START
            rawX > loc[0] + binding.root.width - zone -> Gravity.END
            else -> null
        }
    }

    private fun sortedApps(): List<AppEntry> {
        val collator = Collator.getInstance()
        return app.apps.apps.filter(::focusShows).sortedWith { a, b -> collator.compare(a.label, b.label) }
    }

    /** Focus shows only allowed apps (drawer, search, favorites), Blocked or Hidden alike. */
    private fun focusShows(e: AppEntry) = FocusRules.shows(e.packageName, prefs.focusMode, prefs.focusAllowlist)

    /**
     * Focus with Restricted apps set to Blocked: opening a restricted app from any of Searchlight's
     * own surfaces shows "Paused during focus" instead (true: intercepted). Read at the moment of
     * opening, so switching Blocked/Hidden applies at once.
     */
    private fun pausedByFocus(packageName: String, label: CharSequence): Boolean {
        if (!FocusRules.blocks(packageName, prefs.focusMode, prefs.focusAllowlist, prefs.focusRestriction, this.packageName)) return false
        lastPaused = packageName
        startActivity(Intent(this, PausedActivity::class.java)
            .putExtra(PausedActivity.EXTRA_LABEL, label.toString())
            .putExtra(PausedActivity.EXTRA_PACKAGE, packageName))
        return true
    }

    /** The last app Focus paused (device tests). */
    internal var lastPaused: String? = null

    // ------------------------------------------------------------------ home gestures

    private var gestureToast: Toast? = null
    /** What the last home gesture did, for the device tests. */
    internal var lastHomeSwipe: String? = null

    /**
     * Every gesture on empty home space (four swipes, double and triple tap, long press) runs the
     * action chosen for it in Settings ([runGesture]). Empty
     * space is the widget canvas (it reports its own swipes: a touch on a widget is the widget's)
     * plus any wallpaper outside it, e.g. beside the card when unfolded. Touches that start on the
     * card, the search row, the results, the edit bar or the rail are never gestures.
     */
    @android.annotation.SuppressLint("ClickableViewAccessibility") // empty wallpaper: nothing to click
    private fun setupHomeGestures() {
        val grid = binding.widgetGrid
        // Each with where it landed: the top six opens there.
        grid.onSwipeUp = { runGesture(HomeGesture.SWIPE_UP, android.graphics.PointF(grid.lastDownOnScreen)) }
        grid.onSwipe = { d -> HomeGesture.of(d)?.let { runGesture(it, android.graphics.PointF(grid.lastDownOnScreen)) } }
        grid.onDoubleTap = { runGesture(HomeGesture.DOUBLE_TAP, android.graphics.PointF(grid.lastTapOnScreen)) }
        grid.onLongPress = { runGesture(HomeGesture.LONG_PRESS, android.graphics.PointF(grid.lastDownOnScreen)) }
        applyTripleTap()
        val tracker = homeSwipe
        // Wallpaper outside the canvas (beside the card when unfolded): the same gestures there.
        val tapTimeout = android.view.ViewConfiguration.getDoubleTapTimeout().toLong()
        val taps = io.github.iamth3doctor.searchlight.ui.MultiTap(
            tapTimeout,
            android.view.ViewConfiguration.get(this).scaledDoubleTapSlop.toFloat(),
        )
        // Where the touch on wallpaper came down, and where its last tap landed (screen pixels).
        val down = android.graphics.PointF()
        val tapAt = android.graphics.PointF()
        val pendingDouble = Runnable { runGesture(HomeGesture.DOUBLE_TAP, android.graphics.PointF(tapAt)) }
        var longPressed = false
        val longPress = Runnable {
            longPressed = true
            taps.reset()
            binding.root.removeCallbacks(pendingDouble)
            if (runGesture(HomeGesture.LONG_PRESS, android.graphics.PointF(down))) binding.root.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS)
        }
        var downX = 0f
        var downY = 0f
        var travelled = false
        binding.root.setOnTouchListener { _, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    if (onHomeChrome(e.rawX, e.rawY)) return@setOnTouchListener false
                    tracker.down(e.x, e.y)
                    down.set(e.rawX, e.rawY)
                    downX = e.x
                    downY = e.y
                    travelled = false
                    longPressed = false
                    binding.root.postDelayed(longPress, android.view.ViewConfiguration.getLongPressTimeout().toLong())
                }
                MotionEvent.ACTION_MOVE -> {
                    val slop = android.view.ViewConfiguration.get(this).scaledTouchSlop // this display's
                    if (kotlin.math.abs(e.x - downX) > slop || kotlin.math.abs(e.y - downY) > slop) {
                        travelled = true
                        binding.root.removeCallbacks(longPress)
                    }
                    if (!longPressed) tracker.move(e.x, e.y)?.let { d -> HomeGesture.of(d)?.let { runGesture(it, android.graphics.PointF(down)) } }
                }
                MotionEvent.ACTION_POINTER_DOWN -> {
                    travelled = true
                    binding.root.removeCallbacks(longPress)
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    binding.root.removeCallbacks(longPress)
                    val tap = e.actionMasked == MotionEvent.ACTION_UP && !travelled && !longPressed &&
                        e.eventTime - e.downTime < android.view.ViewConfiguration.getLongPressTimeout()
                    if (tap) tapAt.set(e.rawX, e.rawY)
                    if (!tap) taps.reset() else when (taps.tap(e.x, e.y, e.eventTime)) {
                        // Two taps wait out the tap window while a triple tap is set, as on the canvas.
                        2 -> if (tripleTapSet()) {
                            binding.root.removeCallbacks(pendingDouble)
                            binding.root.postDelayed(pendingDouble, tapTimeout + TRIPLE_TAP_GRACE_MS)
                        } else runGesture(HomeGesture.DOUBLE_TAP, android.graphics.PointF(tapAt))
                        3 -> {
                            binding.root.removeCallbacks(pendingDouble)
                            runGesture(HomeGesture.TRIPLE_TAP, android.graphics.PointF(tapAt))
                        }
                    }
                }
            }
            true
        }
    }

    /** Swipes on wallpaper outside the canvas; its distances follow the display ([measureHomeSwipe]). */
    private val homeSwipe by lazy { SwipeTracker(pxF(R.dimen.size_swipe), pxF(R.dimen.size_gesture)) }

    /** Fold/unfold keeps this activity: the swipe distances, in pixels, for the display it's on now. */
    private fun measureHomeSwipe() {
        homeSwipe.upDistance = pxF(R.dimen.size_swipe)
        homeSwipe.distance = pxF(R.dimen.size_gesture)
    }

    private fun tripleTapSet() = prefs.gestureAction(HomeGesture.TRIPLE_TAP) != GestureAction.NONE

    /**
     * The canvas listens for a triple tap only while one is set: then a double tap waits out the
     * tap window first (so a third tap can win); with triple tap on None, a double tap is instant.
     */
    private fun applyTripleTap() {
        val grid = binding.widgetGrid
        grid.onTripleTap = if (tripleTapSet()) ({ runGesture(HomeGesture.TRIPLE_TAP, android.graphics.PointF(grid.lastTapOnScreen)) }) else null
    }

    /** Does a touch at this screen point start on the card, results, edit bar, rail or a panel? */
    private fun onHomeChrome(x: Float, y: Float): Boolean {
        val loc = IntArray(2)
        return listOf(binding.homeCard, binding.resultsStack, binding.editBar, binding.rail, binding.allApps, binding.appTable)
            .any { v ->
                v.isShown && run {
                    v.getLocationOnScreen(loc)
                    x >= loc[0] && x < loc[0] + v.width && y >= loc[1] && y < loc[1] + v.height
                }
            }
    }

    /**
     * Runs what [gesture] is set to in Settings (each gesture on its own, so two can share an
     * action). Not over the app table or all-apps panel, which keep their own touches, nor in edit
     * mode, which is for arranging. Returns whether it did anything.
     */
    private fun runGesture(gesture: HomeGesture, at: android.graphics.PointF? = null): Boolean {
        if (binding.appTable.isVisible || binding.allApps.isVisible || binding.widgetGrid.editMode) {
            lastHomeSwipe = "$gesture ignored"
            if (gesture == HomeGesture.TRIPLE_TAP) lastTripleTap = "ignored"
            return false
        }
        val action = prefs.gestureAction(gesture)
        lastHomeSwipe = "$gesture -> $action"
        if (gesture == HomeGesture.TRIPLE_TAP) lastTripleTap = if (action == GestureAction.TOP_SIX) "top six" else action.name
        if (gesture == HomeGesture.DOUBLE_TAP && action != GestureAction.LOCK_SCREEN) lastDoubleTap = action.name
        when (action) {
            GestureAction.NONE -> return false
            GestureAction.TOP_SIX -> showTopSix(at)
            GestureAction.SEARCH -> showKeyboard()
            // A tap or hold asks once for the access (as double tap always has); a swipe says so in a toast.
            GestureAction.LOCK_SCREEN -> if (gesture.isSwipe) globalAction(AccessibilityService.GLOBAL_ACTION_LOCK_SCREEN) else lockScreen()
            // Folded or unfolded alike.
            GestureAction.APP_DRAWER -> openAppTable()
            GestureAction.WEATHER -> io.github.iamth3doctor.searchlight.weatherapp.WeatherActivity.open(this)
            GestureAction.CALENDAR -> Actions.openCalendarAt(this, System.currentTimeMillis())
            GestureAction.FOCUS -> prefs.focusMode = !prefs.focusMode
            GestureAction.NOTIFICATIONS -> globalAction(AccessibilityService.GLOBAL_ACTION_NOTIFICATIONS)
            GestureAction.QUICK_SETTINGS -> globalAction(AccessibilityService.GLOBAL_ACTION_QUICK_SETTINGS)
            GestureAction.WIDGET_CENTER ->
                if (gesture == HomeGesture.LONG_PRESS) return binding.widgetGrid.enterEditModeFromEmptyLongPress()
                else binding.widgetGrid.enterEditModeFromSwipe()
            // Uninstalled since it was chosen: nothing to open (Settings says "App not installed").
            GestureAction.LAUNCH_APP -> prefs.gestureApp(gesture)?.let(app.apps::findByPackage)?.let { launchApp(it, null) } ?: return false
        }
        return true
    }

    /** The last one-time prompt shown (badges, lock), for the device tests. */
    internal var lastPrompt: android.app.AlertDialog? = null

    /** Debug/test hook: what the last double tap on empty space did. */
    internal var lastDoubleTap: String? = null

    /**
     * Lock the screen (double tap by default), through our accessibility service (the only way an
     * app may). Off: asked once to turn it on; after that the gesture does nothing until it's on.
     */
    private fun lockScreen() {
        if (GestureService.perform(AccessibilityService.GLOBAL_ACTION_LOCK_SCREEN)) {
            lastDoubleTap = "locked"
            return
        }
        lastDoubleTap = "no access"
        if (prefs.lockAccessAsked) return
        prefs.lockAccessAsked = true
        lastPrompt = android.app.AlertDialog.Builder(this)
            .setTitle(R.string.lock_ask_title)
            .setMessage(R.string.lock_ask_message)
            .setPositiveButton(R.string.lock_ask_open) { _, _ -> Permissions.openAccessibilitySettings(this) }
            .setNegativeButton(R.string.not_now, null)
            .show()
    }

    /** Shade, quick settings, lock: only through our accessibility service. Says so when it's off. */
    private fun globalAction(action: Int) {
        if (GestureService.perform(action)) return
        gestureToast?.cancel() // one message per swipe, never a stack of them
        gestureToast = Toast.makeText(this, R.string.gesture_needs_accessibility_toast, Toast.LENGTH_LONG).also { it.show() }
    }

    private fun setupWidgetPage() {
        binding.editAdd.setOnClickListener { widgets.beginAdd() }
        binding.editWallpapers.setOnClickListener {
            widgets.exitEditMode()
            io.github.iamth3doctor.searchlight.wallpaper.WallpaperActivity.open(this)
        }
        binding.editSettings.setOnClickListener {
            widgets.exitEditMode()
            startActivity(Intent(this, SettingsActivity::class.java))
        }
        binding.editDone.setOnClickListener { widgets.exitEditMode() }
    }

    /**
     * Results: a vertical list whose first block is the app grid (every matching app; 4 columns
     * folded, 7 unfolded, see applyPosture).
     */
    private fun setupResultsGrid() {
        adapter.columns = appColumns()
        binding.results.layoutManager = LinearLayoutManager(this)
        // Panel and pill are glass like the home card, each with its own shadow (see frosted()).
        binding.resultsPanel.background = frosted(binding.resultsPanel, R.dimen.radius_panel)
        binding.resultsPanel.clipToOutline = true // scrolled results slide under the rounded corners
        binding.webPill.background = frosted(binding.webPill, R.dimen.radius_pill)
        binding.webPill.clipToOutline = true
        binding.webPill.setOnClickListener { onClick(SearchResult.Web(query().trim(), prefs.webTarget), it) }
        // Nothing in the results may take focus: key events (Backspace from the on-screen
        // keyboard, arrows from a hardware one) go to the focused view, and that must stay the
        // search field; if the field ever loses focus, this keeps the results from catching it.
        // Arrow keys move the highlight from the field (navigateResults). Set in code because
        // RecyclerView makes itself focusable in its constructor, over the XML.
        binding.results.isFocusable = false
        binding.results.isFocusableInTouchMode = false
        binding.results.descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS
        binding.results.adapter = adapter
        binding.results.itemAnimator = null
    }

    /** The results panel and web pill: the same glass as the home card (wallpaper-tinted, hairline). */
    private fun frosted(view: View, radius: Int) = FrostedDrawable(
        view, pxF(radius), color(R.color.glass_card), color(R.color.glass_card_fallback),
        color(R.color.glass_border), pxF(R.dimen.stroke_glass), adaptive = GlassTint.Layer.CARD,
    )

    private val glassChanged: (Int) -> Unit = { runOnUiThread { applyGlassShadows() } }

    private val focusChanged: () -> Unit = { applyFocus() }

    /**
     * Focus on: the tiles and the widgets go (the widget area's empty space keeps its swipes and
     * double tap, so the drawer is where it was). Off: both come back exactly as they were (they
     * were only hidden: same page, same widgets).
     */
    private fun applyFocus() {
        val on = prefs.focusMode
        val was = focusApplied
        focusApplied = on
        binding.widgetGrid.widgetsHidden = on
        // Focus's clear glass (or, leaving it, the level from before): every surface redraws.
        FrostedDrawable.setGlassLevel(prefs.glassLevel)
        applyGlassShadows()
        // Drawer, search and favorites follow the allowlist (and it can change mid-focus).
        engine.appVisible = ::focusShows
        engine.packageVisible = { p -> FocusRules.shows(p, prefs.focusMode, prefs.focusAllowlist) }
        if (binding.appTable.isVisible) appTable.submit(sortedApps())
        if (binding.allApps.isVisible) allApps.submit(sortedApps())
        if (posture == Posture.UNFOLDED) rail.render()
        if (favoritesPopup.isShowing) favoritesPopup.dismiss()
        if (was != null && was != on) {
            if (on) focusDndPromptPending = true
            // Entering: remember the folded page. Leaving: every tile back, on that page.
            if (on && posture == Posture.FOLDED && binding.cards.adapter != null) pageBeforeFocus = binding.cards.currentItem
            applyTileMode(restorePage = if (on) -1 else pageBeforeFocus)
            if (!on) {
                pageBeforeFocus = -1
                lastToast = getString(R.string.focus_off)
                Toast.makeText(this, R.string.focus_off, Toast.LENGTH_SHORT).show()
            }
        }
        refreshResults() // shows or hides the tiles, for the current query
        if (isResumedNow) focusDndPromptIfNeeded()
    }

    /** A Focus entry waits to say (once) that Do Not Disturb needs access: shown when home is in front. */
    private var focusDndPromptPending = false
    private var isResumedNow = false

    override fun onPause() {
        isResumedNow = false
        io.github.iamth3doctor.searchlight.iconpack.IconMotion.stopPeriodic()
        super.onPause()
    }

    /**
     * Focus came on without Do Not Disturb access: the first time, a prompt to grant it; after
     * that, once, a short notice that DND is unavailable. Focus itself works either way.
     */
    private fun focusDndPromptIfNeeded() {
        if (!focusDndPromptPending || !prefs.focusMode) return
        focusDndPromptPending = false
        if (app.focusDnd.hasAccess()) return
        if (!prefs.focusDndAsked) {
            prefs.focusDndAsked = true
            lastPrompt = android.app.AlertDialog.Builder(this)
                .setTitle(R.string.focus_dnd_ask_title)
                .setMessage(R.string.focus_dnd_ask_message)
                .setPositiveButton(R.string.lock_ask_open) { _, _ -> Permissions.openDndAccessSettings(this) }
                .setNegativeButton(R.string.not_now, null)
                .show()
        } else if (!prefs.focusDndNoticeShown) {
            prefs.focusDndNoticeShown = true
            lastToast = getString(R.string.focus_dnd_unavailable)
            Toast.makeText(this, R.string.focus_dnd_unavailable, Toast.LENGTH_LONG).show()
        }
    }

    /** Focus as last applied (null before the first time), and the folded page it was entered from. */
    private var focusApplied: Boolean? = null
    private var pageBeforeFocus = -1

    /** The last toast about Focus (device tests read it). */
    internal var lastToast: String? = null

    /** In Focus the tiles go but the Focus button stays (the Quick Actions tile, if it's on). */
    private fun hasFocusButton() = cards.any { it is QuickActionsCard }

    /** Two fingers tapped anywhere on home: leaves Focus (the gesture's only meaning). */
    private val twoFingerTap by lazy { TwoFingerTap(TWO_FINGER_TAP_MS, ViewConfiguration.get(this).scaledTouchSlop * 2f) }

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> twoFingerTap.down()
            MotionEvent.ACTION_POINTER_DOWN -> if (ev.pointerCount >= 2) {
                twoFingerTap.pointerDown(ev.pointerCount, ev.eventTime, ev.getX(0), ev.getY(0), ev.getX(1), ev.getY(1))
            }
            MotionEvent.ACTION_MOVE -> if (ev.pointerCount >= 2) twoFingerTap.move(ev.pointerCount, ev.getX(0), ev.getY(0), ev.getX(1), ev.getY(1))
            MotionEvent.ACTION_UP -> if (twoFingerTap.up(ev.eventTime) && prefs.focusMode &&
                !binding.appTable.isVisible && !binding.allApps.isVisible
            ) {
                prefs.focusMode = false
            }
        }
        // The island first: a touch on it is all its own, and so is a Music tile being dragged.
        if (::island.isInitialized) when (island.routeTouch(ev)) {
            IslandController.Route.PASS -> Unit
            IslandController.Route.TAKE -> return true
            IslandController.Route.TAKE_OVER -> {
                val cancel = MotionEvent.obtain(ev).apply { action = MotionEvent.ACTION_CANCEL }
                super.dispatchTouchEvent(cancel)
                cancel.recycle()
                return true
            }
        }
        return super.dispatchTouchEvent(ev)
    }

    /** New unread counts: every icon that shows them (results, drawer, all-apps, rail, favorites row). */
    private val badgesChanged: () -> Unit = {
        // A count may change on any icon: redraw them all.
        if (query().isNotBlank()) adapter.notifyDataSetChanged()
        appTable.notifyDataSetChanged()
        allApps.notifyDataSetChanged()
        if (posture == Posture.UNFOLDED) rail.render()
        favoritesPopup.refreshBadges()
    }

    /**
     * Badges need notification access: asked once (a short explanation, then the system's
     * switch). Until it's granted the counts stay empty, so no badge shows.
     */
    private fun askBadgeAccessOnce() {
        if (prefs.badgeAccessAsked || Permissions.hasMediaAccess(this)) return
        prefs.badgeAccessAsked = true
        lastPrompt = android.app.AlertDialog.Builder(this)
            .setTitle(R.string.badges_ask_title)
            .setMessage(R.string.badges_ask_message)
            .setPositiveButton(R.string.badges_ask_allow) { _, _ -> Permissions.openNotificationListenerSettings(this) }
            .setNegativeButton(R.string.not_now, null)
            .show()
    }

    /** The surfaces with glass behind their text. */
    private fun glassSurfaces(): List<View> =
        listOf(binding.homeCard, binding.resultsPanel, binding.webPill, binding.rail, binding.allApps) + widgets.calendarViews()

    /**
     * Toward Clear the glass stops darkening the wallpaper under it, so white text on it gets a
     * soft shadow instead (none from the default up: the stock look).
     */
    fun applyGlassShadows() {
        val strength = GlassTint.textShadow(FrostedDrawable.glassLevel)
        glassSurfaces().forEach { shadeTexts(it, strength) }
    }

    private fun shadeTexts(v: View, strength: Float) {
        if (v is TextView) {
            // A text's own shadow (OnWallpaperText) is kept, and comes back at the default.
            val own = v.getTag(R.id.glass_text_shadow) as? TextShadow
                ?: TextShadow(v.shadowRadius, v.shadowDx, v.shadowDy, v.shadowColor).also { v.setTag(R.id.glass_text_shadow, it) }
            if (strength <= 0f || own.radius > 0f) v.setShadowLayer(own.radius, own.dx, own.dy, own.color)
            else v.setShadowLayer(pxF(R.dimen.glass_text_shadow) * (0.5f + strength / 2), 0f, pxF(R.dimen.stroke_glass),
                (((GLASS_SHADOW_ALPHA * strength) * 255).toInt() shl 24))
        }
        if (v is ViewGroup) for (i in 0 until v.childCount) shadeTexts(v.getChildAt(i), strength)
    }

    private class TextShadow(val radius: Float, val dx: Float, val dy: Float, val color: Int)

    /** A new wallpaper means a new blur behind every glass surface. */
    private val wallpaperChanged = WallpaperManager.OnColorsChangedListener { _, _ ->
        WallpaperBlur.invalidate()
        FrostedDrawable.setGlassLevel(FrostedDrawable.glassLevel) // redraws every glass surface
    }

    /**
     * Moves the highlight through the results: ↑/↓ by row (grid rows, then list rows), Tab /
     * Shift+Tab one by one. ←/→ move across the grid only with a physical keyboard, so the
     * on-screen keyboard's cursor keys still move the text cursor.
     */
    private fun navigateResults(keyCode: Int, event: KeyEvent): Boolean {
        if (!binding.resultsStack.isVisible) return false
        val hardKeyboard = resources.configuration.hardKeyboardHidden == Configuration.HARDKEYBOARDHIDDEN_NO
        val move = when (keyCode) {
            KeyEvent.KEYCODE_DPAD_UP -> ResultLayout.Move.UP
            KeyEvent.KEYCODE_DPAD_DOWN -> ResultLayout.Move.DOWN
            KeyEvent.KEYCODE_TAB -> if (event.isShiftPressed) ResultLayout.Move.PREVIOUS else ResultLayout.Move.NEXT
            KeyEvent.KEYCODE_DPAD_LEFT -> if (hardKeyboard) ResultLayout.Move.LEFT else return false
            KeyEvent.KEYCODE_DPAD_RIGHT -> if (hardKeyboard) ResultLayout.Move.RIGHT else return false
            else -> return false
        }
        if (adapter.move(move, adapter.columns)) binding.results.scrollToPosition(adapter.selectedPosition())
        return true
    }

    private fun greeting(): String {
        prefs.greeting.takeIf { it.isNotEmpty() }?.let { return it }
        val hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
        return getString(
            when (hour) {
                in 5..11 -> R.string.greeting_morning
                in 12..16 -> R.string.greeting_afternoon
                in 17..21 -> R.string.greeting_evening
                else -> R.string.greeting_night
            }
        )
    }

    // ------------------------------------------------------------------ search

    private fun query() = binding.searchInput.text?.toString().orEmpty()

    /**
     * The search bar's end button as a Wi-Fi / Bluetooth / torch switch. Made on first use: the
     * results can refresh in onCreate (building the tiles) before the search row is set up.
     */
    private val searchSwitch by lazy {
        SearchSwitch(this, binding.searchSwitch, binding.searchSwitchCircle, binding.searchSwitchIcon)
    }

    private fun onQueryChanged() {
        slowResults = emptyList()
        fileMatches = FileMatches.NONE
        fileShown = FILE_PAGE
        refreshResults()
    }

    /** Search is open (keyboard up, cursor in the box) with nothing typed: time for the recent files. */
    private fun wantsRecent(): Boolean =
        query().isEmpty() && imeOpen && binding.searchInput.hasFocus() && app.files.hasSomeAccess() &&
            (askedForSearch || !prefs.autoOpenKeyboard)

    /** You tapped into search (not the keyboard opening by itself on home): recent files may show. */
    private var askedForSearch = false

    /** Recomputes the instant part, (re)starts the file search, and redraws. */
    private fun refreshResults() {
        val q = query()
        val recent = wantsRecent()
        val searching = q.isNotBlank() || recent
        updateSearchRow()
        updateBarEnd()
        binding.settingsButton.isVisible = q.isEmpty()
        // Focus: no tiles (search and the favorites are all home shows).
        binding.cardArea.isVisible = !searching && cards.isNotEmpty() && (!prefs.focusMode || hasFocusButton())
        syncHomeCard()
        if (searching) widgets.exitEditMode()
        binding.widgetGrid.isVisible = !searching
        binding.resultsStack.isVisible = searching
        islandBusy()
        if (!searching) {
            app.background.cancel()
            local = emptyList()
            slowResults = emptyList()
            fileMatches = FileMatches.NONE
            showingRecent = false
            binding.calcPreview.isVisible = false
            adapter.submit(emptyList())
            return
        }
        if (recent) {
            local = emptyList()
            slowResults = emptyList()
            binding.calcPreview.isVisible = false
            if (!showingRecent) {
                showingRecent = true
                fileMatches = FileMatches.NONE
                fileShown = FILE_PAGE
            }
            render()
            app.background.recent { found ->
                if (wantsRecent()) {
                    fileMatches = found
                    render()
                }
            }
            return
        }
        showingRecent = false
        local = engine.local(q)
        val calc = local.firstOrNull() as? SearchResult.Calc
        binding.calcPreview.isVisible = calc != null
        binding.calcPreview.text = calc?.let { getString(R.string.calc_result, it.value) }
        render()
        app.background.search(q) { results, files ->
            if (query() == q) {
                slowResults = results
                fileMatches = files
                render()
            }
        }
    }

    /** The contact the bar's call and message buttons are for (the top one with a number), or null. */
    private var barContact: io.github.iamth3doctor.searchlight.contacts.ContactEntry? = null

    /**
     * The bar's end, by priority: a matching contact's message and call buttons; else, for
     * "wifi", "bluetooth", "torch", that setting's switch; else the clear button.
     */
    private fun updateBarEnd() {
        val q = query()
        // An exact switch word ("torch", "wifi on"...) wins the bar's end over any contact it loosely matches.
        val exactSwitch = q.trim().lowercase() in EXACT_SWITCH_WORDS
        barContact = if (q.isBlank() || exactSwitch) null
        else shownResults.firstNotNullOfOrNull { (it as? SearchResult.Contact)?.entry?.takeIf { e -> e.number != null } }
        val contact = barContact != null
        binding.barCall.isVisible = contact
        binding.barMessage.isVisible = contact
        barContact?.let {
            binding.barCall.contentDescription = getString(R.string.bar_call, it.name)
            binding.barMessage.contentDescription = getString(R.string.bar_message, it.name)
        }
        val switchShown = searchSwitch.update(if (contact) "" else q)
        binding.clearButton.isVisible = q.isNotEmpty() && !contact && !switchShown
    }

    /** The switch words, and their on/off commands, that always get the switch at the bar's end. */
    private val EXACT_SWITCH_WORDS = listOf("wifi", "bluetooth", "torch")
        .flatMap { listOf(it, "$it on", "$it off") }.toSet()

    /** What the results panel shows now (device tests read it). */
    private var shownResults: List<SearchResult> = emptyList()
    /** What tapping [entry] for [query] teaches search (device tests: without leaving to the app). */
    internal fun learnForTest(query: String, entry: AppEntry) = engine.learn(query, entry)
    internal fun currentResultsForTest(): List<SearchResult> = if (query().isBlank()) emptyList() else shownResults

    private fun render(keepScroll: Boolean = false) {
        val q = query().trim()
        val list = ArrayList<SearchResult>(local.size + slowResults.size + fileShown + 3)
        list += local
        // The Files section: a page of every match, "Show more" for the next; its header counts them all.
        val files = fileMatches
        list += files.items.take(fileShown)
        if (files.total > fileShown) list += SearchResult.MoreFiles(files.total - fileShown)
        list += slowResults
        if (!showingRecent && !prefs.accessHintDismissed && (!app.contacts.hasPermission() || !app.files.hasSomeAccess())) {
            list += SearchResult.AccessHint
        }
        adapter.filesHeader = if (showingRecent) getString(R.string.section_recent_files)
        else if (files.total > 0) getString(R.string.section_files_count, java.text.NumberFormat.getIntegerInstance().format(files.total))
        else null
        adapter.submit(list)
        shownResults = list
        updateBarEnd() // a contact may have come (or gone) with these results
        if (!keepScroll) binding.results.scrollToPosition(0)
        binding.resultsPanel.isVisible = list.isNotEmpty()
        binding.webPill.isVisible = q.isNotEmpty()
        // Web search has its own pill under the panel (and Enter goes there when nothing matched).
        binding.webPillText.text = getString(R.string.web_search_for, prefs.webTarget.label, q)
    }

    private fun resetHome() {
        closeAppTable(animate = false)
        closeAllApps(animate = false)
        searchOpen = false
        updateSearchRow()
        binding.searchInput.text = null
        binding.searchInput.clearFocus()
        if (!prefs.autoOpenKeyboard) hideKeyboard()
        goToIdleCard()
    }

    private fun showKeyboard() {
        if (!searchOpen && posture == Posture.UNFOLDED) {
            searchOpen = true
            updateSearchRow()
        }
        val input = binding.searchInput
        input.requestFocus()
        WindowCompat.getInsetsController(window, input).show(WindowInsetsCompat.Type.ime())
    }

    private fun hideKeyboard() {
        WindowCompat.getInsetsController(window, binding.searchInput).hide(WindowInsetsCompat.Type.ime())
    }

    // ------------------------------------------------------------------ result callbacks

    override fun onClick(result: SearchResult, view: View) {
        when (result) {
            is SearchResult.App -> {
                engine.learn(query(), result.entry)
                launchApp(result.entry, view)
            }
            is SearchResult.DidYouMean -> {
                engine.learn(query(), result.entry)
                launchApp(result.entry, view)
            }
            is SearchResult.Contact -> opened { Actions.openContact(this, result.entry) }
            is SearchResult.File -> opened {
                val e = result.entry
                if (e.isDir) Actions.openFolderDocument(this, Actions.folderDocumentId(result.index.pathOf(e)) ?: "primary:${e.name}")
                else Actions.openFile(this, result.index.pathOf(e), result.contentUri(), e.mime)
            }
            is SearchResult.FileAccess -> FileAccessFlow.ask(this, prefs)
            is SearchResult.MoreFiles -> {
                fileShown += FILE_PAGE_MORE
                render(keepScroll = true)
            }
            is SearchResult.Song -> opened { Actions.openMedia(this, result.entry.uri, "audio/*") }
            is SearchResult.Photo -> opened {
                Actions.openMedia(this, result.entry.uri, result.entry.mime ?: if (result.entry.isVideo) "video/*" else "image/*")
            }
            is SearchResult.Message -> opened { Actions.message(this, result.entry.address) }
            is SearchResult.Calc -> Actions.copy(this, result.value.replace(",", ""))
            is SearchResult.Convert -> if (result.copyText.isNotEmpty()) Actions.copy(this, result.copyText)
            is SearchResult.Shortcut -> {
                val target = result.match.target
                if (target.packageName == null || !pausedByFocus(target.packageName, target.label)) opened { Actions.prefixSearch(this, result.match) }
            }
            is SearchResult.ShortcutHint -> binding.searchInput.setText("${result.target.key} ").also {
                binding.searchInput.setSelection(binding.searchInput.length())
            }
            is SearchResult.Event -> opened { Actions.openEvent(this, result.entry) }
            is SearchResult.Web -> opened { Actions.webSearch(this, result.engine, result.query) }
            SearchResult.AccessHint -> startActivity(Intent(this, SettingsActivity::class.java))
        }
    }

    override fun onAction(result: SearchResult, which: Int, view: View) {
        val number = (result as? SearchResult.Contact)?.entry?.number ?: return
        if (which == 1) call(number) else opened { Actions.message(this, number) }
    }

    /** The number waiting on the phone permission (asked on the first tap of a call button). */
    private var pendingCall: String? = null

    /** The contact's call button: calls straight away; the first time, asks for the phone permission. */
    private fun call(number: String) {
        if (checkSelfPermission(android.Manifest.permission.CALL_PHONE) == android.content.pm.PackageManager.PERMISSION_GRANTED) {
            opened { Actions.call(this, number) }
        } else {
            pendingCall = number
            requestPermissions(arrayOf(android.Manifest.permission.CALL_PHONE), REQUEST_CALL_PHONE)
        }
    }

    override fun onLongClick(result: SearchResult, view: View) {
        when (result) {
            is SearchResult.App -> showAppMenu(result.entry, view)
            is SearchResult.DidYouMean -> showAppMenu(result.entry, view)
            is SearchResult.File -> showFileMenu(result, view)
            is SearchResult.Contact -> result.entry.number?.let { Actions.copy(this, it) }
            is SearchResult.Song -> Actions.shareMedia(this, result.entry.uri, "audio/*")
            is SearchResult.Photo -> Actions.shareMedia(this, result.entry.uri, result.entry.mime ?: "image/*")
            is SearchResult.Message -> Actions.copy(this, result.entry.body)
            is SearchResult.Calc -> Actions.copy(this, result.value.replace(",", ""))
            is SearchResult.Convert -> if (result.copyText.isNotEmpty()) Actions.copy(this, result.copyText)
            is SearchResult.Shortcut, is SearchResult.ShortcutHint, is SearchResult.Event -> Unit
            is SearchResult.FileAccess, is SearchResult.MoreFiles -> Unit
            SearchResult.AccessHint -> menu(view) {
                add(R.string.menu_hide_hint) {
                    prefs.accessHintDismissed = true
                    render()
                }
            }
            is SearchResult.Web -> Unit
        }
    }

    private inline fun opened(block: () -> Unit) {
        dismissPopups()
        launchedSomething = true
        block()
    }

    private fun launchApp(entry: AppEntry, source: View?) {
        dismissPopups()
        if (pausedByFocus(entry.packageName, entry.label)) return
        launchedSomething = true
        app.apps.launch(entry, source, this)
    }

    // ------------------------------------------------------------------ menus

    private class MenuBuilder(val menu: PopupMenu) {
        val actions = HashMap<Int, () -> Unit>()
        fun add(title: Int, action: () -> Unit) {
            val id = actions.size + 1
            menu.menu.add(0, id, id, title)
            actions[id] = action
        }
    }

    private fun menu(anchor: View, build: MenuBuilder.() -> Unit) {
        val popup = PopupMenu(this, anchor, Gravity.END)
        val builder = MenuBuilder(popup).apply(build)
        popup.setOnMenuItemClickListener { item -> builder.actions[item.itemId]?.invoke(); true }
        openMenu?.dismiss()
        openMenu = popup
        popup.setOnDismissListener { if (openMenu === popup) openMenu = null }
        popup.show()
    }

    /**
     * Long-press on any app icon (search results, app table, favorites popup, rail, all-apps):
     * the stock-style menu. The app's own shortcuts first (from the cache, so it opens at once),
     * then App info, Widgets (only if the app has any), Uninstall (not for Searchlight or work
     * apps), and add/remove favorite, the only way to set favorites (not while automatic
     * favorites are showing: the manual six are hidden then, so editing them would look like a no-op).
     */
    internal fun showAppMenu(entry: AppEntry, anchor: View) {
        val cached = app.shortcuts.menuFor(entry)
        val shortcuts = cached.shortcuts.map { s ->
            AppMenu.Item(s.label, bitmap = s.icon ?: app.apps.icon(entry) {}) {
                favoritesPopup.dismiss()
                if (pausedByFocus(entry.packageName, entry.label)) return@Item
                launchedSomething = true
                app.shortcuts.launch(entry, s, anchor)
            }
        }
        val rows = AppMenuRows.actions(
            hasWidgets = cached.hasWidgets,
            canUninstall = app.apps.canUninstall(entry),
            isFavorite = prefs.isFavorite(entry.key),
        )
        val actions = rows.map { row ->
            when (row) {
                AppMenuRows.Action.APP_INFO -> AppMenu.Item(getString(R.string.menu_app_info), iconRes = R.drawable.ic_info) {
                    favoritesPopup.dismiss()
                    app.apps.openAppInfo(entry, anchor)
                }
                AppMenuRows.Action.WIDGETS -> AppMenu.Item(getString(R.string.menu_widgets), iconRes = R.drawable.ic_widgets) {
                    favoritesPopup.dismiss()
                    resetHome() // the widget lands on the home grid, so that's where you come back to
                    widgets.beginAdd(entry.packageName, entry.user)
                }
                AppMenuRows.Action.UNINSTALL -> AppMenu.Item(getString(R.string.menu_uninstall), iconRes = R.drawable.ic_delete) {
                    favoritesPopup.dismiss()
                    app.apps.uninstall(entry, this@MainActivity)
                }
                AppMenuRows.Action.REMOVE_FAVORITE -> AppMenu.Item(getString(R.string.menu_remove_favorite), iconRes = R.drawable.ic_close) {
                    favoritesPopup.dismiss()
                    prefs.removeFavorite(entry.key)
                }
                AppMenuRows.Action.ADD_FAVORITE -> AppMenu.Item(getString(R.string.menu_add_favorite), iconRes = R.drawable.ic_star) {
                    when (prefs.addFavorite(entry.key)) {
                        FavoriteSlots.AddResult.FULL -> Toast.makeText(this, R.string.favorites_full, Toast.LENGTH_LONG).show()
                        else -> Toast.makeText(this, getString(R.string.favorite_added, entry.label), Toast.LENGTH_SHORT).show()
                    }
                }
            }
        }
        openMenu?.dismiss()
        openMenu = null
        appMenu.show(anchor, shortcuts, actions) {}
    }

    private fun showFileMenu(result: SearchResult.File, anchor: View) = menu(anchor) {
        val e = result.entry
        val path = result.index.pathOf(e)
        if (!e.isDir) {
            add(R.string.menu_open_with) { opened { Actions.openWith(this@MainActivity, path, result.contentUri()) } }
            add(R.string.menu_share) { opened { Actions.share(this@MainActivity, path, result.contentUri(), e.mime) } }
        }
        Actions.folderDocumentId(path)?.let { folder ->
            add(R.string.menu_open_folder) { opened { Actions.openFolderDocument(this@MainActivity, folder) } }
        }
        add(R.string.menu_copy_path) { Actions.copy(this@MainActivity, path) }
    }

    private fun dismissPopups() {
        favoritesPopup.dismiss()
        appMenu.dismiss()
        openMenu?.dismiss()
        openMenu = null
    }

    companion object {
        /** Tags a page dot that's gold: the "Next up" tile's (tests). */
        const val DOT_EVENT = "dot_event"

        /** A widget id (already bound, e.g. from a pin request) to place on the home grid. */
        const val EXTRA_PLACE_WIDGET = "place_widget"

        private const val WEATHER_MAX_AGE_MS = 30 * 60 * 1000L
        private const val FOLDED_APP_COLUMNS = 4
        private const val UNFOLDED_APP_COLUMNS = 7
        private const val KEY_PENDING_WIDGET = "pending_widget_id"
        private const val REQUEST_CALL_PHONE = 106
        /** The Files section's first page, and each "Show more". */
        private const val FILE_PAGE = 20
        private const val FILE_PAGE_MORE = 50
        private const val TABLE_ANIM_MS = 220L
        /** A two-finger tap is both fingers down and up within this. */
        private const val TWO_FINGER_TAP_MS = 400L
        /** The text shadow's opacity at the Clear end of the glass setting. */
        private const val GLASS_SHADOW_ALPHA = 0.6f
        private const val FAVORITES_HOLD_MS = 250L
        /** Past the double-tap window, so a third tap right at its edge still makes a triple. */
        private const val TRIPLE_TAP_GRACE_MS = 40L
    }
}
