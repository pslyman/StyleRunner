package io.github.pslyman.stylerunner

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.util.lerp
import kotlin.math.roundToInt

@Composable
internal fun TilePanel(
    request: TilePanelRequest,
    visible: Boolean,
    durationMillis: Int,
    onClosed: () -> Unit,
    onDismiss: () -> Unit = {},
    pullOffset: () -> Float = { 0f },
    drawer: @Composable (Boolean) -> Unit,
) {
    val expanded = remember(request) { Animatable(0f) }
    var origin by remember { mutableStateOf(Offset.Zero) }
    var ready by remember(request) { mutableStateOf(false) }
    val closed by rememberUpdatedState(onClosed)
    val folder = request.content as? TileContent.Folder
    val title = folder?.name ?: stringResource(R.string.all_apps)
    val dismiss by rememberUpdatedState(onDismiss)
    val background = MaterialTheme.colorScheme.background

    LaunchedEffect(request, visible) {
        ready = false
        expanded.animateTo(if (visible) 1f else 0f, tween(durationMillis, easing = FastOutSlowInEasing))
        if (visible) ready = true else closed()
    }

    Box(Modifier.fillMaxSize()) {
        Box(
            Modifier.fillMaxSize()
                .drawBehind { if (folder != null) drawRect(Color.Black, alpha = 0.55f * expanded.value) }
                .pointerInput(Unit) { detectTapGestures { dismiss() } },
        )
        Box(
            Modifier.align(Alignment.Center)
                .then(if (folder == null) Modifier.fillMaxSize() else Modifier.padding(horizontal = 24.dp))
                .onGloballyPositioned { origin = it.positionInRoot() },
        ) {
            Box(
                (if (folder == null) Modifier.fillMaxSize() else Modifier)
                    .graphicsLayer {
                        val source = request.origin()
                        val remaining = 1f - expanded.value
                        transformOrigin = TransformOrigin(0f, 0f)
                        if (!source.isEmpty && size.width > 0f && size.height > 0f) {
                            translationX = (source.left - origin.x) * remaining
                            translationY = (source.top - origin.y) * remaining
                            scaleX = 1f + (source.width / size.width - 1f) * remaining
                            scaleY = 1f + (source.height / size.height - 1f) * remaining
                        } else {
                            translationY = size.height * 0.28f * remaining
                            alpha = expanded.value
                        }
                        translationY += pullOffset() * expanded.value
                        shape = RoundedCornerShape(request.cornerRadius * remaining)
                        clip = true
                    }
                    .drawBehind { drawRect(lerp(request.background, background, expanded.value)) }
                    .pointerInput(Unit) { detectTapGestures {} }
                    .semantics { paneTitle = title },
            ) {
                // Let the tile surface move first so text stays legible as the panel opens.
                Box(
                    (if (folder == null) Modifier.fillMaxSize() else Modifier).graphicsLayer {
                        alpha = if (request.origin().isEmpty) 1f else ((expanded.value - 0.4f) / 0.6f).coerceIn(0f, 1f)
                    },
                ) {
                    drawer(ready)
                }
            }
        }
    }
}

@Composable
internal fun NotePanel(
    request: TilePanelRequest,
    store: HomeStore,
    visible: Boolean,
    durationMillis: Int,
    onClose: () -> Unit,
    onClosed: () -> Unit,
) {
    val note = request.content as TileContent.StickyNote
    val focus = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    val safe = WindowInsets.safeDrawing
    val inset = 8.dp
    var expanded by remember(request) { mutableStateOf(!request.inline) }
    val progress = remember(request) { Animatable(0f) }
    val showHeader by remember { derivedStateOf { progress.value > 0.55f } }
    val closed by rememberUpdatedState(onClosed)
    val dismiss by rememberUpdatedState(onClose)
    val text = store.noteText(note.id)
    val fontScale = store.fontSizes.notes
    val compact = MaterialTheme.typography.bodySmall.scaledBy(fontScale).copy(color = request.text)
    val start = request.origin()
    val padding = with(LocalDensity.current) { inset.roundToPx() * 2 }
    val overflow = if (!expanded && visible) noteOverflows(
        text, compact, Constraints(
            maxWidth = (start.width.roundToInt() - padding).coerceAtLeast(0),
            maxHeight = (start.height.roundToInt() - padding).coerceAtLeast(0),
        ),
    ) else false
    LaunchedEffect(overflow) { if (overflow) expanded = true }
    LaunchedEffect(request) {
        focus.requestFocus()
        keyboard?.show()
    }
    LaunchedEffect(visible, expanded) {
        val target = if (visible && expanded) 1f else 0f
        if (progress.value != target) {
            progress.animateTo(target, tween(durationMillis, easing = FastOutSlowInEasing))
        }
        if (!visible) closed()
    }
    val title = stringResource(R.string.sticky_note)
    Box(Modifier.fillMaxSize()) {
        Box(Modifier.fillMaxSize().drawBehind { drawRect(Color.Black, alpha = 0.60f * progress.value) }
            .pointerInput(Unit) { detectTapGestures { dismiss() } })
        CompositionLocalProvider(LocalContentColor provides request.text) {
            Column(
                Modifier.layout { measurable, constraints ->
                    val edge = 16.dp.roundToPx()
                    val left = safe.getLeft(this, layoutDirection) + edge
                    val right = constraints.maxWidth - safe.getRight(this, layoutDirection) - edge
                    val top = safe.getTop(this)
                    val bottom = (constraints.maxHeight - safe.getBottom(this)).coerceAtLeast(top + 1)
                    val verticalMargin = edge.coerceAtMost((bottom - top - 1) / 2)
                    val targetHeight = bottom - top - verticalMargin * 2
                    val targetY = top + verticalMargin
                    val source = request.origin()
                    val compactHeight = source.height.roundToInt().coerceIn(1, bottom - top)
                    val compactY = source.top.roundToInt().coerceIn(top, bottom - compactHeight)
                    val fraction = progress.value
                    val width = lerp(source.width.roundToInt(), (right - left).coerceAtLeast(1), fraction).coerceAtLeast(1)
                    val height = lerp(compactHeight, targetHeight, fraction)
                    val child = measurable.measure(Constraints.fixed(width, height))
                    layout(constraints.maxWidth, constraints.maxHeight) {
                        child.place(lerp(source.left.roundToInt(), left, fraction), lerp(compactY, targetY, fraction))
                    }
                 }.clip(RoundedCornerShape(request.cornerRadius)).background(request.background).pointerInput(Unit) { detectTapGestures {} }
                    .semantics { paneTitle = title }.padding(inset),
            ) {
                if (showHeader) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(title, Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
                        TextButton(onClick = onClose) { Text(stringResource(R.string.done), color = request.text) }
                    }
                }
                // Keep the same text field and its IME connection throughout the resize.
                NoteInput(
                    text, { store.writeNote(note.id, it) },
                    if (showHeader) MaterialTheme.typography.bodyLarge.scaledBy(fontScale).copy(color = request.text) else compact,
                    Modifier.weight(1f).fillMaxWidth().focusRequester(focus),
                )
            }
        }
    }
}
