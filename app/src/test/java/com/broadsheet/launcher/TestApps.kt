package com.broadsheet.launcher

import android.content.ComponentName
import android.content.Context
import android.content.pm.ActivityInfo
import android.content.pm.ApplicationInfo
import android.content.pm.LauncherActivityInfo
import android.content.pm.LauncherApps
import android.os.Process
import android.os.UserHandle
import org.robolectric.Shadows.shadowOf

/** Fake installed apps for Robolectric: the six everyday apps plus one more. */
object TestApps {
    val PHONE = ComponentName("com.google.android.dialer", "com.google.android.dialer.Main")
    val MESSAGES = ComponentName("com.google.android.apps.messaging", "com.google.android.apps.messaging.Main")
    val BROWSER = ComponentName("com.android.chrome", "com.google.android.apps.chrome.Main")
    val SETTINGS = ComponentName("com.android.settings", "com.android.settings.Settings")
    val PHOTOS = ComponentName("com.google.android.apps.photos", "com.google.android.apps.photos.Home")
    val CAMERA = ComponentName("com.motorola.camera3", "com.motorola.camera3.Camera")
    val NOTES = ComponentName("com.example.notes", "com.example.notes.Main")

    private val labels = mapOf(PHONE to "Phone", MESSAGES to "Messages", BROWSER to "Chrome",
        SETTINGS to "Settings", PHOTOS to "Photos", CAMERA to "Camera", NOTES to "Notes")

    fun install(ctx: Context) {
        val user = Process.myUserHandle()
        val la = shadowOf(ctx.getSystemService(LauncherApps::class.java))
        for ((c, label) in labels) la.addActivity(user, launcherActivityInfo(ctx, c, label, user))
    }

    /** LauncherActivityInfo has no public constructor; build it the way the framework does. */
    private fun launcherActivityInfo(ctx: Context, c: ComponentName, label: String, user: UserHandle): LauncherActivityInfo {
        val ai = ActivityInfo().apply {
            packageName = c.packageName; name = c.className; nonLocalizedLabel = label
            applicationInfo = ApplicationInfo().apply { packageName = c.packageName; nonLocalizedLabel = label; enabled = true }
            enabled = true; exported = true
        }
        val incCls = Class.forName("android.content.pm.IncrementalStatesInfo")
        val inc = incCls.getConstructor(Boolean::class.javaPrimitiveType, Float::class.javaPrimitiveType, Long::class.javaPrimitiveType)
            .newInstance(false, 1f, 0L)
        val internalCls = Class.forName("android.content.pm.LauncherActivityInfoInternal")
        val internal = internalCls.getConstructor(ActivityInfo::class.java, incCls, UserHandle::class.java).newInstance(ai, inc, user)
        val ctor = LauncherActivityInfo::class.java.getDeclaredConstructor(Context::class.java, internalCls)
        ctor.isAccessible = true
        return ctor.newInstance(ctx, internal)
    }
}
