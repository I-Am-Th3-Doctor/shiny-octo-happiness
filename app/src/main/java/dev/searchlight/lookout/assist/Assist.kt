package dev.searchlight.lookout.assist

import android.content.Intent
import android.os.Bundle
import android.speech.RecognitionService
import android.speech.SpeechRecognizer
import android.service.voice.VoiceInteractionService
import android.service.voice.VoiceInteractionSession
import android.service.voice.VoiceInteractionSessionService
import dev.searchlight.lookout.SearchActivity
import dev.searchlight.lookout.overlay.OverlayService

/**
 * Minimal assistant plumbing so Lookout can be chosen as the "Default digital assistant app".
 * Holding the power button (or the assist gesture) then opens Lookout search. No voice, no
 * screen context: the session ignores the assist structure/screenshot Android offers.
 */
class LookoutVoiceService : VoiceInteractionService()

class LookoutSessionService : VoiceInteractionSessionService() {
    override fun onNewSession(args: Bundle?): VoiceInteractionSession = LookoutSession(this)
}

class LookoutSession(ctx: android.content.Context) : VoiceInteractionSession(ctx) {
    override fun onShow(args: Bundle?, showFlags: Int) {
        super.onShow(args, showFlags)
        val svc = OverlayService.instance
        dev.searchlight.lookout.system.Triggers.fired(dev.searchlight.lookout.system.Trigger.ASSIST, "assist invoked", "search")
        if (svc != null && OverlayService.overlayReady) svc.openSearch()
        else startAssistantActivity(Intent(context, SearchActivity::class.java))
        hide()
    }
}

/** Required by the assistant role; Lookout does no speech recognition. */
class LookoutRecognitionService : RecognitionService() {
    override fun onStartListening(recognizerIntent: Intent?, listener: Callback?) {
        runCatching { listener?.error(SpeechRecognizer.ERROR_CLIENT) }
    }
    override fun onCancel(listener: Callback?) {}
    override fun onStopListening(listener: Callback?) {}
}
