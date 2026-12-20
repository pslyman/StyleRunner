package io.github.pslyman.stylerunner

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.pager.PagerState
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import kotlin.math.abs

internal fun Modifier.homeSwipes(
    scroll: LazyListState,
    pager: PagerState,
    direction: Int,
    onPageSwipe: (Int) -> Unit,
    onVerticalSwipe: (HomeGesture) -> Unit,
) = pointerInput(scroll, pager, direction, onPageSwipe, onVerticalSwipe) {
    val distance = 64.dp.toPx()
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
        val startedAtTop = !scroll.canScrollBackward
        val startedAtBottom = !scroll.canScrollForward
        val page = pager.settledPage
        val startedOnSettledPage = !pager.isScrollInProgress
        val row = scroll.firstVisibleItemIndex
        val scrollOffset = scroll.firstVisibleItemScrollOffset
        var initialSwipe: HomeGesture? = null
        var passedSlop = false
        while (true) {
            val event = awaitPointerEvent(PointerEventPass.Initial)
            val change = event.changes.singleOrNull() ?: return@awaitEachGesture
            val delta = change.position - down.position
            val horizontal = abs(delta.x)
            val vertical = abs(delta.y)
            if (!passedSlop && maxOf(horizontal, vertical) > viewConfiguration.touchSlop) {
                passedSlop = true
                if (vertical > horizontal) initialSwipe = if (delta.y > 0) HomeGesture.DOWN else HomeGesture.UP
            }
            if (!change.pressed) {
                val verticalSwipe = when {
                    initialSwipe == HomeGesture.DOWN && startedAtTop && !scroll.canScrollBackward && delta.y > 0 ->
                        HomeGesture.DOWN
                    initialSwipe == HomeGesture.UP && startedAtBottom && !scroll.canScrollForward && delta.y < 0 ->
                        HomeGesture.UP
                    else -> null
                }
                if (verticalSwipe != null && vertical >= distance && vertical > horizontal * 1.25f) {
                    change.consume()
                    onVerticalSwipe(verticalSwipe)
                } else if (startedOnSettledPage && !pager.isScrollInProgress && pager.settledPage == page &&
                    horizontal >= distance && horizontal >= vertical * 0.9f
                ) {
                    // If the vertical list won the initial drag, recognize a near-horizontal
                    // release here. Leave accepted pager drags and predominantly vertical swipes alone.
                    val target = page + (if (delta.x < 0) direction else -direction)
                    if (target in 0 until pager.pageCount) {
                        change.consume()
                        if (scroll.firstVisibleItemIndex != row || scroll.firstVisibleItemScrollOffset != scrollOffset) {
                            scroll.requestScrollToItem(row, scrollOffset)
                        }
                        onPageSwipe(target)
                    }
                }
                break
            }
        }
    }
}
