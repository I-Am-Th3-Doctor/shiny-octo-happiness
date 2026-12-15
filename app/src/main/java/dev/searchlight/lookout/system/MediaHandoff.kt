package dev.searchlight.lookout.system

import android.app.ActivityOptions
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import dev.searchlight.lookout.live.MediaInfo

/**
 * Hand-offs between the pill's media card and the app that owns the media session.
 *
 * Lookout never draws another app's video. For video it relies on the source app's own
 * picture-in-picture: going Home is a "user leaving" navigation, and apps that support PiP enter
 * it themselves (onUserLeaveHint / auto-enter). Lookout only launches the Home screen — no taps,
 * no gestures, no screen reading.
 */
object MediaHandoff {
    // ActivityInfo.FLAG_SUPPORTS_PICTURE_IN_PICTURE (not in the public SDK; stable value since API 24).
    private const val FLAG_SUPPORTS_PIP = 0x400000

    /** Apps known to offer PiP for video even when the manifest check can't tell. */
    private val knownVideo = setOf(
        "com.google.android.youtube", "app.revanced.android.youtube", "com.google.android.apps.youtube.kids",
        "com.netflix.mediaclient", "com.amazon.avod.thirdpartyclient", "com.disney.disneyplus",
        "tv.twitch.android.app", "org.videolan.vlc", "com.mxtech.videoplayer.ad", "com.android.chrome",
        "com.google.android.videos", "com.hbo.hbonow", "com.plexapp.android",
    )

    /** Audio-first apps: never send them to PiP even if they declare support. */
    private val knownAudio = setOf(
        "com.spotify.music", "com.google.android.apps.youtube.music", "com.apple.android.music",
        "deezer.android.app", "com.aspiro.tidal", "com.amazon.mp3", "com.soundcloud.android",
        "au.com.shiftyjelly.pocketcasts", "com.google.android.apps.podcasts", "fm.player",
    )

    private val cache = HashMap<String, Boolean>()

    /** True if [pkg] has an activity that declares picture-in-picture support. */
    fun supportsPip(ctx: Context, pkg: String): Boolean {
        if (pkg in knownAudio) return false
        if (pkg in knownVideo) return true
        return cache.getOrPut(pkg) {
            runCatching {
                val info = ctx.packageManager.getPackageInfo(pkg, PackageManager.PackageInfoFlags.of(PackageManager.GET_ACTIVITIES.toLong()))
                info.activities?.any { it.flags and FLAG_SUPPORTS_PIP != 0 } == true
            }.getOrDefault(false)
        }
    }

    /** Bring the source app to the front: its session activity, else its launcher activity. */
    fun openSource(ctx: Context, m: MediaInfo) {
        val opts = ActivityOptions.makeBasic()
            .setPendingIntentBackgroundActivityStartMode(ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED)
            .toBundle()
        val sent = m.controller?.sessionActivity?.let { pi ->
            runCatching { pi.send(ctx, 0, null, null, null, null, opts); true }.getOrDefault(false)
        } ?: false
        if (!sent) {
            val launch = ctx.packageManager.getLaunchIntentForPackage(m.pkg)
            if (launch != null) runCatching { ctx.startActivity(launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                .onFailure { Diag.error("open media source", it) }
        }
        Diag.info("Media: opened source ${m.pkg} via ${if (sent) "session activity" else "launcher"}")
    }

    /** Navigate Home; a PiP-capable video app that's in front moves its video into PiP. */
    fun goHomeForPip(ctx: Context) {
        runCatching {
            ctx.startActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }.onFailure { Diag.error("go home for PiP", it) }
    }
}
