package dev.searchlight.lookout.ui.settings

import android.Manifest
import android.app.NotificationManager
import android.app.role.RoleManager
import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.provider.Settings
import dev.searchlight.lookout.live.LookoutNotificationListener
import dev.searchlight.lookout.overlay.OverlayService

object Status {
    fun overlay(ctx: Context): Boolean {
        if (OverlayService.instance != null) return true
        val s = Settings.Secure.getString(ctx.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES) ?: return false
        return s.contains(ComponentName(ctx, OverlayService::class.java).flattenToString())
    }

    fun listener(ctx: Context): Boolean = runCatching {
        ctx.getSystemService(NotificationManager::class.java)
            .isNotificationListenerAccessGranted(ComponentName(ctx, LookoutNotificationListener::class.java))
    }.getOrDefault(false)

    fun assistant(ctx: Context): Boolean = runCatching {
        ctx.getSystemService(RoleManager::class.java).isRoleHeld(RoleManager.ROLE_ASSISTANT)
    }.getOrDefault(false)

    fun granted(ctx: Context, perm: String) = ctx.checkSelfPermission(perm) == PackageManager.PERMISSION_GRANTED

    /** Reads Lookout's own manifest at runtime — proof, not a promise. */
    fun declaredPermissions(ctx: Context): List<String> = runCatching {
        ctx.packageManager.getPackageInfo(ctx.packageName, PackageManager.PackageInfoFlags.of(PackageManager.GET_PERMISSIONS.toLong()))
            .requestedPermissions?.toList().orEmpty()
    }.getOrDefault(emptyList())

    fun hasInternet(ctx: Context) = Manifest.permission.INTERNET in declaredPermissions(ctx)
}

/** Live probes for the Setup screen. Each answers "is this step done, and if not, why?" */
object SetupProbe {
    enum class Tri { YES, NO, UNKNOWN }

    /**
     * Android 13+ blocks accessibility/notification access for apps installed from a browser or
     * file until "Allow restricted settings" is used. There's no public API for it, so: read the
     * app-op if the platform lets us, and otherwise infer from what's already been granted.
     */
    fun restrictedSettings(ctx: Context): Pair<Tri, String> {
        val src = installSource(ctx)
        val op = runCatching {
            val ao = ctx.getSystemService(android.app.AppOpsManager::class.java)
            ao.unsafeCheckOpNoThrow("android:access_restricted_settings", android.os.Process.myUid(), ctx.packageName)
        }.getOrNull()
        return when {
            Status.overlay(ctx) || Status.listener(ctx) -> Tri.YES to "Allowed (a protected setting is already on)"
            op == android.app.AppOpsManager.MODE_ALLOWED -> Tri.YES to "Allowed · installed via $src"
            op == android.app.AppOpsManager.MODE_ERRORED || op == android.app.AppOpsManager.MODE_IGNORED ->
                Tri.NO to "Blocked · installed via $src — App info › ⋮ › Allow restricted settings"
            else -> Tri.UNKNOWN to "Can't read directly · installed via $src. If the toggles below are greyed out, allow it in App info › ⋮"
        }
    }

    fun installSource(ctx: Context): String = runCatching {
        val info = ctx.packageManager.getInstallSourceInfo(ctx.packageName)
        val pkg = info.installingPackageName ?: info.initiatingPackageName
        val label = pkg?.let { runCatching { ctx.packageManager.getApplicationLabel(ctx.packageManager.getApplicationInfo(it, 0)).toString() }.getOrDefault(it) }
        when (info.packageSource) {
            android.content.pm.PackageInstaller.PACKAGE_SOURCE_DOWNLOADED_FILE -> "downloaded file${label?.let { " ($it)" } ?: ""}"
            android.content.pm.PackageInstaller.PACKAGE_SOURCE_LOCAL_FILE -> "local file${label?.let { " ($it)" } ?: ""}"
            android.content.pm.PackageInstaller.PACKAGE_SOURCE_STORE -> "app store${label?.let { " ($it)" } ?: ""}"
            else -> label ?: "unknown installer"
        }
    }.getOrDefault("unknown installer")

    /** Enabled in Settings (what the toggle shows) — separate from whether it's actually running. */
    fun a11yEnabledInSettings(ctx: Context): Boolean {
        val s = Settings.Secure.getString(ctx.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES) ?: return false
        val me = ComponentName(ctx, OverlayService::class.java)
        return s.split(':').any { ComponentName.unflattenFromString(it) == me }
    }

    fun overlayPermission(ctx: Context) = Settings.canDrawOverlays(ctx)

    fun batteryUnrestricted(ctx: Context) = runCatching {
        ctx.getSystemService(android.os.PowerManager::class.java).isIgnoringBatteryOptimizations(ctx.packageName)
    }.getOrDefault(false)
}
