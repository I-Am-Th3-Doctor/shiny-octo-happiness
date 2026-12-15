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
