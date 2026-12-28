package io.github.pslyman.stylerunner

import android.content.ComponentName
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.AbsoluteAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.coroutines.coroutineContext
import kotlin.math.abs

internal val tileLabelPadding = 8.dp

internal data class TilePanelRequest(
    val content: TileContent,
    val origin: () -> Rect,
    val background: Color,
    val text: Color,
    val inline: Boolean = false,
    val cornerRadius: Dp = 0.dp,
)

internal class DrawerTileOrigins {
    private val sources = mutableMapOf<Pair<String, Cell>, TilePanelRequest>()

    fun register(pageId: String, cell: Cell, request: TilePanelRequest) {
        sources[pageId to cell] = request
    }

    fun unregister(pageId: String, cell: Cell, request: TilePanelRequest) {
        sources.remove(pageId to cell, request)
    }

    fun visibleOn(page: HomePage): TilePanelRequest? = sources.asSequence()
        .filter { it.key.first == page.id }
        .sortedWith(compareBy({ it.key.second.row }, { it.key.second.column }))
        .firstOrNull { (_, request) -> !request.origin().isEmpty }?.value
}

@Composable
internal fun BuiltInTile(
    tile: Tile,
    pageId: String,
    drawerOrigins: DrawerTileOrigins,
    store: HomeStore,
    colors: HomeColors,
    editing: Boolean,
    modifier: Modifier,
    entries: Map<ComponentName, AppEntry>,
    animateFolderPreview: Boolean,
    panelColor: Color = Color(tile.backgroundColor ?: colors.tile),
    onEdit: () -> Unit,
    onActions: (String) -> Unit,
    onOpen: (TilePanelRequest) -> Unit,
) {
    var origin by remember { mutableStateOf(Rect.Zero) }
    val textColor = Color(tile.textColor ?: colors.text)
    val labelPosition = store.tileLabelPosition
    val radius = store.tileCornerRadius.dp
    val request = remember(tile.content, panelColor, textColor, radius) {
        TilePanelRequest(tile.content, { origin }, panelColor, textColor, cornerRadius = radius)
    }
    val open: (Boolean) -> Unit = { inline -> onOpen(request.copy(inline = inline)) }
    val bounds = modifier.onGloballyPositioned {
        origin = if (tile.content == TileContent.AllApps) it.boundsInRoot()
        else Rect(it.positionInRoot(), Size(it.size.width.toFloat(), it.size.height.toFloat()))
    }
    if (tile.content == TileContent.AllApps) DisposableEffect(drawerOrigins, pageId, tile.cell, request) {
        drawerOrigins.register(pageId, tile.cell, request)
        onDispose { drawerOrigins.unregister(pageId, tile.cell, request) }
    }
    when (val content = tile.content) {
        TileContent.AllApps, is TileContent.Folder -> {
            val folder = content as? TileContent.Folder
            val label = folder?.name ?: stringResource(R.string.all_apps)
            val preview = folder?.preview ?: FolderPreview.ICON_OR_LABEL
            val members = folder?.apps.orEmpty()
            val icon = if (preview == FolderPreview.ICON_OR_LABEL) rememberPackedIcon(folder?.packedIcon) else null
            Box(
                bounds.combinedClickable(
                    role = Role.Button,
                    onLongClickLabel = stringResource(R.string.tile_actions),
                    onLongClick = if (editing) null else { { onActions(label) } },
                    onClick = { if (editing) onEdit() else open(false) },
                ),
            ) {
                TileIconContents(
                    label, textColor, labelPosition,
                    showIcon = icon != null || (preview != FolderPreview.ICON_OR_LABEL && members.isNotEmpty()),
                    compactLabel = folder != null,
                ) { slotModifier ->
                    val previewModifier = slotModifier.clearAndSetSemantics {}
                    when (preview) {
                        FolderPreview.ICON_OR_LABEL ->
                            AppIcon(icon, label, Modifier.size(32.dp).then(previewModifier), textColor)
                        FolderPreview.CASCADE ->
                            FolderCascade(members, entries, textColor, previewModifier)
                        FolderPreview.CAROUSEL ->
                            FolderCarousel(members, entries, textColor, animateFolderPreview, previewModifier)
                    }
                }
            }
        }
        is TileContent.StickyNote -> StickyNoteTile(
            text = store.noteText(content.id),
            fontScale = store.fontSizes.notes,
            editing = editing, textColor = textColor,
            modifier = bounds, onEdit = onEdit, onActions = onActions, onOpen = open,
        )
        else -> Unit
    }
}

@Composable
private fun FolderCascade(
    members: List<FolderApp>,
    entries: Map<ComponentName, AppEntry>,
    textColor: Color,
    modifier: Modifier,
) {
    BoxWithConstraints(modifier) {
        val sideInset = minOf(tileLabelPadding, maxWidth / 6)
        val verticalInset = minOf(tileLabelPadding, maxHeight / 10)
        val width = maxWidth - sideInset * 2
        val height = maxHeight - verticalInset * 2
        val upright = height > width * 1.4f
        val preferredSize = if (upright) minOf(42.dp, width * 0.67f) else minOf(36.dp, width * 0.54f)
        val iconSize = minOf(preferredSize, height)
        if (iconSize <= 0.dp || members.isEmpty()) return@BoxWithConstraints

        val length = if (upright) height else width
        val breadth = if (upright) width else height
        // Keep most of each icon visible; fit fewer icons rather than compressing the stack.
        val step = iconSize * 0.84f
        val count = minOf(members.size, 1 + ((length - iconSize) / step).toInt())
        val progressLength = step * (count - 1)
        val stagger = if (count > 1) minOf(iconSize * 0.28f, breadth - iconSize) else 0.dp
        val stackWidth = iconSize + if (upright) stagger else progressLength
        val stackHeight = iconSize + if (upright) progressLength else stagger
        Box(Modifier.padding(vertical = verticalInset).size(stackWidth, stackHeight)) {
            for (index in count - 1 downTo 0) {
                val member = members[index]
                val icon = rememberAppIcon(entries[member.component], member.component)
                val along = step * index
                val across = stagger * (index.toFloat() / (count - 1).coerceAtLeast(1))
                val offset = if (upright) Modifier.offset(x = across, y = along) else Modifier.offset(x = along, y = across)
                AppIcon(icon, member.label, offset.size(iconSize), textColor)
            }
        }
    }
}

@Composable
private fun FolderCarousel(
    members: List<FolderApp>,
    entries: Map<ComponentName, AppEntry>,
    textColor: Color,
    animate: Boolean,
    modifier: Modifier,
) {
    if (members.size == 1) {
        FolderCascade(members, entries, textColor, modifier)
        return
    }
    BoxWithConstraints(modifier) {
        val iconSize = minOf(38.dp, maxWidth * 0.52f, maxHeight * 0.74f)
        if (iconSize <= 0.dp || members.isEmpty()) return@BoxWithConstraints

        val gap = minOf(12.dp, iconSize / 3)
        val crestDrop = minOf(10.dp, iconSize / 4)
        val inset = minOf(4.dp, (maxHeight - iconSize - crestDrop) / 2)
        val density = LocalDensity.current
        val speed = with(density) { 22.dp.toPx() }
        val halfWidth = with(density) { maxWidth.roundToPx() / 2f }
        val iconWidth = with(density) { iconSize.roundToPx() }
        val pitch = with(density) { iconWidth + gap.roundToPx() }
        val dropPx = with(density) { crestDrop.toPx() }
        key(members) {
            val strip = rememberLazyListState()
            LaunchedEffect(strip, speed, animate) {
                if (!animate) return@LaunchedEffect
                val motionScale = coroutineContext[MotionDurationScale]
                strip.scroll {
                    var previousFrame = withFrameNanos { it }
                    while (true) {
                        val frame = withFrameNanos { it }
                        val seconds = ((frame - previousFrame) / 1_000_000_000f).coerceIn(0f, 0.05f)
                        previousFrame = frame
                        val scale = motionScale?.scaleFactor ?: 1f
                        if (scale > 0f) scrollBy(speed * seconds / scale)
                    }
                }
            }
            // Repeat lazily so even wide tiles with few members can fill the crest.
            LazyRow(
                Modifier.fillMaxWidth().height(iconSize + crestDrop + inset * 2).clipToBounds().padding(vertical = inset),
                state = strip,
                horizontalArrangement = Arrangement.spacedBy(gap),
                userScrollEnabled = false,
                overscrollEffect = null,
            ) {
                items(Int.MAX_VALUE) { index ->
                    val member = members[index % members.size]
                    val icon = rememberAppIcon(entries[member.component], member.component)
                    AppIcon(icon, member.label, Modifier.size(iconSize).graphicsLayer {
                        // Read the scroll position here so motion updates the layer without recomposing the strip.
                        val center = (index - strip.firstVisibleItemIndex) * pitch -
                            strip.firstVisibleItemScrollOffset + iconWidth / 2f
                        val edge = (abs(center - halfWidth) / halfWidth).coerceIn(0f, 1f)
                        val fade = ((edge - 0.55f) / 0.45f).coerceIn(0f, 1f)
                        translationY = dropPx * edge * edge
                        alpha = 1f - fade * fade * (3f - 2f * fade)
                    }, textColor)
                }
            }
        }
    }
}

@Composable
private fun StickyNoteTile(
    text: String,
    fontScale: Int,
    editing: Boolean,
    textColor: Color,
    modifier: Modifier,
    onEdit: () -> Unit,
    onActions: (String) -> Unit,
    onOpen: (Boolean) -> Unit,
) {
    val style = MaterialTheme.typography.bodySmall.scaledBy(fontScale).copy(color = textColor, textAlign = TextAlign.Left)
    val noteLabel = stringResource(R.string.sticky_note)
    val expandLabel = stringResource(R.string.expand_note)
    val density = LocalDensity.current

    val inset = tileLabelPadding
    val empty = text.isEmpty()
    BoxWithConstraints(modifier) {
        val limit = with(density) {
            val padding = inset.roundToPx() * 2
            Constraints(
                maxWidth = (constraints.maxWidth - padding).coerceAtLeast(0),
                maxHeight = (constraints.maxHeight - padding).coerceAtLeast(0),
            )
        }
        val overflow = noteOverflows(text, style, limit)
        val editLabel = stringResource(R.string.edit_note)
        Box(
            Modifier.fillMaxSize().semantics { if (text.isEmpty()) contentDescription = noteLabel }
                .combinedClickable(
                    role = Role.Button,
                    onClickLabel = if (!editing && overflow) expandLabel else editLabel,
                    onLongClickLabel = stringResource(R.string.tile_actions),
                    onLongClick = if (editing) null else { { onActions(noteLabel) } },
                    onClick = { if (editing) onEdit() else onOpen(!overflow) },
                ),
            contentAlignment = AbsoluteAlignment.TopLeft,
        ) {
            Text(
                text.ifEmpty { stringResource(R.string.note_placeholder) },
                Modifier.padding(inset),
                style = if (empty) {
                    style.copy(color = textColor.copy(alpha = 0.65f))
                } else style,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
internal fun noteOverflows(text: String, style: TextStyle, limit: Constraints): Boolean {
    val measurer = rememberTextMeasurer(cacheSize = 0)
    return remember(measurer, text, style, limit) {
        text.isNotEmpty() && measurer.measure(
            text = text, style = style, overflow = TextOverflow.Ellipsis, constraints = limit,
        ).hasVisualOverflow
    }
}

@Composable
internal fun NoteInput(
    text: String,
    onChange: (String) -> Unit,
    style: TextStyle,
    modifier: Modifier = Modifier,
) {
    val description = stringResource(R.string.note_text)
    var fieldValue by remember { mutableStateOf(TextFieldValue(text, TextRange(text.length))) }
    val empty = text.isEmpty()
    val inputStyle = style.copy(textAlign = TextAlign.Left)
    BasicTextField(
        value = if (fieldValue.text == text) fieldValue else fieldValue.copy(text = text),
        onValueChange = {
            fieldValue = it
            if (it.text != text) onChange(it.text)
        },
        modifier = modifier.semantics { contentDescription = description },
        textStyle = inputStyle,
        cursorBrush = SolidColor(style.color),
        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
        decorationBox = { field ->
            Box(
                Modifier.fillMaxSize(),
                contentAlignment = AbsoluteAlignment.TopLeft,
            ) {
                Box(Modifier.fillMaxWidth()) {
                    if (empty) Text(
                        stringResource(R.string.note_placeholder),
                        Modifier.fillMaxWidth(),
                        style = inputStyle.copy(color = style.color.copy(alpha = 0.65f)),
                    )
                    field()
                }
            }
        },
    )
}
