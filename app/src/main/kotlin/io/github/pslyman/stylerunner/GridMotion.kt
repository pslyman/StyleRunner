package io.github.pslyman.stylerunner

import android.animation.ValueAnimator
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import kotlin.math.abs

internal class HomeReturnMotion {
    var request by mutableIntStateOf(0)
        private set
    var progress by mutableFloatStateOf(1f)
        private set

    fun prepare() {
        if (ValueAnimator.areAnimatorsEnabled()) {
            // Prepare before Home's first frame so the cascade can start as Home returns.
            progress = 0f
            request++
        }
    }

    fun finish() {
        if (progress == 1f) return
        progress = 1f
        request++
    }

    suspend fun play(request: Int, durationMillis: Int) {
        if (progress == 1f) return
        animate(0f, 1f, animationSpec = tween(durationMillis, easing = LinearEasing)) { value, _ ->
            if (this.request == request) progress = value
        }
    }
}

internal fun Modifier.cascadeTile(
    motion: HomeReturnMotion,
    reverseProgress: State<Float>?,
    start: State<Int>,
    position: Int,
) = graphicsLayer {
    val time = if (reverseProgress == null) motion.progress else 1f - reverseProgress.value
    val amount = if (time >= 1f) 1f else {
        val delay = ((position - start.value).coerceAtLeast(0) * 0.045f).coerceAtMost(0.48f)
        FastOutSlowInEasing.transform(((time - delay) / 0.52f).coerceIn(0f, 1f))
    }
    alpha = amount
    translationX = -5.dp.toPx() * (1f - amount)
    translationY = 18.dp.toPx() * (1f - amount)
}

internal fun Modifier.bendTile(
    columnBias: Float,
    pageOffset: () -> Float,
) = graphicsLayer {
    val offset = pageOffset().coerceIn(-1f, 1f)
    // Both pages are flat at rest and bend most halfway through the swipe.
    val horizontalBend = 4f * offset * (1f - abs(offset)) * (0.65f + 0.35f * abs(columnBias))
    val horizontalAmount = abs(horizontalBend)
    cameraDistance = maxOf(40.dp.toPx(), size.height * 0.5f, size.width * horizontalAmount * 0.5f)
    rotationY = 16f * horizontalBend
    scaleX = 1f - 0.072f * horizontalAmount
    scaleY = 1f - 0.032f * horizontalAmount
    translationX = horizontalBend * 14.dp.toPx()
}
