package io.github.iamth3doctor.searchlight

import android.app.Activity
import android.content.Context
import android.os.Bundle
import io.github.iamth3doctor.searchlight.ui.SettingsKit
import io.github.iamth3doctor.searchlight.ui.SettingsPage
import io.github.iamth3doctor.searchlight.ui.SettingsScheme
import io.github.iamth3doctor.searchlight.ui.edgeToEdge

/**
 * Widget Center: which built-in cards are on and in what order, which one is the idle card,
 * Music auto-front, weather settings (°F/°C, location) and the Dynamic Island. Opened from the
 * weather card; Settings shows the same rows in its Home screen and Dynamic Island sections.
 */
class WidgetCenterActivity : Activity() {

    private val app get() = searchlight
    private lateinit var page: SettingsPage
    private lateinit var home: HomeCardSettings
    private val weatherChanged: () -> Unit = { home.refresh() }

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(newBase)
        SettingsPage.themedContext(newBase, (newBase.applicationContext as? SearchlightApp)?.prefs)?.let { applyOverrideConfiguration(it) }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val prefs = app.prefs
        val scheme = SettingsScheme.of(this, prefs.settingsDynamicColor, prefs.settingsSeed)
        page = SettingsPage(this, SettingsKit(this, scheme), getString(R.string.widget_center))
        home = HomeCardSettings(this, page)

        val cards = page.section("home", getString(R.string.settings_sec_home), R.drawable.ic_home)
        home.cards(cards.group(getString(R.string.wc_section_cards)))
        home.idle(cards.group(getString(R.string.wc_section_idle)))
        home.weather(cards.group(getString(R.string.wc_section_weather)))
        val island = page.section("island", getString(R.string.settings_sec_island), R.drawable.ic_island)
        home.island(island.group())
        home.diagnostics(island.group(getString(R.string.settings_group_island_diag)))

        setContentView(page.root)
        edgeToEdge(lightBackground = !scheme.dark)
        page.ready()
        page.restore(savedInstanceState)
        app.weather.addListener(weatherChanged)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        page.save(outState)
    }

    override fun onDestroy() {
        app.weather.removeListener(weatherChanged)
        super.onDestroy()
    }

    override fun onResume() {
        super.onResume()
        home.refresh()
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        home.onRequestPermissionsResult(requestCode)
    }
}
