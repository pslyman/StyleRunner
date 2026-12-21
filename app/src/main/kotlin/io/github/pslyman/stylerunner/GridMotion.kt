package io.github.pslyman.stylerunner

import android.animation.ValueAnimator
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.coroutines.coroutineContext
import kotlin.math.abs

internal class HomeReturnMotion {
    var request by mutableIntStateOf(0)
        private set
    var progress by mutableFloatStateOf(1f)
        private set

    fun prepare() {
        if (ValueAnimator.areAnimatorsEnabled()) {
            // Set the initial appearance before Home's first frame, not from a later composition.
            progress = 0f
            request++
        }
    }

    suspend fun play(request: Int, durationMillis: Int) {
        animate(0f, 1f, animationSpec = tween(durationMillis, easing = LinearEasing)) { value, _ ->
            if (this.request == request) progress = value
        }
    }
}

internal fun Modifier.cascadeTile(motion: HomeReturnMotion, start: State<Int>, position: Int) = graphicsLayer {
    val time = motion.progress
    val amount = if (time >= 1f) 1f else {
        val delay = (position - start.value).coerceAtLeast(0) * 0.045f
        FastOutSlowInEasing.transform(((time - delay.coerceAtMost(0.48f)) / 0.52f).coerceIn(0f, 1f))
    }
    alpha = amount
    translationX = -5.dp.toPx() * (1f - amount)
    translationY = 18.dp.toPx() * (1f - amount)
}

internal class GridMomentum(
    private val list: LazyListState,
    private val density: Float,
    private val scope: CoroutineScope,
) : NestedScrollConnection {
    private var lastEvent = 0L
    private var drive by mutableFloatStateOf(0f)
    private var settleJob: Job? = null
    var animationScale: MotionDurationScale? = null
    val amount get() = if (animationScale?.scaleFactor == 0f) 0f else drive

    override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
        if (animationScale?.scaleFactor == 0f) return Offset.Zero
        if (consumed.y != 0f) {
            settleJob?.cancel()
            val now = System.nanoTime()
            val elapsedMs = if (now - lastEvent > 65_000_000L) {
                16f
            } else {
                ((now - lastEvent) / 1_000_000f).coerceAtLeast(6f)
            }
            lastEvent = now
            val speed = (consumed.y / (density * elapsedMs * 1.7f)).coerceIn(-1f, 1f)
            drive += (speed - drive) * 0.45f
        }
        if (atEdge(available.y) && (list.canScrollBackward || list.canScrollForward)) {
            if (source == NestedScrollSource.UserInput) {
                settleJob?.cancel()
                drive = (drive + available.y / (density * 180f)).coerceIn(-1f, 1f)
            } else {
                settle()
            }
        }
        return Offset.Zero
    }

    override suspend fun onPreFling(available: Velocity): Velocity {
        if (available.y == 0f || atEdge(available.y)) settle()
        return Velocity.Zero
    }

    override suspend fun onPostFling(consumed: Velocity, available: Velocity): Velocity {
        settle()
        return Velocity.Zero
    }

    private fun atEdge(delta: Float) =
        (delta > 0f && !list.canScrollBackward) || (delta < 0f && !list.canScrollForward)

    fun settle() {
        lastEvent = 0L
        if (drive == 0f || settleJob?.isActive == true) return
        settleJob = scope.launch {
            Animatable(drive).animateTo(0f, spring(dampingRatio = 0.85f, stiffness = 243f)) {
                drive = value.coerceIn(-1f, 1f)
            }
            drive = 0f
        }
    }

    fun dispose() {
        settleJob?.cancel()
    }
}

@Composable
internal fun rememberGridMomentum(list: LazyListState, enabled: Boolean): GridMomentum {
    val density = LocalDensity.current.density
    val scope = rememberCoroutineScope()
    val motion = remember(list, enabled, density) { GridMomentum(list, density, scope) }
    LaunchedEffect(motion) {
        motion.animationScale = coroutineContext[MotionDurationScale]
        if (enabled) {
            try {
                snapshotFlow { list.isScrollInProgress }.collect { scrolling ->
                    if (!scrolling) motion.settle()
                }
            } finally {
                motion.dispose()
            }
        }
    }
    return motion
}

internal fun Modifier.bendTile(
    list: LazyListState,
    momentum: GridMomentum,
    rowGroup: Int,
    offsetInGroup: Dp,
    columnBias: Float,
) = graphicsLayer {
    val drift = momentum.amount
    if (abs(drift) < 0.001f) {
        rotationX = 0f
        scaleX = 1f
        scaleY = 1f
        translationX = 0f
        translationY = 0f
    } else {
        val layout = list.layoutInfo
        val item = layout.visibleItemsInfo.firstOrNull { it.key == rowGroup }
        val height = (layout.viewportEndOffset - layout.viewportStartOffset).coerceAtLeast(1)
        val center = (item?.offset ?: 0) + offsetInGroup.toPx() + size.height / 2f
        val edge = if (item == null) 0f else
            ((center - layout.viewportStartOffset) * 2f / height - 1f).coerceIn(-1f, 1f)
        val bend = edge * abs(edge) * abs(drift)
        cameraDistance = maxOf(40.dp.toPx(), size.height * 0.5f)
        rotationX = 14f * bend
        scaleX = 1f - 0.035f * abs(bend)
        scaleY = 1f - 0.075f * abs(bend)
        translationX = -columnBias * abs(bend) * 8.dp.toPx()
        translationY = (-bend * 12f + drift * 4f) * 1.dp.toPx()
    }
}
