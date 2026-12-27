package io.github.iamth3doctor.searchlight.ui

import android.app.Activity
import android.content.Context
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.InsetDrawable
import android.graphics.drawable.RippleDrawable
import android.graphics.drawable.StateListDrawable
import android.os.Bundle
import android.text.Editable
import android.text.InputType
import android.text.TextUtils
import android.text.TextWatcher
import android.util.TypedValue
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.accessibility.AccessibilityNodeInfo
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.Switch
import android.widget.TextView
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import io.github.iamth3doctor.searchlight.R
import io.github.iamth3doctor.searchlight.data.Prefs
import java.text.Normalizer

/**
 * Material 3 building blocks for the settings screens, drawn in a [SettingsScheme]: type scale,
 * switches, segmented buttons, sliders, outlined fields, buttons and list rows.
 */
class SettingsKit(val context: Context, val s: SettingsScheme) {

    fun dp(v: Float): Int = (v * context.resources.displayMetrics.density + 0.5f).toInt()

    // ---- type scale (sp: follows the system font size) ----

    enum class Font(val sp: Float, val medium: Boolean) {
        HEADLINE(28f, false), TITLE_LARGE(22f, false), TITLE_MEDIUM(16f, true), TITLE_SMALL(14f, true),
        BODY_LARGE(16f, false), BODY_MEDIUM(14f, false), LABEL_LARGE(14f, true), LABEL_MEDIUM(12f, true),
    }

    fun text(font: Font, color: Int, value: CharSequence? = null): TextView = TextView(context).apply {
        style(this, font, color)
        if (value != null) text = value
    }

    fun style(tv: TextView, font: Font, color: Int) {
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, font.sp)
        tv.setTextColor(color)
        tv.typeface = Typeface.create(tv.typeface, if (font.medium) 500 else 400, false)
        tv.includeFontPadding = true
    }

    // ---- shapes ----

    fun rounded(color: Int, radiusDp: Float, stroke: Int = 0, strokeColor: Int = 0) = GradientDrawable().apply {
        setColor(color)
        cornerRadius = dp(radiusDp).toFloat()
        if (stroke > 0) setStroke(stroke, strokeColor)
    }

    /** A ripple in on-surface at M3's pressed opacity, over [content], clipped to [mask]. */
    fun ripple(content: Drawable?, mask: Drawable? = ColorDrawable(0xFFFFFFFF.toInt())) =
        RippleDrawable(ColorStateList.valueOf(SettingsScheme.alpha(s.onSurface, 0.12f)), content, mask)

    // ---- controls ----

    /**
     * An M3 switch: a 52×32dp track, filled primary when on (with an on-primary 24dp handle),
     * outlined when off (a 16dp outline-colored handle). Its row takes the tap.
     */
    fun switch(checked: Boolean): Switch = Switch(context).apply {
        val track = StateListDrawable().apply {
            addState(intArrayOf(android.R.attr.state_checked), rounded(s.primary, 16f).apply { setSize(dp(52f), dp(32f)) })
            addState(intArrayOf(), rounded(s.surfaceContainerHighest, 16f, dp(2f), s.outline).apply { setSize(dp(52f), dp(32f)) })
        }
        fun handle(color: Int, size: Float) = InsetDrawable(
            GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(color); setSize(dp(size), dp(size)) },
            dp((26f - size) / 2), dp((32f - size) / 2), dp((26f - size) / 2), dp((32f - size) / 2),
        )
        val thumb = StateListDrawable().apply {
            addState(intArrayOf(android.R.attr.state_checked), handle(s.onPrimary, 24f))
            addState(intArrayOf(), handle(s.outline, 16f))
        }
        trackDrawable = track
        thumbDrawable = thumb
        trackTintList = null
        thumbTintList = null
        showText = false
        text = null
        switchMinWidth = dp(52f)
        isChecked = checked
        isFocusable = false
        isClickable = false // the row is the control
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        jumpDrawablesToCurrentState()
    }

    /**
     * M3 segmented buttons: 2–4 outlined segments in a 40dp pill (48dp touch), the selected one
     * filled secondary-container with a check.
     */
    fun segmented(labels: List<CharSequence>, selected: Int, onPick: (Int) -> Unit): LinearLayout {
        val bar = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        val r = dp(20f).toFloat()
        labels.forEachIndexed { i, label ->
            val on = i == selected
            val radii = when {
                labels.size == 1 -> floatArrayOf(r, r, r, r, r, r, r, r)
                i == 0 -> floatArrayOf(r, r, 0f, 0f, 0f, 0f, r, r)
                i == labels.lastIndex -> floatArrayOf(0f, 0f, r, r, r, r, 0f, 0f)
                else -> FloatArray(8)
            }
            val shape = GradientDrawable().apply {
                cornerRadii = radii
                setColor(if (on) s.secondaryContainer else 0)
                setStroke(dp(1f), s.outline)
            }
            val mask = GradientDrawable().apply { cornerRadii = radii; setColor(0xFFFFFFFF.toInt()) }
            val seg = text(Font.LABEL_LARGE, if (on) s.onSecondaryContainer else s.onSurface, if (on) "✓  $label" else label).apply {
                gravity = Gravity.CENTER
                isSingleLine = true
                ellipsize = TextUtils.TruncateAt.END
                setPadding(dp(8f), 0, dp(8f), 0)
                background = InsetDrawable(ripple(shape, mask), 0, dp(4f), 0, dp(4f))
                minHeight = dp(48f)
                isSelected = on
                contentDescription = label
                accessibilityDelegate = object : View.AccessibilityDelegate() {
                    override fun onInitializeAccessibilityNodeInfo(host: View, info: AccessibilityNodeInfo) {
                        super.onInitializeAccessibilityNodeInfo(host, info)
                        info.className = "android.widget.RadioButton"
                        info.isCheckable = true
                        info.isChecked = on
                    }
                }
                setOnClickListener { if (!on) onPick(i) }
            }
            bar.addView(seg, LinearLayout.LayoutParams(0, dp(48f), 1f).apply { if (i > 0) marginStart = -dp(1f) })
        }
        return bar
    }

    /** A slider in M3 colors: primary track and handle over a secondary-container track. */
    fun slider(bar: SeekBar) = bar.apply {
        progressTintList = ColorStateList.valueOf(s.primary)
        progressBackgroundTintList = ColorStateList.valueOf(s.secondaryContainer)
        progressBackgroundTintMode = android.graphics.PorterDuff.Mode.SRC_IN
        thumbTintList = ColorStateList.valueOf(s.primary)
        minimumHeight = dp(48f)
    }

    /** An outlined text field: 4dp corners, a 1dp outline (primary, 2dp, while focused). */
    fun outlined(edit: EditText) = edit.apply {
        style(this, Font.BODY_LARGE, s.onSurface)
        setHintTextColor(s.onSurfaceVariant)
        background = StateListDrawable().apply {
            addState(intArrayOf(android.R.attr.state_focused), rounded(0, 4f, dp(2f), s.primary))
            addState(intArrayOf(), rounded(0, 4f, dp(1f), s.outline))
        }
        setPadding(dp(16f), dp(14f), dp(16f), dp(14f))
        minHeight = dp(56f)
    }

    enum class ButtonStyle { FILLED, TONAL, TEXT }

    /** An M3 button: 40dp tall (48dp touch), full pill. */
    fun button(label: CharSequence, style: ButtonStyle = ButtonStyle.FILLED, onClick: () -> Unit): TextView {
        val (bg, fg) = when (style) {
            ButtonStyle.FILLED -> s.primary to s.onPrimary
            ButtonStyle.TONAL -> s.secondaryContainer to s.onSecondaryContainer
            ButtonStyle.TEXT -> 0 to s.primary
        }
        return text(Font.LABEL_LARGE, fg, label).apply {
            gravity = Gravity.CENTER
            setPadding(dp(if (style == ButtonStyle.TEXT) 12f else 24f), 0, dp(if (style == ButtonStyle.TEXT) 12f else 24f), 0)
            minHeight = dp(48f)
            minWidth = dp(48f)
            background = InsetDrawable(ripple(rounded(bg, 20f), rounded(0xFFFFFFFF.toInt(), 20f)), 0, dp(4f), 0, dp(4f))
            isClickable = true
            isFocusable = true
            setOnClickListener { onClick() }
        }
    }

    fun icon(res: Int, color: Int, sizeDp: Float = 24f) = ImageView(context).apply {
        setImageResource(res)
        imageTintList = ColorStateList.valueOf(color)
        layoutParams = LinearLayout.LayoutParams(dp(sizeDp), dp(sizeDp))
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    /** A 48dp round icon button. */
    fun iconButton(res: Int, description: CharSequence, color: Int = s.onSurfaceVariant, onClick: () -> Unit) = ImageButton(context).apply {
        setImageResource(res)
        imageTintList = ColorStateList.valueOf(color)
        contentDescription = description
        background = ripple(null, GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(0xFFFFFFFF.toInt()) })
        scaleType = ImageView.ScaleType.CENTER
        layoutParams = LinearLayout.LayoutParams(dp(48f), dp(48f))
        setOnClickListener { onClick() }
    }
}

/**
 * A settings screen in Material 3: a large top app bar that collapses into a small one as the
 * page scrolls, a search field that filters every setting by name and keyword (and jumps to
 * the first on Search), and the [Section]s, each a label over grouped cards of rows. Wide
 * enough (600dp+, the inner display), it's two panes: the sections listed on the left, the
 * chosen one on the right; narrower (the cover display), one column.
 */
class SettingsPage(private val activity: Activity, val kit: SettingsKit, private val title: CharSequence) {

    private val s = kit.s
    private fun dp(v: Float) = kit.dp(v)

    val twoPane: Boolean = activity.resources.configuration.screenWidthDp >= 600 &&
        activity.resources.configuration.orientation != Configuration.ORIENTATION_UNDEFINED

    val sections = ArrayList<Section>()
    private var selected: Section? = null
    private var query = ""

    val root = FrameLayout(activity).apply { setBackgroundColor(s.surface) }
    private val scroll = ScrollView(activity).apply { isFillViewport = true; clipToPadding = false }
    private val column = MaxWidthLinearLayout(activity).apply {
        orientation = LinearLayout.VERTICAL
        maxWidthPx = dp(if (twoPane) 840f else 640f)
    }
    private val topSpace = View(activity)
    private val bigTitle = kit.text(SettingsKit.Font.HEADLINE, s.onSurface, title).apply {
        setPadding(dp(16f), dp(20f), dp(16f), dp(20f))
        isAccessibilityHeading = true
        maxLines = 2
        ellipsize = TextUtils.TruncateAt.END
    }
    private val searchBox = EditText(activity)
    private val clear = kit.iconButton(R.drawable.ic_close, activity.getString(R.string.settings_search_clear)) { searchBox.setText("") }
    private val empty = kit.text(SettingsKit.Font.BODY_LARGE, s.onSurfaceVariant).apply {
        gravity = Gravity.CENTER
        setPadding(dp(24f), dp(48f), dp(24f), dp(48f))
        visibility = View.GONE
    }
    private val sectionsBox = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }

    private val bar = LinearLayout(activity).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setBackgroundColor(s.surface)
    }
    private val smallTitle = kit.text(SettingsKit.Font.TITLE_LARGE, s.onSurface, title).apply {
        isSingleLine = true
        ellipsize = TextUtils.TruncateAt.END
        alpha = 0f
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    private val nav = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(12f), dp(8f), dp(12f), dp(16f)) }
    private val navScroll = ScrollView(activity).apply { clipToPadding = false }
    private val navItems = HashMap<Section, TextView>()
    private var insetTop = 0
    private var insetBottom = 0

    init {
        // The search field: an M3 search bar, a 56dp pill in surface-container-high.
        searchBox.apply {
            kit.style(this, SettingsKit.Font.BODY_LARGE, s.onSurface)
            setHintTextColor(s.onSurfaceVariant)
            hint = activity.getString(R.string.settings_search_hint)
            background = null
            isSingleLine = true
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            imeOptions = EditorInfo.IME_ACTION_SEARCH
            setPadding(0, 0, 0, 0)
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(t: CharSequence?, a: Int, b: Int, c: Int) = Unit
                override fun onTextChanged(t: CharSequence?, a: Int, b: Int, c: Int) = Unit
                override fun afterTextChanged(e: Editable?) { setQuery(e?.toString().orEmpty()) }
            })
            setOnEditorActionListener { _, action, event ->
                if (action == EditorInfo.IME_ACTION_SEARCH || event?.keyCode == KeyEvent.KEYCODE_ENTER) { jumpToFirst(); true } else false
            }
        }
        clear.visibility = View.GONE
        val searchBar = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = kit.rounded(s.surfaceContainerHigh, 28f)
            minimumHeight = dp(56f)
            setPadding(dp(16f), 0, dp(4f), 0)
            addView(kit.icon(R.drawable.ic_search, s.onSurfaceVariant))
            addView(searchBox, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = dp(16f) })
            addView(clear)
            setOnClickListener { searchBox.requestFocus(); showKeyboard() }
        }

        column.addView(topSpace, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0))
        column.addView(bigTitle)
        column.addView(searchBar, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            marginStart = dp(16f); marginEnd = dp(16f); bottomMargin = dp(8f)
        })
        column.addView(empty)
        column.addView(sectionsBox)
        scroll.addView(column, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER_HORIZONTAL))

        // The small top app bar: back, and the title once the big one has scrolled away.
        bar.addView(kit.iconButton(R.drawable.ic_arrow_back, activity.getString(R.string.settings_back), s.onSurface) { activity.onBackPressed() }.apply {
            (layoutParams as LinearLayout.LayoutParams).marginStart = dp(4f)
        })
        bar.addView(smallTitle, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = dp(8f); marginEnd = dp(16f) })

        if (twoPane) {
            navScroll.addView(nav)
            val panes = LinearLayout(activity).apply { orientation = LinearLayout.HORIZONTAL }
            panes.addView(navScroll, LinearLayout.LayoutParams(dp(300f), ViewGroup.LayoutParams.MATCH_PARENT))
            panes.addView(scroll, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f))
            root.addView(panes, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        } else {
            root.addView(scroll, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        }
        root.addView(bar, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP))

        scroll.setOnScrollChangeListener { _, _, y, _, _ -> collapse(y) }
        ViewCompat.setOnApplyWindowInsetsListener(root) { _, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            val ime = insets.getInsets(WindowInsetsCompat.Type.ime())
            insetTop = bars.top
            insetBottom = maxOf(bars.bottom, ime.bottom)
            root.setPadding(bars.left, 0, bars.right, 0)
            layoutInsets()
            insets
        }
        layoutInsets()
    }

    private fun layoutInsets() {
        val barHeight = dp(64f)
        bar.setPadding(0, insetTop, 0, 0)
        bar.minimumHeight = insetTop + barHeight
        if (twoPane) {
            navScroll.setPadding(0, insetTop + barHeight, 0, insetBottom)
            topSpace.layoutParams.height = insetTop + barHeight
        } else {
            topSpace.layoutParams.height = insetTop + barHeight
        }
        scroll.setPadding(0, 0, 0, insetBottom + dp(24f))
        topSpace.requestLayout()
    }

    /** The large title scrolls away; the small one fades in and the bar takes on its scrolled color. */
    private fun collapse(y: Int) {
        val from = bigTitle.top + bigTitle.height * 0.4f - topSpace.height
        val f = ((y - from) / (bigTitle.height * 0.4f).coerceAtLeast(1f)).coerceIn(0f, 1f)
        smallTitle.alpha = f
        val tint = (y / dp(24f).toFloat()).coerceIn(0f, 1f)
        bar.setBackgroundColor(SettingsScheme.mix(s.surface, s.surfaceContainer, tint))
    }

    private fun showKeyboard() {
        activity.getSystemService(InputMethodManager::class.java)?.showSoftInput(searchBox, 0)
    }

    // ------------------------------------------------------------------ sections

    fun section(key: String, title: CharSequence, icon: Int): Section {
        val sec = Section(key, title, icon)
        sections += sec
        sectionsBox.addView(sec.view)
        if (twoPane) {
            val item = kit.text(SettingsKit.Font.LABEL_LARGE, s.onSurfaceVariant, title).apply {
                gravity = Gravity.CENTER_VERTICAL
                minHeight = dp(56f)
                setPadding(dp(16f), 0, dp(24f), 0)
                compoundDrawablePadding = dp(12f)
                setCompoundDrawablesRelativeWithIntrinsicBounds(activity.getDrawable(icon)?.mutate(), null, null, null)
                isSingleLine = true
                ellipsize = TextUtils.TruncateAt.END
                setOnClickListener { select(sec) }
            }
            navItems[sec] = item
            nav.addView(item, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(2f) })
            if (selected == null) selected = sec
        }
        return sec
    }

    fun section(key: String): Section? = sections.firstOrNull { it.key == key }

    /** Two panes: [sec] shown on the right, highlighted on the left. */
    fun select(sec: Section) {
        selected = sec
        if (query.isNotEmpty()) searchBox.setText("") else apply()
        scroll.scrollTo(0, 0)
    }

    private fun paintNav() {
        for ((sec, item) in navItems) {
            val on = sec == selected && query.isEmpty()
            item.setTextColor(if (on) s.onSecondaryContainer else s.onSurfaceVariant)
            item.compoundDrawablesRelative[0]?.setTint(if (on) s.onSecondaryContainer else s.onSurfaceVariant)
            item.background = kit.ripple(kit.rounded(if (on) s.secondaryContainer else 0, 28f), kit.rounded(0xFFFFFFFF.toInt(), 28f))
            item.isSelected = on
        }
    }

    // ------------------------------------------------------------------ search

    private fun setQuery(q: String) {
        val clean = q.trim()
        clear.visibility = if (q.isEmpty()) View.GONE else View.VISIBLE
        if (clean == query) return
        query = clean
        apply()
    }

    /** Re-reads what's shown: after a filter change, or rows changed (a list rebuilt, a row hidden). */
    fun apply() {
        val words = fold(query).split(' ').filter { it.isNotEmpty() }
        var any = false
        for (sec in sections) {
            val inPane = !twoPane || query.isNotEmpty() || sec == selected
            val hit = sec.filter(words)
            sec.view.visibility = if (inPane && hit) View.VISIBLE else View.GONE
            if (inPane && hit) any = true
        }
        empty.text = activity.getString(R.string.settings_search_none, query)
        empty.visibility = if (!any && query.isNotEmpty()) View.VISIBLE else View.GONE
        paintNav()
    }

    /** Search key: clear the filter and go to the first match, flashing it. */
    private fun jumpToFirst() {
        val words = fold(query).split(' ').filter { it.isNotEmpty() }
        if (words.isEmpty()) return
        val target = sections.asSequence().flatMap { it.rows() }.firstOrNull { it.shown && it.matches(words) } ?: return
        activity.getSystemService(InputMethodManager::class.java)?.hideSoftInputFromWindow(searchBox.windowToken, 0)
        searchBox.clearFocus()
        jumpTo(target)
    }

    fun jumpTo(row: Row) {
        val sec = sections.firstOrNull { row in it.rows() } ?: return
        if (twoPane) selected = sec
        if (query.isNotEmpty()) searchBox.setText("") else apply()
        row.view.post {
            var y = 0
            var v: View? = row.view
            while (v != null && v !== column) { y += v.top; v = v.parent as? View }
            scroll.smoothScrollTo(0, (y - topSpace.height - dp(24f)).coerceAtLeast(0))
            row.flash()
        }
    }

    // ------------------------------------------------------------------ state

    fun save(out: Bundle) {
        out.putInt(STATE_SCROLL, scroll.scrollY)
        out.putString(STATE_SECTION, selected?.key)
        out.putString(STATE_QUERY, searchBox.text.toString())
    }

    fun restore(state: Bundle?) {
        state ?: return
        state.getString(STATE_SECTION)?.let { k -> sections.firstOrNull { it.key == k }?.let { selected = it } }
        state.getString(STATE_QUERY)?.takeIf { it.isNotEmpty() }?.let { searchBox.setText(it) }
        apply()
        val y = state.getInt(STATE_SCROLL)
        scroll.post { scroll.scrollTo(0, y); collapse(y) }
    }

    /** Call when building's done. */
    fun ready() {
        apply()
        collapse(0)
    }

    // ------------------------------------------------------------------ the parts

    /** A section: its label (M3 list subheader, in primary) and its groups. */
    inner class Section(val key: String, val title: CharSequence, val icon: Int) {
        val view = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL; tag = "settingsSection:$key" }
        private val groups = ArrayList<Group>()
        private val header = kit.text(SettingsKit.Font.TITLE_SMALL, s.primary, title).apply {
            setPadding(dp(32f), dp(24f), dp(16f), dp(8f))
            isAccessibilityHeading = true
        }
        private val foldedTitle = fold(title.toString())

        init { view.addView(header) }

        /** A card of rows, with an optional [title] above it. */
        fun group(title: CharSequence? = null): Group {
            val g = Group(this, title)
            groups += g
            view.addView(g.view)
            return g
        }

        fun rows(): List<Row> = groups.flatMap { it.rows }

        internal fun filter(words: List<String>): Boolean {
            var any = false
            for (g in groups) if (g.filter(words, foldedTitle)) any = true
            return any || (words.isEmpty() && groups.isEmpty())
        }
    }

    /** A group: grouped M3 list items on a 16dp-cornered surface-container card, 1dp dividers between. */
    inner class Group(val section: Section, title: CharSequence?) {
        val view = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
        private val label = title?.let {
            kit.text(SettingsKit.Font.LABEL_LARGE, s.onSurfaceVariant, it).apply { setPadding(dp(32f), dp(12f), dp(16f), dp(6f)) }
        }
        val card = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            background = kit.rounded(s.surfaceContainer, 16f)
            clipToOutline = true
        }
        val rows = ArrayList<Row>()
        private val foldedLabel = fold(title?.toString().orEmpty())

        init {
            label?.let { view.addView(it) }
            view.addView(card, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                marginStart = dp(16f); marginEnd = dp(16f); topMargin = dp(if (label == null) 4f else 0f)
            })
        }

        fun clear() {
            rows.clear()
            card.removeAllViews()
        }

        fun add(row: Row): Row {
            rows += row
            card.addView(row.divider, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(1f)).apply { marginStart = dp(16f); marginEnd = dp(16f) })
            card.addView(row.view)
            return row
        }

        /** A row that opens something: title, a one-line summary (the current value), a chevron. */
        fun nav(title: CharSequence, summary: CharSequence? = null, keywords: String = "", chevron: Boolean = true, onClick: () -> Unit): Row =
            add(Row(title, summary, keywords).apply {
                if (chevron) trailing(kit.icon(R.drawable.ic_chevron_slim, s.onSurfaceVariant, 20f))
                clickable(onClick)
            })

        /** A row with a switch: the whole row toggles it. */
        fun toggle(title: CharSequence, summary: CharSequence? = null, checked: Boolean, keywords: String = "", onChange: (Boolean) -> Unit): Row =
            add(Row(title, summary, keywords).apply {
                val sw = kit.switch(checked)
                switch = sw
                trailing(sw)
                clickable { sw.isChecked = !sw.isChecked; onChange(sw.isChecked) }
                asSwitch()
            })

        /** A row with 2–4 choices as segmented buttons under its title. */
        fun segmented(title: CharSequence, summary: CharSequence?, labels: List<CharSequence>, selected: Int, keywords: String = "", onPick: (Int) -> Unit): Row =
            add(Row(title, summary, keywords + " " + labels.joinToString(" ")).apply {
                below(kit.segmented(labels, selected, onPick))
            })

        /** Supporting text, inside the card. */
        fun note(text: CharSequence, keywords: String = ""): Row = add(Row(null, text, keywords).apply {
            summaryView.maxLines = Int.MAX_VALUE
            view.minimumHeight = 0
        })

        /** Any view as a row (lists with their own buttons). */
        fun custom(content: View, keywords: String): Row = add(Row(null, null, keywords).apply { below(content); view.minimumHeight = 0 })

        internal fun filter(words: List<String>, sectionTitle: String): Boolean {
            var anyShown = false
            for (r in rows) {
                val on = r.shown && (words.isEmpty() || r.matches(words, sectionTitle, foldedLabel))
                r.view.visibility = if (on) View.VISIBLE else View.GONE
                r.divider.visibility = if (on && anyShown) View.VISIBLE else View.GONE
                if (on) anyShown = true
            }
            view.visibility = if (anyShown) View.VISIBLE else View.GONE
            return anyShown
        }
    }

    /**
     * One M3 list item: 16dp sides, title in body-large over its summary in body-medium,
     * a trailing control; 56dp tall at least (72 with a summary).
     */
    inner class Row(title: CharSequence?, summary: CharSequence?, private val keywords: String) {
        val view = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16f), dp(12f), dp(16f), dp(12f))
            minimumHeight = dp(if (summary != null && title != null) 72f else 56f)
            gravity = Gravity.CENTER_VERTICAL
        }
        val divider = View(activity).apply { setBackgroundColor(s.outlineVariant) }
        private val line = LinearLayout(activity).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        private val texts = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
        val titleView = kit.text(SettingsKit.Font.BODY_LARGE, s.onSurface, title)
        val summaryView = kit.text(SettingsKit.Font.BODY_MEDIUM, s.onSurfaceVariant, summary).apply {
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.END
        }
        var switch: Switch? = null
        private var onClick: (() -> Unit)? = null

        /** Shown by the screen's own logic (a row only for some states); the filter only narrows it. */
        var shown = true
            set(v) { field = v; apply() }

        var title: CharSequence?
            get() = titleView.text
            set(v) { titleView.text = v; titleView.visibility = if (v.isNullOrEmpty()) View.GONE else View.VISIBLE }

        var summary: CharSequence?
            get() = summaryView.text
            set(v) { summaryView.text = v; summaryView.visibility = if (v.isNullOrEmpty()) View.GONE else View.VISIBLE }

        var enabled = true
            set(v) {
                field = v
                view.isEnabled = v
                view.alpha = if (v) 1f else 0.38f
                switch?.isEnabled = v
            }

        init {
            this.title = title
            this.summary = summary
            texts.addView(titleView)
            texts.addView(summaryView)
            line.addView(texts, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            view.addView(line, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }

        fun trailing(v: View) {
            line.addView(v, (v.layoutParams as? LinearLayout.LayoutParams ?: LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)).apply {
                marginStart = dp(16f)
                gravity = Gravity.CENTER_VERTICAL
            })
        }

        fun leading(v: View) {
            line.addView(v, 0, (v.layoutParams as? LinearLayout.LayoutParams ?: LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)).apply {
                marginEnd = dp(16f)
                gravity = Gravity.CENTER_VERTICAL
            })
        }

        fun below(v: View) {
            view.addView(v, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                if (titleView.visibility == View.VISIBLE || summaryView.visibility == View.VISIBLE) topMargin = dp(8f)
            })
        }

        fun clickable(action: () -> Unit) {
            onClick = action
            view.background = kit.ripple(null)
            view.isClickable = true
            view.isFocusable = true
            view.setOnClickListener { if (enabled) onClick?.invoke() }
        }

        /** For TalkBack: the row is the switch (its state read out with its title). */
        fun asSwitch() {
            val sw = switch ?: return
            view.accessibilityDelegate = object : View.AccessibilityDelegate() {
                override fun onInitializeAccessibilityNodeInfo(host: View, info: AccessibilityNodeInfo) {
                    super.onInitializeAccessibilityNodeInfo(host, info)
                    info.className = "android.widget.Switch"
                    info.isCheckable = true
                    info.isChecked = sw.isChecked
                }
            }
        }

        internal fun matches(words: List<String>, vararg extra: String): Boolean {
            val hay = fold(listOfNotNull(title, summary, keywords).joinToString(" ")) + " " + extra.joinToString(" ")
            return words.all { hay.contains(it) }
        }

        /** The jump's landing: a brief primary-tinted highlight. */
        fun flash() {
            val from = s.primary
            val anim = android.animation.ValueAnimator.ofFloat(1f, 0f).setDuration(1200)
            val base = view.background
            anim.addUpdateListener { a ->
                view.background = android.graphics.drawable.LayerDrawable(arrayOf(
                    ColorDrawable(SettingsScheme.alpha(from, 0.20f * (a.animatedValue as Float))), base ?: ColorDrawable(0),
                ))
            }
            anim.addListener(object : android.animation.AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: android.animation.Animator) { view.background = base }
            })
            anim.start()
        }
    }

    companion object {
        private const val STATE_SCROLL = "settingsScroll"
        private const val STATE_SECTION = "settingsSection"
        private const val STATE_QUERY = "settingsQuery"

        /** Lower case, accents off, so "Wi-Fi", "wifi" and "WIFI" meet. */
        fun fold(text: String): String = Normalizer.normalize(text.lowercase(), Normalizer.Form.NFD)
            .replace(Regex("\\p{Mn}+"), "")
            .replace(Regex("[^\\p{L}\\p{N}]+"), " ")
            .trim()

        /**
         * Light or dark for a settings screen, from Prefs (system, light, dark): call from
         * attachBaseContext so the theme, dialogs and night resources all follow it.
         */
        fun themedContext(base: Context, prefs: Prefs?): Configuration? {
            val mode = prefs?.settingsTheme ?: 0
            if (mode == 0) return null
            val c = Configuration(base.resources.configuration)
            c.uiMode = (c.uiMode and Configuration.UI_MODE_NIGHT_MASK.inv()) or
                (if (mode == 2) Configuration.UI_MODE_NIGHT_YES else Configuration.UI_MODE_NIGHT_NO)
            return c
        }
    }
}
