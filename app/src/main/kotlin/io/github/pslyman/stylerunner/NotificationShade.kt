package io.github.pslyman.stylerunner

import android.content.Context

internal fun Context.expandShade(quickSettings: Boolean): Boolean {
    // Android grants EXPAND_STATUS_BAR to regular apps, but the manager method is outside the SDK.
    val statusBar = getSystemService("statusbar") ?: return false
    return try {
        val method = if (quickSettings) "expandSettingsPanel" else "expandNotificationsPanel"
        statusBar.javaClass.getMethod(method).invoke(statusBar)
        true
    } catch (_: ReflectiveOperationException) {
        false
    } catch (_: SecurityException) {
        false
    }
}
