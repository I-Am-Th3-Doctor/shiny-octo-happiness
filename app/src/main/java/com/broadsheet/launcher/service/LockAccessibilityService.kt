package com.broadsheet.launcher.service

import android.accessibilityservice.AccessibilityService
import android.view.accessibility.AccessibilityEvent

/**
 * The only thing this service does is lock the screen when Broadsheet asks.
 * Its config (res/xml/lock_service.xml) subscribes to no events and cannot read window
 * content, so it never sees the screen, typed text, or which apps are open.
 */
class LockAccessibilityService : AccessibilityService() {
    override fun onServiceConnected() {
        instance = this
        // Belt and braces: make sure no events are delivered, whatever the XML says.
        serviceInfo = serviceInfo.apply { eventTypes = 0; packageNames = arrayOf(packageName) }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) = Unit
    override fun onInterrupt() = Unit

    override fun onDestroy() {
        if (instance === this) instance = null
        super.onDestroy()
    }

    companion object {
        @Volatile private var instance: LockAccessibilityService? = null
        val isRunning get() = instance != null
        fun lock(): Boolean = instance?.performGlobalAction(GLOBAL_ACTION_LOCK_SCREEN) ?: false
    }
}
