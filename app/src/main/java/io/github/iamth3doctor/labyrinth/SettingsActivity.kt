package io.github.iamth3doctor.labyrinth

import android.app.WallpaperManager
import android.content.ComponentName
import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.preference.Preference
import androidx.preference.PreferenceFragmentCompat

/** The app's only screen: launched from the app icon and from the wallpaper picker's "Settings". */
class SettingsActivity : AppCompatActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) {
            supportFragmentManager.beginTransaction()
                .replace(android.R.id.content, SettingsFragment())
                .commit()
        }
    }

    class SettingsFragment : PreferenceFragmentCompat() {
        override fun onCreatePreferences(savedInstanceState: Bundle?, rootKey: String?) {
            setPreferencesFromResource(R.xml.preferences, rootKey)
            findPreference<Preference>("set_wallpaper")?.setOnPreferenceClickListener {
                openPicker()
                true
            }
        }

        private fun openPicker() {
            val ctx = requireContext()
            val direct = Intent(WallpaperManager.ACTION_CHANGE_LIVE_WALLPAPER).putExtra(
                WallpaperManager.EXTRA_LIVE_WALLPAPER_COMPONENT,
                ComponentName(ctx, LabyrinthWallpaperService::class.java),
            )
            val fallback = Intent(WallpaperManager.ACTION_LIVE_WALLPAPER_CHOOSER)
            for (intent in listOf(direct, fallback)) {
                try {
                    startActivity(intent)
                    return
                } catch (_: Exception) {
                }
            }
            Toast.makeText(ctx, R.string.no_picker, Toast.LENGTH_LONG).show()
        }
    }
}
