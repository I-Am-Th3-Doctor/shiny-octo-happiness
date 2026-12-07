package io.github.iamth3doctor.searchlight.widgets

import android.Manifest
import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.IntentFilter
import android.view.View
import androidx.core.content.ContextCompat
import io.github.iamth3doctor.searchlight.calendar.CalendarEvents
import io.github.iamth3doctor.searchlight.ui.Actions
import io.github.iamth3doctor.searchlight.ui.Permissions
import android.appwidget.AppWidgetHostView
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProviderInfo
import android.content.ComponentName
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.os.UserHandle
import android.util.Log
import android.util.SizeF
import android.widget.Toast
import io.github.iamth3doctor.searchlight.R
import io.github.iamth3doctor.searchlight.data.Prefs
import io.github.iamth3doctor.searchlight.searchlight
import io.github.iamth3doctor.searchlight.ui.Posture
import kotlin.math.roundToInt

/**
 * Real Android widgets on a free-placement grid above the home card.
 *
 * Positions are stored as grid cells ([GridSpec]); [WidgetGridView] turns them into pixels.
 * Folded and unfolded (7 columns) each have their own stored layout: arranging widgets in one
 * never moves them in the other. A widget that's only been placed in one gets the first free
 * spot in the other the first time that one is shown. If the grid changes size within a
 * posture, stored positions are re-fitted for display only.
 *
 * Add flow (the same one the stock launcher uses):
 *   picker → allocate id → bind (asks you once: "Allow Searchlight to create widgets") →
 *   the widget's own configure screen, if it has one → first free space that fits its span.
 */
class WidgetController(
    private val activity: Activity,
    private val grid: WidgetGridView,
    private val prefs: Prefs,
    private val onEditModeChanged: (Boolean) -> Unit,
    private val calendarEvents: CalendarEvents,
    /** Shades a built-in widget's texts for the current glass level (see MainActivity.applyGlassShadows). */
    private val decorate: (View) -> Unit = {},
) : WidgetGridView.Listener {
    private val manager = AppWidgetManager.getInstance(activity)
    private val host = SearchlightWidgetHost(activity.applicationContext, HOST_ID)
    private val views = HashMap<Int, View>()
    private val reportedSizes = HashMap<Int, Pair<Int, Int>>()
    private val density = activity.resources.displayMetrics.density

    /** An id allocated for a widget that's still going through bind/configure. */
    var pendingId: Int = AppWidgetManager.INVALID_APPWIDGET_ID

    val editing get() = grid.editMode

    /** Which layout is showing; set on start and whenever the device folds or unfolds. */
    var posture: Posture = Posture.FOLDED
        set(value) {
            if (field == value) return
            field = value
            exitEditMode()
            grid.unfolded = value == Posture.UNFOLDED // re-measures, then renders that layout
        }

    private val unfolded get() = posture == Posture.UNFOLDED

    /** This posture's stored layout. */
    private var layout: List<GridSpec>
        get() = if (unfolded) prefs.widgetGridUnfolded else prefs.widgetGrid
        set(value) {
            if (unfolded) prefs.widgetGridUnfolded = value else prefs.widgetGrid = value
        }

    private val otherLayout get() = if (unfolded) prefs.widgetGrid else prefs.widgetGridUnfolded

    init {
        grid.listener = this
        host.onProvidersChanged = ::refreshProviders
        migrateFromStack()
    }

    /**
     * An app with widgets was installed, updated or removed: rebuild the views whose provider
     * changed (or vanished) instead of leaving them blank or stale; render() drops widgets whose
     * app is gone.
     */
    private fun refreshProviders() {
        for (id in views.keys.toList()) {
            val now = manager.getAppWidgetInfo(id)
            if (BuiltInWidget.isBuiltIn(id)) continue
            val shown = (views[id] as? AppWidgetHostView)?.appWidgetInfo
            if (now == null || shown == null || now.provider != shown.provider || now.initialLayout != shown.initialLayout) {
                views.remove(id)
                reportedSizes.remove(id)
            }
        }
        render()
    }

    /**
     * A widget an app asked to pin ("Add to home screen"), already bound: place it like a new
     * one, once the grid has been measured (on a cold start it hasn't yet).
     */
    fun placePinned(id: Int) {
        if (grid.measuredUnfolded == null) pendingPin = id else place(id)
    }

    private var pendingPin = AppWidgetManager.INVALID_APPWIDGET_ID

    fun start() {
        calendarEvents.stopWatching(calendarWatch)
        calendarWatch = calendarEvents.watch(::calendarDataChanged)
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_TIME_TICK) // the Calendar widget's live labels, once a minute
            addAction(Intent.ACTION_DATE_CHANGED)
            addAction(Intent.ACTION_TIME_CHANGED)
            addAction(Intent.ACTION_TIMEZONE_CHANGED)
        }
        ContextCompat.registerReceiver(activity, dateReceiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
        try {
            host.startListening()
        } catch (e: Exception) {
            Log.w(TAG, "startListening failed", e)
        }
        // Widgets may have changed (or been uninstalled) while we weren't listening.
        render()
    }

    fun stop() {
        exitEditMode()
        calendarEvents.stopWatching(calendarWatch)
        calendarWatch = null
        grid.removeCallbacks(refreshCalendarsNow)
        try { activity.unregisterReceiver(dateReceiver) } catch (e: Exception) { /* not registered */ }
        try {
            host.stopListening()
        } catch (e: Exception) {
            Log.w(TAG, "stopListening failed", e)
        }
    }

    fun exitEditMode() = grid.setEditMode(false)

    // ------------------------------------------------------------------ built-in widgets

    /** Which built-in widget [id] is (ids placed before there was more than one are Calendars). */
    private fun builtInType(id: Int): BuiltInWidget =
        BuiltInWidget.fromKey(prefs.builtInTypes[id]) ?: BuiltInWidget.CALENDAR

    /** Every built-in widget on the grid (frosted glass surfaces). */
    fun builtInViews(): List<View> = views.values.filter { it is CalendarWidgetView || it is WeatherWidgetView || it is WeatherForecastWidgetView }

    /** The 3-day and today Weather widgets on the grid, live. */
    fun forecastViews(): List<WeatherForecastWidgetView> = views.values.filterIsInstance<WeatherForecastWidgetView>()

    /** The Weather widgets on the grid, live. */
    fun weatherViews(): List<WeatherWidgetView> = views.values.filterIsInstance<WeatherWidgetView>()

    /** The Sponge Weather widgets on the grid, live. */
    fun spongeViews(): List<SpongeWeatherWidgetView> = views.values.filterIsInstance<SpongeWeatherWidgetView>()

    /** The Calendar widgets on the grid (either posture), live. */
    fun calendarViews(): List<CalendarWidgetView> = views.values.filterIsInstance<CalendarWidgetView>()

    /** Returning home, calendar access granted, or the date changed: every Calendar widget reloads. */
    fun refreshCalendars() {
        calendarViews().forEach { it.refresh() }
        stickyNoteViews().forEach { it.refresh() }
    }

    /** The Sticky notes on the grid (either posture), live. */
    fun stickyNoteViews(): List<StickyNoteWidgetView> = views.values.filterIsInstance<StickyNoteWidgetView>()

    /** A minute went by (while home is showing): live labels move on. */
    fun tickCalendars() {
        calendarViews().forEach { it.tick() }
        stickyNoteViews().forEach { it.tick() }
    }

    private val refreshCalendarsNow = Runnable { refreshCalendars() }

    /** This home screen's own watch on calendar data (see CalendarEvents.watch). */
    private var calendarWatch: Any? = null

    /** Calendar data changes come in bursts (a sync): one reload once they settle. */
    private fun calendarDataChanged() {
        grid.removeCallbacks(refreshCalendarsNow)
        grid.postDelayed(refreshCalendarsNow, CALENDAR_SETTLE_MS)
    }

    private val dateReceiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context, intent: Intent) {
            if (intent.action == Intent.ACTION_TIME_TICK) tickCalendars() else refreshCalendars()
        }
    }

    /**
     * "Allow" in a Calendar widget: Android's permission dialog, or, once it has been turned down
     * for good (Android won't show it again), Searchlight's page in Settings.
     */
    private fun requestCalendarPermission() {
        calendarEvents.permissionRequests++
        val p = Manifest.permission.READ_CALENDAR
        if (prefs.calendarPermissionAsked && !activity.shouldShowRequestPermissionRationale(p)) {
            Permissions.openAppDetails(activity)
            return
        }
        prefs.calendarPermissionAsked = true
        activity.requestPermissions(arrayOf(p), REQUEST_CALENDAR_PERMISSION)
    }

    /** Places a built-in widget (from the picker) in the first free space that fits it. */
    private fun placeBuiltIn(type: BuiltInWidget) {
        val id = BuiltInWidget.newId(prefs.widgetGrid + prefs.widgetGridUnfolded)
        prefs.builtInTypes = prefs.builtInTypes + (id to type.key)
        val (w, h) = type.defaultCols.coerceAtMost(grid.cols) to type.defaultRows.coerceAtMost(grid.rows)
        val (minW, minH) = minSpan(id)
        val spot = WidgetGrid.place(grid.placedSpecs(), id, w, h, minW, minH, grid.cols, grid.rows)
        if (spot == null) {
            Toast.makeText(activity, R.string.widget_no_room, Toast.LENGTH_LONG).show()
            return
        }
        layout = WidgetGrid.upsert(layout, spot)
        render()
        // A new Weather widget: fresh weather now (the last reading shows meanwhile).
        if (type.isWeather) activity.searchlight.weather.refresh()
    }

    /** The Calendar widget splits month | agenda from three cells wide; narrower, it stacks them. */
    private fun arrange(v: View, spec: GridSpec) {
        if (v is CalendarWidgetView) v.stacked = spec.colSpan < SPLIT_MIN_COLS
        if (v is WeatherWidgetView) v.size = WeatherWidgetView.sizeFor(spec.colSpan, spec.rowSpan)
    }

    /** Add / details / edit / delete for Calendar widgets' events (set by the home screen). */
    var eventActions: CalendarWidgetView.EventActions? = null
        set(value) {
            field = value
            calendarViews().forEach { it.actions = value }
        }

    private fun builtInView(id: Int): View = when (builtInType(id)) {
        BuiltInWidget.WEATHER -> WeatherWidgetView(activity, activity.searchlight.weather).also { v ->
            v.onLongPress = { grid.enterEditModeFromLongPress() }
            v.onOpen = { if (!grid.editMode) io.github.iamth3doctor.searchlight.weatherapp.WeatherActivity.open(activity) }
            v.onOpenAlert = { if (!grid.editMode) io.github.iamth3doctor.searchlight.weatherapp.WeatherActivity.open(activity, alert = true) }
        }
        BuiltInWidget.WEATHER_3DAY -> forecastView(WeatherForecastWidgetView.Style.THREE_DAYS)
        BuiltInWidget.WEATHER_DAY -> forecastView(WeatherForecastWidgetView.Style.DAY)
        BuiltInWidget.CALENDAR -> calendarView()
        BuiltInWidget.STICKY_NOTE -> stickyNoteView(id)
        BuiltInWidget.SPONGE_WEATHER -> SpongeWeatherWidgetView(activity, activity.searchlight.weather).also { v ->
            v.onLongPress = { grid.enterEditModeFromLongPress() }
            v.onOpen = { if (!grid.editMode) io.github.iamth3doctor.searchlight.weatherapp.WeatherActivity.open(activity) }
        }
    }

    private fun forecastView(style: WeatherForecastWidgetView.Style): View =
        WeatherForecastWidgetView(activity, activity.searchlight.weather, style).also { v ->
            v.onLongPress = { grid.enterEditModeFromLongPress() }
            v.onOpen = { if (!grid.editMode) io.github.iamth3doctor.searchlight.weatherapp.WeatherActivity.open(activity) }
        }

    private fun stickyNoteView(id: Int): View =
        // Each note keeps its own small tilt, one way or the other, as if stuck on by hand.
        StickyNoteWidgetView(activity, calendarEvents, tiltDeg = if (id % 2 == 0) -1.6f else 1.3f).also { v ->
            v.onLongPress = { grid.enterEditModeFromLongPress() }
            v.onRequestPermission = { if (!grid.editMode) requestCalendarPermission() }
            v.onOpenToday = { now -> if (!grid.editMode) Actions.openCalendarAt(activity, now) }
            v.onOpenEvent = { e -> if (!grid.editMode) Actions.openEvent(activity, e.eventId, e.begin, e.end) }
            v.refresh()
        }

    private fun calendarView(): View = CalendarWidgetView(activity, calendarEvents).also { v ->
        v.onLongPress = { grid.enterEditModeFromLongPress() }
        v.onRequestPermission = ::requestCalendarPermission
        v.onContentChanged = decorate
        v.actions = eventActions
        v.refresh()
    }

    /** Frees ids the system still has for us but that aren't on the grid (e.g. an add that was abandoned). */
    fun cleanUpOrphans() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val placed = (prefs.widgetGrid + prefs.widgetGridUnfolded).mapTo(HashSet()) { it.id }
        host.appWidgetIds.filter { it !in placed && it != pendingId }.forEach { host.deleteAppWidgetId(it) }
    }

    /** One time: the old single-column stack becomes full-width rows on the grid. */
    private fun migrateFromStack() {
        val legacy = prefs.takeLegacyWidgetStack() ?: return
        if (prefs.widgetGrid.isNotEmpty()) return
        prefs.widgetGrid = WidgetGrid.fromStack(legacy, grid.cols, grid.rows, cellHeightDp = 80f)
    }

    // ------------------------------------------------------------------ rendering

    fun render() {
        // The app behind a widget was uninstalled: take it off both layouts.
        val gone = (prefs.widgetGrid + prefs.widgetGridUnfolded).map { it.id }.distinct()
            .filter { !BuiltInWidget.isBuiltIn(it) && manager.getAppWidgetInfo(it) == null }
        if (gone.isNotEmpty()) {
            gone.forEach { id ->
                host.deleteAppWidgetId(id)
                views.remove(id)
            }
            prefs.widgetGrid = prefs.widgetGrid.filter { it.id !in gone }
            prefs.widgetGridUnfolded = prefs.widgetGridUnfolded.filter { it.id !in gone }
        }
        var current = layout
        // Widgets so far only arranged in the other posture get a spot here: only once the
        // grid has been measured for this posture, so they're placed on the right grid.
        if (grid.measuredUnfolded == unfolded) {
            val arranged = WidgetGrid.withMissing(current, otherLayout, grid.cols, grid.rows)
            if (arranged.size != current.size) {
                layout = arranged
                current = arranged
            }
        }
        val fit = WidgetGrid.fitToGrid(current, grid.cols, grid.rows)
        // Tell new widgets their size before their first layout, so they inflate the right
        // layout for it from the start (layout then reports the exact size).
        for (spec in fit.shown) if (spec.id !in reportedSizes && !BuiltInWidget.isBuiltIn(spec.id)) reportCells(spec)
        grid.setWidgets(fit.shown.mapNotNull { spec -> viewFor(spec.id)?.let { arrange(it, spec); it to spec } })
    }

    private fun viewFor(id: Int): View? {
        views[id]?.let { return it }
        if (BuiltInWidget.isBuiltIn(id)) return builtInView(id).also { views[id] = it }
        val info = manager.getAppWidgetInfo(id) ?: return null
        return host.createView(activity, id, info).also { v ->
            (v as? LongPressWidgetHostView)?.onLongPress = { grid.enterEditModeFromLongPress() }
            // Tell the widget its real size whenever its cell span (or the cell size) changes.
            v.addOnLayoutChangeListener { _, l, t, r, b, _, _, _, _ -> reportSize(id, v, r - l, b - t) }
            views[id] = v
        }
    }

    private fun reportCells(spec: GridSpec) {
        val w = (grid.cellWidthDp * spec.colSpan).roundToInt()
        val h = (grid.cellHeightDp * spec.rowSpan).roundToInt()
        if (w <= 0 || h <= 0) return
        reportedSizes[spec.id] = w to h
        val options = Bundle().apply {
            putInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, w)
            putInt(AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH, w)
            putInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, h)
            putInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, h)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                putParcelableArrayList(AppWidgetManager.OPTION_APPWIDGET_SIZES, arrayListOf(SizeF(w.toFloat(), h.toFloat())))
            }
        }
        try {
            manager.updateAppWidgetOptions(spec.id, options)
        } catch (e: Exception) {
            Log.w(TAG, "Couldn't send size to widget ${spec.id}", e)
        }
    }

    private fun reportSize(id: Int, view: AppWidgetHostView, wPx: Int, hPx: Int) {
        if (wPx <= 0 || hPx <= 0) return
        val w = (wPx / density).roundToInt()
        val h = (hPx / density).roundToInt()
        if (reportedSizes[id] == w to h) return
        reportedSizes[id] = w to h
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            view.updateAppWidgetSize(Bundle(), listOf(SizeF(w.toFloat(), h.toFloat())))
        } else {
            @Suppress("DEPRECATION")
            view.updateAppWidgetSize(null, w, h, w, h)
        }
    }

    // ------------------------------------------------------------------ grid callbacks

    override fun onEditModeChanged(editing: Boolean) = onEditModeChanged.invoke(editing)

    override fun onGridSizeChanged(cols: Int, rows: Int) {
        if (pendingPin != AppWidgetManager.INVALID_APPWIDGET_ID) {
            val id = pendingPin
            pendingPin = AppWidgetManager.INVALID_APPWIDGET_ID
            place(id) // renders
        } else {
            render()
        }
    }

    /** A move or resize was dropped on free cells: that's now the stored position. */
    override fun onCommit(spec: GridSpec) {
        layout = WidgetGrid.upsert(layout, spec)
        views[spec.id]?.let { arrange(it, spec) }
    }

    override fun onRemove(id: Int) {
        prefs.widgetGrid = WidgetGrid.remove(prefs.widgetGrid, id)
        prefs.widgetGridUnfolded = WidgetGrid.remove(prefs.widgetGridUnfolded, id)
        if (!BuiltInWidget.isBuiltIn(id)) host.deleteAppWidgetId(id) else prefs.builtInTypes = prefs.builtInTypes - id
        views.remove(id)
        reportedSizes.remove(id)
        render()
        Toast.makeText(activity, R.string.widget_removed, Toast.LENGTH_SHORT).show()
    }

    override fun resizable(id: Int): Pair<Boolean, Boolean> {
        if (BuiltInWidget.isBuiltIn(id)) return if (builtInType(id).fixedSize) false to false else true to true
        val mode = manager.getAppWidgetInfo(id)?.resizeMode ?: return false to false
        return (mode and AppWidgetProviderInfo.RESIZE_HORIZONTAL != 0) to (mode and AppWidgetProviderInfo.RESIZE_VERTICAL != 0)
    }

    override fun minSpan(id: Int): Pair<Int, Int> {
        if (BuiltInWidget.isBuiltIn(id)) {
            val (wRes, hRes) = when (builtInType(id)) {
                BuiltInWidget.WEATHER -> R.dimen.size_weather_min_width to R.dimen.size_weather_min_height
                BuiltInWidget.WEATHER_3DAY -> R.dimen.size_weather_3day_min_width to R.dimen.size_weather_3day_min_height
                BuiltInWidget.WEATHER_DAY -> R.dimen.size_weather_day_min_width to R.dimen.size_weather_day_min_height
                BuiltInWidget.CALENDAR -> R.dimen.size_cal_min_width to R.dimen.size_cal_min_height
                // Fixed at 2 × 2.
                BuiltInWidget.STICKY_NOTE -> return BuiltInWidget.STICKY_NOTE.defaultCols.coerceAtMost(grid.cols) to
                    BuiltInWidget.STICKY_NOTE.defaultRows.coerceAtMost(grid.rows)
                BuiltInWidget.SPONGE_WEATHER -> return BuiltInWidget.SPONGE_WEATHER.defaultCols.coerceAtMost(grid.cols) to
                    BuiltInWidget.SPONGE_WEATHER.defaultRows.coerceAtMost(grid.rows)
            }
            return WidgetGrid.spanFor(activity.resources.getDimension(wRes) / density, grid.cellWidthDp, grid.cols) to
                WidgetGrid.spanFor(activity.resources.getDimension(hRes) / density, grid.cellHeightDp, grid.rows)
        }
        val info = manager.getAppWidgetInfo(id) ?: return 1 to 1
        val (canH, canV) = resizable(id)
        val wPx = if (canH && info.minResizeWidth > 0) info.minResizeWidth else info.minWidth
        val hPx = if (canV && info.minResizeHeight > 0) info.minResizeHeight else info.minHeight
        return WidgetGrid.spanFor(wPx / density, grid.cellWidthDp, grid.cols) to
            WidgetGrid.spanFor(hPx / density, grid.cellHeightDp, grid.rows)
    }

    // ------------------------------------------------------------------ add flow

    /**
     * Opens the widget picker (only [pkg]'s widgets, in [user]'s profile, when given); the chosen
     * widget lands in the first free space that fits it.
     */
    fun beginAdd(pkg: String? = null, user: UserHandle? = null) {
        val intent = Intent(activity, WidgetPickerActivity::class.java)
        if (pkg != null) {
            intent.putExtra(WidgetPickerActivity.EXTRA_FILTER_PACKAGE, pkg).putExtra(WidgetPickerActivity.EXTRA_FILTER_USER, user)
        }
        @Suppress("DEPRECATION")
        activity.startActivityForResult(intent, REQUEST_PICK)
    }

    /** @return true if the result belonged to the widget flow. */
    fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?): Boolean {
        when (requestCode) {
            REQUEST_PICK -> {
                if (resultCode != Activity.RESULT_OK || data == null) return true
                BuiltInWidget.fromKey(data.getStringExtra(WidgetPickerActivity.EXTRA_BUILTIN))?.let {
                    placeBuiltIn(it)
                    return true
                }
                val provider = data.getParcelableExtraCompat<ComponentName>(WidgetPickerActivity.EXTRA_PROVIDER) ?: return true
                val profile = data.getParcelableExtraCompat<UserHandle>(WidgetPickerActivity.EXTRA_PROFILE)
                bind(provider, profile)
            }
            REQUEST_BIND -> if (resultCode == Activity.RESULT_OK) configureOrPlace(pendingId) else abandon()
            REQUEST_CONFIGURE -> if (resultCode == Activity.RESULT_OK) place(pendingId) else abandon()
            else -> return false
        }
        return true
    }

    private fun bind(provider: ComponentName, profile: UserHandle?) {
        val id = host.allocateAppWidgetId()
        pendingId = id
        val bound = try {
            manager.bindAppWidgetIdIfAllowed(id, profile ?: android.os.Process.myUserHandle(), provider, null)
        } catch (e: Exception) {
            false
        }
        if (bound) {
            configureOrPlace(id)
        } else {
            // Android asks you once whether Searchlight may host widgets ("Always allow").
            val intent = Intent(AppWidgetManager.ACTION_APPWIDGET_BIND)
                .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id)
                .putExtra(AppWidgetManager.EXTRA_APPWIDGET_PROVIDER, provider)
            if (profile != null) intent.putExtra(AppWidgetManager.EXTRA_APPWIDGET_PROVIDER_PROFILE, profile)
            @Suppress("DEPRECATION")
            activity.startActivityForResult(intent, REQUEST_BIND)
        }
    }

    private fun configureOrPlace(id: Int) {
        val info = manager.getAppWidgetInfo(id) ?: return abandon()
        val optional = Build.VERSION.SDK_INT >= Build.VERSION_CODES.P &&
            info.widgetFeatures and AppWidgetProviderInfo.WIDGET_FEATURE_CONFIGURATION_OPTIONAL != 0
        if (info.configure == null || optional) {
            place(id)
            return
        }
        try {
            host.startAppWidgetConfigureActivityForResult(activity, id, 0, REQUEST_CONFIGURE, null)
        } catch (e: Exception) {
            Log.w(TAG, "Configure screen failed; placing anyway", e)
            place(id)
        }
    }

    private fun place(id: Int) {
        pendingId = AppWidgetManager.INVALID_APPWIDGET_ID
        val info = manager.getAppWidgetInfo(id) ?: return
        val (w, h) = defaultSpan(info)
        val (minW, minH) = minSpan(id)
        val spot = WidgetGrid.place(grid.placedSpecs(), id, w, h, minW, minH, grid.cols, grid.rows)
        if (spot == null) {
            host.deleteAppWidgetId(id)
            Toast.makeText(activity, R.string.widget_no_room, Toast.LENGTH_LONG).show()
            return
        }
        layout = WidgetGrid.upsert(layout, spot)
        render()
    }

    private fun abandon() {
        if (pendingId != AppWidgetManager.INVALID_APPWIDGET_ID) host.deleteAppWidgetId(pendingId)
        pendingId = AppWidgetManager.INVALID_APPWIDGET_ID
    }

    /** The span a widget asks for: its declared target cells (Android 12+), else its minimum size. */
    private fun defaultSpan(info: AppWidgetProviderInfo): Pair<Int, Int> {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && info.targetCellWidth > 0 && info.targetCellHeight > 0) {
            return info.targetCellWidth.coerceAtMost(grid.cols) to info.targetCellHeight.coerceAtMost(grid.rows)
        }
        return WidgetGrid.spanFor(info.minWidth / density, grid.cellWidthDp, grid.cols) to
            WidgetGrid.spanFor(info.minHeight / density, grid.cellHeightDp, grid.rows)
    }

    private inline fun <reified T : android.os.Parcelable> Intent.getParcelableExtraCompat(key: String): T? =
        if (Build.VERSION.SDK_INT >= 33) getParcelableExtra(key, T::class.java)
        else @Suppress("DEPRECATION") getParcelableExtra(key)

    companion object {
        private const val TAG = "Widgets"
        const val HOST_ID = 0x5EA2
        const val REQUEST_PICK = 101
        const val REQUEST_BIND = 102
        const val REQUEST_CONFIGURE = 103
        const val REQUEST_CALENDAR_PERMISSION = 104
        private const val CALENDAR_SETTLE_MS = 400L
        const val SPLIT_MIN_COLS = 3
    }
}
