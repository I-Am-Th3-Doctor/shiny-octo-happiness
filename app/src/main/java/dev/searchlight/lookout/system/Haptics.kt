package dev.searchlight.lookout.system

import android.content.Context
import android.os.VibrationEffect
import android.os.VibratorManager
import dev.searchlight.lookout.LookoutApp

object Haptics {
    private fun play(ctx: Context, effect: Int) {
        if (!LookoutApp.prefs.haptics) return
        runCatching {
            ctx.getSystemService(VibratorManager::class.java)?.defaultVibrator
                ?.vibrate(VibrationEffect.createPredefined(effect))
        }
    }

    fun open(ctx: Context) = play(ctx, VibrationEffect.EFFECT_CLICK)
    fun close(ctx: Context) = play(ctx, VibrationEffect.EFFECT_TICK)
    fun launch(ctx: Context) = play(ctx, VibrationEffect.EFFECT_HEAVY_CLICK)
    fun tick(ctx: Context) = play(ctx, VibrationEffect.EFFECT_TICK)
}
