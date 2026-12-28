package io.github.pslyman.stylerunner

import android.accessibilityservice.AccessibilityService
import android.content.Intent
import android.os.Build
import android.view.accessibility.AccessibilityEvent

/** Performs explicitly selected Home actions; does not receive or read screen content. */
class GestureActionsService : AccessibilityService() {
    override fun onServiceConnected() {
        connected = this
    }

    override fun onUnbind(intent: Intent?): Boolean {
        if (connected === this) connected = null
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        if (connected === this) connected = null
        super.onDestroy()
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) = Unit
    override fun onInterrupt() = Unit

    companion object {
        private var connected: GestureActionsService? = null

        internal fun canLockScreen(): Boolean = connected?.let { service ->
            Build.VERSION.SDK_INT < 30 || service.systemActions.any { it.id == GLOBAL_ACTION_LOCK_SCREEN }
        } == true

        internal fun perform(action: Int): Boolean = connected?.performGlobalAction(action) == true
    }
}
