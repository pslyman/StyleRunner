package io.github.pslyman.stylerunner

import androidx.compose.foundation.MutatePriority
import androidx.compose.foundation.OverscrollEffect
import androidx.compose.foundation.gestures.ScrollScope
import androidx.compose.foundation.gestures.ScrollableState
import androidx.compose.foundation.gestures.TargetedFlingBehavior
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.pager.PagerState
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.input.pointer.util.addPointerInputChange
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt

internal fun Modifier.homePageDrag(
    pager: PagerState,
    direction: Int,
    flingBehavior: TargetedFlingBehavior,
    overscroll: OverscrollEffect?,
    widgets: HomeWidgets,
) = pointerInput(pager, direction, flingBehavior, overscroll, widgets) {
    val scrollDirection = -direction
    coroutineScope {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            // The pager can already catch a moving page on touch-down.
            if (down.type != PointerType.Touch || pager.pageCount < 2 || pager.isScrollInProgress ||
                overscroll?.isInProgress == true
            ) return@awaitEachGesture

            val slop = viewConfiguration.touchSlop
            val tracker = VelocityTracker().apply { addPointerInputChange(down) }
            var change: PointerInputChange
            var distance: Offset
            do {
                change = awaitPointerEvent(PointerEventPass.Initial).changes.singleOrNull()
                    ?: return@awaitEachGesture
                // A widget can accept a tap without claiming the drag. Yield only if it has
                // explicitly asked Android to disallow interception for this gesture.
                if (widgets.exclusiveTouchDownTime == down.uptimeMillis) return@awaitEachGesture
                if (!change.pressed || change.isConsumed) return@awaitEachGesture
                tracker.addPointerInputChange(change)
                distance = change.position - down.position
            } while (maxOf(abs(distance.x), abs(distance.y)) <= slop)

            // Decide in the Initial pass, before the inner list can claim this movement.
            // Give close diagonals to paging and leave clear vertical drags to the list.
            if (abs(distance.x) < abs(distance.y) * HOME_HORIZONTAL_BIAS) return@awaitEachGesture
            change.consume()
            val deltas = Channel<Float>(Channel.UNLIMITED)
            var releaseVelocity = 0f
            launch {
                pager.scroll(MutatePriority.UserInput) {
                    for (delta in deltas) {
                        if (overscroll != null && (pager.canScrollForward || pager.canScrollBackward)) {
                            overscroll.applyToScroll(Offset(delta, 0f), NestedScrollSource.UserInput) {
                                Offset(scrollBy(it.x * scrollDirection) * scrollDirection, 0f)
                            }
                        } else {
                            scrollBy(delta * scrollDirection)
                        }
                    }
                }
                pager.scroll {
                    val settle: suspend (Velocity) -> Velocity = { velocity ->
                        val remaining = with(flingBehavior) {
                            performFling(velocity.x * scrollDirection) { remainingDistance ->
                                val pageSize = pager.layoutInfo.pageSize + pager.layoutInfo.pageSpacing
                                if (pageSize > 0) {
                                    val target = pager.currentPage + (remainingDistance / pageSize).roundToInt()
                                    with(pager) { updateTargetPage(target) }
                                }
                            }
                        }
                        Velocity(velocity.x - remaining * scrollDirection, 0f)
                    }
                    val velocity = Velocity(releaseVelocity, 0f)
                    if (overscroll != null && (pager.canScrollForward || pager.canScrollBackward)) {
                        overscroll.applyToFling(velocity, settle)
                    } else {
                        settle(velocity)
                    }
                    if (abs(pager.currentPageOffsetFraction) < 0.001f && pager.currentPageOffsetFraction != 0f) {
                        with(pager) { updateCurrentPage(pager.currentPage) }
                    }
                }
            }

            try {
                // Apply just the movement beyond slop, so claiming the drag doesn't jump.
                val dragFraction = 1f - slop / maxOf(abs(distance.x), abs(distance.y))
                deltas.trySend(distance.x * dragFraction)
                while (true) {
                    change = awaitPointerEvent(PointerEventPass.Initial).changes.singleOrNull() ?: break
                    if (change.isConsumed) break
                    tracker.addPointerInputChange(change)
                    if (!change.pressed) {
                        val maxVelocity = viewConfiguration.maximumFlingVelocity
                        releaseVelocity = tracker.calculateVelocity(Velocity(maxVelocity, maxVelocity)).x
                        // The pager records the total drag distance on finger-up for its snap threshold.
                        awaitPointerEvent(PointerEventPass.Final)
                        break
                    }
                    val delta = change.positionChange().x
                    change.consume()
                    if (delta != 0f) deltas.trySend(delta)
                }
            } finally {
                deltas.close()
            }
        }
    }
}

private const val HOME_HORIZONTAL_BIAS = 0.9f

internal fun TargetedFlingBehavior.skipIdleSnap(pager: PagerState): TargetedFlingBehavior {
    val defaultFling = this
    return object : TargetedFlingBehavior {
        override suspend fun ScrollScope.performFling(
            initialVelocity: Float,
            onRemainingDistanceUpdated: (Float) -> Unit,
        ): Float {
            // A vertical fling dispatches to the horizontal pager before Android starts its
            // overscroll effect. Do not run a full snap tween on a page that's already aligned.
            if (initialVelocity == 0f && pager.currentPageOffsetFraction == 0f) {
                onRemainingDistanceUpdated(0f)
                return 0f
            }
            return with(defaultFling) { performFling(initialVelocity, onRemainingDistanceUpdated) }
        }
    }
}

internal fun Modifier.verticalEdgeSwipes(
    scroll: ScrollableState,
    onUp: (() -> Unit)? = null,
    onDown: (() -> Unit)? = null,
) = pointerInput(scroll, onUp, onDown) {
    val distance = 64.dp.toPx()
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
        // Only a drag that starts at the corresponding edge should trigger an action.
        val startedAtTop = onDown != null && !scroll.canScrollBackward
        val startedAtBottom = onUp != null && !scroll.canScrollForward
        if (!startedAtTop && !startedAtBottom) return@awaitEachGesture
        var initialSwipe: HomeGesture? = null
        while (true) {
            val event = awaitPointerEvent(PointerEventPass.Initial)
            val change = event.changes.singleOrNull() ?: return@awaitEachGesture
            val delta = change.position - down.position
            val horizontal = abs(delta.x)
            val vertical = abs(delta.y)
            if (initialSwipe == null && maxOf(horizontal, vertical) > viewConfiguration.touchSlop) {
                if (change.isConsumed || horizontal >= vertical * HOME_HORIZONTAL_BIAS) return@awaitEachGesture
                initialSwipe = if (delta.y > 0) HomeGesture.DOWN else HomeGesture.UP
            }
            if (!change.pressed) {
                val action = when {
                    initialSwipe == HomeGesture.DOWN && startedAtTop && !scroll.canScrollBackward && delta.y > 0 ->
                        onDown
                    initialSwipe == HomeGesture.UP && startedAtBottom && !scroll.canScrollForward && delta.y < 0 ->
                        onUp
                    else -> null
                }
                if (action != null && !change.isConsumed && vertical >= distance && vertical > horizontal * 1.25f) {
                    change.consume()
                    action()
                }
                break
            }
        }
    }
}
