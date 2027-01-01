package io.github.pslyman.stylerunner

import android.graphics.Rect as ScreenRect
import android.graphics.drawable.Drawable
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.lerp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.hideFromAccessibility
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.util.lerp
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.math.roundToInt
import kotlin.math.roundToLong

internal data class ShortcutLaunch(
    val visual: ShortcutVisual,
    val origin: ShortcutOrigin,
    val windowBounds: Rect,
    val screenBounds: ScreenRect?,
    val icon: Drawable?,
    val durationMillis: Int,
    val style: TileLaunch,
)

private val shortcutEasing = CubicBezierEasing(0.30f, 0.20f, 0.28f, 1f)
private const val NATIVE_HANDOFF_PROGRESS = 0.75f
private const val CONTENT_FADE_START = 0.25f

@Composable
internal fun ShortcutLaunchOverlay(request: ShortcutLaunch, onHandoff: () -> Boolean, onClosed: () -> Unit) {
    val progress = remember(request) { Animatable(0f) }
    val handoff by rememberUpdatedState(onHandoff)
    val close by rememberUpdatedState(onClosed)
    var windowOffset by remember { mutableStateOf(Offset.Zero) }
    val background = MaterialTheme.colorScheme.background
    val tileColor = request.visual.background
    val handoffProgress = if (request.style == TileLaunch.TILE_NATIVE_OVERLAP) NATIVE_HANDOFF_PROGRESS else 1f
    val contentAlpha = {
        1f - ((progress.value - CONTENT_FADE_START) / (handoffProgress - CONTENT_FADE_START)).coerceIn(0f, 1f)
    }

    LaunchedEffect(request) {
        var attempted = false
        var launched = false
        // Start the app even if the animation clock is slow or frames are dropped.
        val scale = coroutineContext[MotionDurationScale]?.scaleFactor ?: 1f
        val timeout = (request.durationMillis * scale).roundToLong() + 90L
        withTimeoutOrNull(timeout) {
            withFrameNanos {} // Lay out the copy at the source before it starts moving.
            progress.animateTo(1f, tween(request.durationMillis, easing = shortcutEasing)) {
                if (request.style == TileLaunch.TILE_NATIVE_OVERLAP && !attempted && value >= handoffProgress) {
                    attempted = true
                    launched = handoff()
                }
            }
            if (!attempted) withFrameNanos {} // Present the fully expanded tile before handing off.
        }
        progress.snapTo(1f)
        if (!attempted) launched = handoff()
        // Leave the expanded tile visible until Android covers Home. If launch stays on Home,
        // release the overlay anyway so there is no dead screen.
        if (launched) delay(500L)
        close()
    }

    Box(
        Modifier.fillMaxSize()
            .onGloballyPositioned { windowOffset = it.positionInWindow() }
            .drawBehind {
                val fraction = progress.value
                val source = request.windowBounds.translate(-windowOffset)
                val surface = lerp(source, Rect(Offset.Zero, size), fraction)
                val fade = ((fraction - 0.55f) / 0.45f).coerceIn(0f, 1f)
                drawRect(Color.Black, alpha = 0.5f * fraction)
                drawRoundRect(
                    lerp(tileColor, background, fade), topLeft = surface.topLeft, size = surface.size,
                    cornerRadius = CornerRadius(request.visual.cornerRadius.toPx() * (1f - fraction)),
                )
            }
            .pointerInput(Unit) { detectTapGestures {} }
            .clearAndSetSemantics { hideFromAccessibility() },
    ) {
        ShortcutContents(
            request.visual,
            request.icon,
            Modifier.layout { measurable, constraints ->
                val source = request.windowBounds
                val width = source.width.roundToInt().coerceAtLeast(1)
                val height = source.height.roundToInt().coerceAtLeast(1)
                val tile = measurable.measure(Constraints.fixed(width, height))
                val size = Size(constraints.maxWidth.toFloat(), constraints.maxHeight.toFloat())
                layout(constraints.maxWidth, constraints.maxHeight) {
                    val fraction = progress.value
                    val start = source.topLeft - windowOffset
                    val target = Offset((size.width - width) / 2, (size.height - height) / 2)
                    val position = lerp(start, target, fraction)
                    tile.place(position.x.roundToInt(), position.y.roundToInt())
                }
            },
            iconModifier = Modifier.graphicsLayer {
                val fraction = progress.value
                scaleX = lerp(1f, 3.5f, fraction * fraction)
                scaleY = scaleX
                alpha = contentAlpha()
            },
            labelModifier = Modifier.graphicsLayer { alpha = contentAlpha() },
            centerIconProgress = { progress.value },
        )
    }
}
