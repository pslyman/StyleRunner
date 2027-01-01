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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.runtime.rememberCoroutineScope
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
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.util.lerp
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

private const val DRAWER_LAUNCH_HANDOFF_EXPANSION = 0.45f

@Composable
internal fun TilePanel(
    request: TilePanelRequest,
    visible: Boolean,
    durationMillis: Int,
    onClosed: () -> Unit,
    onDismiss: () -> Unit = {},
    pullOffset: () -> Float = { 0f },
    onClosingHandoff: (() -> Boolean)? = null,
    drawer: @Composable (Boolean) -> Unit,
) {
    val expanded = remember(request) { Animatable(0f) }
    var origin by remember { mutableStateOf(Offset.Zero) }
    var ready by remember(request) { mutableStateOf(false) }
    val closed by rememberUpdatedState(onClosed)
    val closingHandoff by rememberUpdatedState(onClosingHandoff)
    val folder = request.content as? TileContent.Folder
    val title = folder?.name ?: stringResource(R.string.all_apps)
    val dismiss by rememberUpdatedState(onDismiss)
    val background = MaterialTheme.colorScheme.background

    LaunchedEffect(request, visible) {
        ready = false
        val handoff = closingHandoff.takeUnless { visible }
        var launchSucceeded: Boolean? = null
        expanded.animateTo(if (visible) 1f else 0f, tween(durationMillis, easing = FastOutSlowInEasing)) {
            if (handoff != null && launchSucceeded == null && value <= DRAWER_LAUNCH_HANDOFF_EXPANSION) {
                launchSucceeded = handoff()
            }
        }
        if (visible) {
            ready = true
        } else {
            val shouldClose = launchSucceeded ?: handoff?.invoke() ?: true
            if (shouldClose) closed()
        }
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
    val focusManager = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    val safe = WindowInsets.safeDrawing
    val inset = 8.dp
    val progress = remember(request) { Animatable(0f) }
    val showHeader by remember { derivedStateOf { progress.value > 0.55f } }
    val closed by rememberUpdatedState(onClosed)
    val dismiss by rememberUpdatedState(onClose)
    val text = store.noteText(note.id)
    var editing by remember(request) { mutableStateOf(true) }
    var fieldValue by remember(request) { mutableStateOf(TextFieldValue(text, TextRange(text.length))) }
    val viewScroll = rememberScrollState()
    val files = store.noteFiles
    val fileState = files.state(note)
    val conflict = fileState as? NoteFileState.Conflict
    var showConflict by remember(conflict) { mutableStateOf(conflict != null) }
    val scope = rememberCoroutineScope()
    val fontScale = store.fontSizes.notes
    val compact = MaterialTheme.typography.bodySmall.scaledBy(fontScale).copy(color = request.text)
    val expandedStyle = MaterialTheme.typography.bodyLarge.scaledBy(fontScale).copy(color = request.text, textAlign = TextAlign.Left)
    LaunchedEffect(request, editing, visible) {
        if (visible && editing && !showConflict) {
            focus.requestFocus()
            keyboard?.show()
        }
    }
    LaunchedEffect(showConflict) { if (showConflict) keyboard?.hide() }
    LaunchedEffect(visible) {
        val target = if (visible) 1f else 0f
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
                        Text(
                            title, Modifier.weight(1f), style = MaterialTheme.typography.titleLarge,
                            maxLines = 1, overflow = TextOverflow.Ellipsis,
                        )
                        IconButton(
                            enabled = visible,
                            onClick = {
                                if (editing) {
                                    focusManager.clearFocus()
                                    keyboard?.hide()
                                    fieldValue = fieldValue.copy(composition = null)
                                }
                                editing = !editing
                            },
                        ) {
                            Icon(
                                painterResource(if (editing) R.drawable.ic_note_view else R.drawable.ic_edit_tile),
                                stringResource(if (editing) R.string.note_view_mode else R.string.edit_note),
                                tint = request.text,
                            )
                        }
                        TextButton(onClick = onClose) { Text(stringResource(R.string.done), color = request.text) }
                    }
                    when (fileState) {
                        is NoteFileState.Conflict -> TextButton(onClick = { showConflict = true }) {
                            Text(stringResource(R.string.note_file_conflict), color = request.text)
                        }
                        NoteFileState.Unavailable -> TextButton(onClick = files::refreshSoon) {
                            Text(stringResource(R.string.note_file_retry), color = request.text)
                        }
                        null -> note.file?.let { Text(it.name, style = MaterialTheme.typography.labelSmall, maxLines = 1) }
                    }
                }
                val body = Modifier.weight(1f).fillMaxWidth()
                if (editing) {
                    val input = if (fieldValue.text == text) fieldValue else fieldValue.copy(text = text, composition = null)
                    // Keep the same text field and its IME connection throughout the resize.
                    NoteInput(
                        input, {
                            fieldValue = it
                            if (it.text != text) files.edit(note, it.text)
                        },
                        if (showHeader) expandedStyle else compact,
                        body.focusRequester(focus),
                    )
                } else {
                    val preview = files.preview(note)
                    val reader = body.verticalScroll(viewScroll)
                    if (preview.isEmpty()) Text(stringResource(R.string.note_view_empty), reader, style = expandedStyle)
                    else NoteMarkdown(preview, expandedStyle, reader)
                }
            }
        }
    }
    if (visible && showConflict && conflict != null) {
        NoteConflictDialog(
            text, conflict.latest,
            onClose = { showConflict = false },
            onChoose = { keepLocal -> scope.launch { files.resolve(note, conflict.latest, keepLocal) } },
        )
    }
}

@Composable
private fun NoteConflictDialog(current: String, latest: String, onClose: () -> Unit, onChoose: (Boolean) -> Unit) {
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(stringResource(R.string.note_file_conflict)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text(stringResource(R.string.note_conflict_message))
                Text(stringResource(R.string.note_current_version), Modifier.padding(top = 12.dp), style = MaterialTheme.typography.titleSmall)
                Text(noteConflictPreview(current))
                Text(stringResource(R.string.note_latest_version), Modifier.padding(top = 12.dp), style = MaterialTheme.typography.titleSmall)
                Text(noteConflictPreview(latest))
            }
        },
        confirmButton = { TextButton(onClick = { onChoose(false) }) { Text(stringResource(R.string.note_use_latest)) } },
        dismissButton = { TextButton(onClick = { onChoose(true) }) { Text(stringResource(R.string.note_keep_current)) } },
    )
}

@Composable
private fun noteConflictPreview(text: String): String = when {
    text.isEmpty() -> stringResource(R.string.note_empty_version)
    text.length > 4000 -> text.take(4000) + "…"
    else -> text
}
