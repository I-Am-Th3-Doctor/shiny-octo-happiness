package com.broadsheet.launcher.data

import android.annotation.SuppressLint
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.res.Resources
import android.graphics.Bitmap
import androidx.core.content.res.ResourcesCompat
import androidx.core.graphics.drawable.toBitmap
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserFactory
import java.util.concurrent.ConcurrentHashMap

data class IconPackInfo(val packageName: String, val label: String)

/**
 * Support for the common icon-pack format (ADW / Nova / GO): the pack ships an
 * `appfilter.xml` that maps `ComponentInfo{pkg/cls}` to drawable names.
 */
class IconPacks(private val context: Context) {
    private val pm = context.packageManager
    private val maps = ConcurrentHashMap<String, Map<String, String>>()

    fun installed(): List<IconPackInfo> {
        val actions = listOf("org.adw.launcher.THEMES", "com.gau.go.launcherex.theme", "com.novalauncher.THEME")
        return actions.flatMap { a -> pm.queryIntentActivities(Intent(a), 0) }
            .map { it.activityInfo.packageName }
            .distinct()
            .map { IconPackInfo(it, pm.getApplicationLabel(pm.getApplicationInfo(it, 0)).toString()) }
            .sortedBy { it.label.lowercase() }
    }

    private fun resourcesFor(pkg: String): Resources? =
        try { pm.getResourcesForApplication(pkg) } catch (_: Exception) { null }

    /** component string -> drawable name */
    @SuppressLint("DiscouragedApi")
    fun mapping(pkg: String): Map<String, String> = maps.getOrPut(pkg) {
        val res = resourcesFor(pkg) ?: return@getOrPut emptyMap()
        val out = HashMap<String, String>()
        val parser: XmlPullParser? = try {
            val id = res.getIdentifier("appfilter", "xml", pkg)
            if (id != 0) res.getXml(id) else {
                XmlPullParserFactory.newInstance().newPullParser().apply {
                    setInput(res.assets.open("appfilter.xml"), "utf-8")
                }
            }
        } catch (_: Exception) { null }
        if (parser != null) try {
            var ev = parser.eventType
            while (ev != XmlPullParser.END_DOCUMENT) {
                if (ev == XmlPullParser.START_TAG && parser.name == "item") {
                    val comp = parser.getAttributeValue(null, "component")
                    val drawable = parser.getAttributeValue(null, "drawable")
                    if (comp != null && drawable != null) {
                        val inner = comp.removePrefix("ComponentInfo{").removeSuffix("}")
                        out[inner] = drawable
                    }
                }
                ev = parser.next()
            }
        } catch (_: Exception) {}
        out
    }

    fun iconFor(pkg: String, component: ComponentName, sizePx: Int): Bitmap? {
        val name = mapping(pkg)[component.flattenToString()]
            ?: mapping(pkg)["${component.packageName}/${component.className}"]
            ?: return null
        return drawableByName(pkg, name, sizePx)
    }

    @SuppressLint("DiscouragedApi")
    fun drawableByName(pkg: String, name: String, sizePx: Int): Bitmap? {
        val res = resourcesFor(pkg) ?: return null
        val id = res.getIdentifier(name, "drawable", pkg)
        if (id == 0) return null
        return try { ResourcesCompat.getDrawable(res, id, null)?.toBitmap(sizePx, sizePx) } catch (_: Exception) { null }
    }

    /** Every drawable name the pack offers, for the "change icon" picker. */
    fun allDrawables(pkg: String): List<String> = mapping(pkg).values.distinct().sorted()
}
