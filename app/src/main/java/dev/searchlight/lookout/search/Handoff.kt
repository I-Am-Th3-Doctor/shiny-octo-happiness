package dev.searchlight.lookout.search

import android.app.SearchManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri

/**
 * Hands the query to another app via an Intent. Lookout itself never fetches anything;
 * whatever app receives the intent does the networking.
 */
enum class Handoff(val title: String, val pkg: String?) {
    WEB("Search the web", null),
    YOUTUBE("YouTube", "com.google.android.youtube"),
    SPOTIFY("Spotify", "com.spotify.music"),
    AMAZON("Amazon", "com.amazon.mShop.android.shopping"),
    MAPS("Maps", "com.google.android.apps.maps"),
    PLAY("Play Store", "com.android.vending");

    fun intent(ctx: Context, q: String): Intent {
        val enc = Uri.encode(q)
        val i = when (this) {
            WEB -> {
                val ws = Intent(Intent.ACTION_WEB_SEARCH).putExtra(SearchManager.QUERY, q)
                if (ctx.packageManager.resolveActivity(ws, PackageManager.ResolveInfoFlags.of(0)) != null) ws
                else Intent(Intent.ACTION_VIEW, Uri.parse("https://duckduckgo.com/?q=$enc"))
            }
            YOUTUBE -> Intent(Intent.ACTION_SEARCH).setPackage(pkg).putExtra("query", q)
            SPOTIFY -> Intent(Intent.ACTION_VIEW, Uri.parse("spotify:search:$enc")).setPackage(pkg)
            AMAZON -> Intent(Intent.ACTION_VIEW, Uri.parse("https://www.amazon.com/s?k=$enc")).setPackage(pkg)
            MAPS -> Intent(Intent.ACTION_VIEW, Uri.parse("geo:0,0?q=$enc")).setPackage(pkg)
            PLAY -> Intent(Intent.ACTION_VIEW, Uri.parse("market://search?q=$enc")).setPackage(pkg)
        }
        return i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
}
