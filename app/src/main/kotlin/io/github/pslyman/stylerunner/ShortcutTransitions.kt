package io.github.pslyman.stylerunner

import android.app.ActivityOptions
import android.content.ComponentName
import android.content.Intent
import android.graphics.Rect
import android.graphics.RectF
import android.os.Build
import android.os.Bundle
import android.os.Message
import android.os.RemoteException
import android.os.UserHandle
import android.util.Log
import android.view.View
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.geometry.Rect as ComposeRect
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.layout.positionOnScreen
import androidx.core.os.BundleCompat
import kotlin.math.roundToInt

internal const val HOME_GESTURE_CONTRACT = "gesture_nav_contract_v1"

internal class ShortcutOrigin {
    var coordinates: LayoutCoordinates? = null

    fun windowBounds(requireWholeTile: Boolean = false): ComposeRect? {
        val coordinates = coordinates?.takeIf { it.isAttached } ?: return null
        val visible = coordinates.boundsInWindow()
        if (visible.isEmpty) return null
        if (requireWholeTile) {
            val whole = coordinates.boundsInWindow(clipBounds = false)
            // Ignore edge clipping larger than a physical pixel.
            if (visible.width + 1f < whole.width || visible.height + 1f < whole.height) return null
        }
        return visible
    }

    fun screenBounds(requireWholeTile: Boolean = false): Rect? {
        val coordinates = coordinates?.takeIf { it.isAttached } ?: return null
        val visible = windowBounds(requireWholeTile) ?: return null
        val offset = coordinates.positionOnScreen() - coordinates.positionInWindow()
        if (!offset.x.isFinite() || !offset.y.isFinite()) return null
        return Rect(
            (visible.left + offset.x).roundToInt(),
            (visible.top + offset.y).roundToInt(),
            (visible.right + offset.x).roundToInt(),
            (visible.bottom + offset.y).roundToInt(),
        ).takeUnless { it.isEmpty }
    }
}

internal fun TileLaunch.options(source: View, tileBounds: Rect?): Bundle? {
    if (this == TileLaunch.TILE_FADE) {
        return ActivityOptions.makeCustomAnimation(source.context, R.anim.shortcut_fade_in, R.anim.shortcut_hold_tile).toBundle()
    }
    if ((this != TileLaunch.SCALE && this != TileLaunch.CLIP) || tileBounds == null || !source.isAttachedToWindow) return null
    val location = IntArray(2)
    source.getLocationOnScreen(location)
    val x = tileBounds.left - location[0]
    val y = tileBounds.top - location[1]
    val width = tileBounds.width()
    val height = tileBounds.height()
    val options = if (this == TileLaunch.SCALE) ActivityOptions.makeScaleUpAnimation(source, x, y, width, height)
    else ActivityOptions.makeClipRevealAnimation(source, x, y, width, height)
    return options.toBundle()
}

internal class ShortcutReturn(private val user: UserHandle) {
    private var lastLaunch: Launch? = null

    fun remember(component: ComponentName, origin: ShortcutOrigin?) {
        lastLaunch = origin?.let { Launch(component, it) }
    }

    fun clear() {
        lastLaunch = null
    }

    fun onHome(intent: Intent, enabled: Boolean) {
        val launch = lastLaunch
        clear()
        if (!enabled || launch == null || Build.VERSION.SDK_INT < 30) return
        try {
            val request = intent.getBundleExtra(HOME_GESTURE_CONTRACT) ?: return
            val component = BundleCompat.getParcelable(request, Intent.EXTRA_COMPONENT_NAME, ComponentName::class.java)
            val profile = BundleCompat.getParcelable(request, Intent.EXTRA_USER, UserHandle::class.java)
            if (component != launch.component || profile != user) return
            val callback = BundleCompat.getParcelable(request, REMOTE_CALLBACK, Message::class.java) ?: return
            val receiver = callback.replyTo ?: return
            val bounds = launch.origin.screenBounds(requireWholeTile = true) ?: return
            // The contract only needs the destination; Android owns the moving app surface.
            val reply = Message.obtain(callback).apply {
                data = Bundle().apply { putParcelable(ICON_POSITION, RectF(bounds)) }
            }
            receiver.send(reply)
            Log.d("StyleRunnerMotion", "Offered a shortcut tile as the Home gesture target")
        } catch (_: RemoteException) {
            // The system gesture has already finished.
        } catch (_: RuntimeException) {
            // Ignore unsupported or malformed intents and leave the standard Home transition alone.
        }
    }

    private data class Launch(val component: ComponentName, val origin: ShortcutOrigin)

    private companion object {
        const val REMOTE_CALLBACK = "android.intent.extra.REMOTE_CALLBACK"
        const val ICON_POSITION = "gesture_nav_contract_icon_position"
    }
}
