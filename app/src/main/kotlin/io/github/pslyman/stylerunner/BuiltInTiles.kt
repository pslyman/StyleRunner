package io.github.pslyman.stylerunner

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.AbsoluteAlignment
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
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
    panelColor: Color = Color(tile.backgroundColor ?: colors.tile),
    onEdit: () -> Unit,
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
            Box(
                bounds.clickable(role = Role.Button) { if (editing) onEdit() else open(false) },
                contentAlignment = labelPosition.alignment,
            ) {
                Text(
                    if (content is TileContent.Folder) content.name else stringResource(R.string.all_apps),
                    Modifier.padding(tileLabelPadding),
                    color = textColor, style = MaterialTheme.typography.titleMedium.scaledBy(store.fontSizes.appLabels),
                    maxLines = 2, textAlign = labelPosition.textAlign, overflow = TextOverflow.Ellipsis,
                )
            }
        }
        is TileContent.StickyNote -> StickyNoteTile(
            text = store.noteText(content.id),
            fontScale = store.fontSizes.notes,
            editing = editing, textColor = textColor,
            modifier = bounds, onEdit = onEdit, onOpen = open,
        )
        else -> Unit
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
                .clickable(
                    role = Role.Button,
                    onClickLabel = if (!editing && overflow) expandLabel else editLabel,
                ) { if (editing) onEdit() else onOpen(!overflow) },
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
