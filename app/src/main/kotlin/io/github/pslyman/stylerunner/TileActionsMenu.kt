package io.github.pslyman.stylerunner

import android.content.pm.ShortcutInfo
import androidx.annotation.DrawableRes
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.lerp
import androidx.core.graphics.ColorUtils
import kotlin.math.roundToInt

internal data class TileActionsRequest(
    val pageId: String,
    val tile: Tile,
    val label: String,
    val origin: Rect,
    val background: Color,
    val text: Color,
)

@Composable
internal fun TileActionsMenu(
    request: TileActionsRequest,
    cornerRadius: Dp,
    visible: Boolean,
    onDismiss: () -> Unit,
    onClosed: () -> Unit,
    onAppInfo: (() -> Unit)?,
    appShortcuts: List<ShortcutInfo>,
    onOpenAppShortcut: (ShortcutInfo) -> Unit,
    launcherTools: @Composable RowScope.() -> Unit,
) {
    val expansion = remember(request) { Animatable(0f) }
    val dismiss by rememberUpdatedState(onDismiss)
    val closed by rememberUpdatedState(onClosed)
    LaunchedEffect(request, visible) {
        expansion.animateTo(
            if (visible) 1f else 0f,
            tween(if (visible) 190 else 135, easing = FastOutSlowInEasing),
        )
        if (!visible) closed()
    }

    val scheme = MaterialTheme.colorScheme
    val background = request.background.compositeOver(scheme.surface)
    val preferredText = request.text.compositeOver(background)
    val text = when {
        ColorUtils.calculateContrast(preferredText.toArgb(), background.toArgb()) >= 4.5 -> preferredText
        background.luminance() > 0.179f -> Color.Black
        else -> Color.White
    }
    val insets = WindowInsets.safeDrawing
    Box(Modifier.fillMaxSize()) {
        Box(
            Modifier.matchParentSize()
                .drawBehind { drawRect(Color.Black, alpha = 0.38f * expansion.value) }
                .pointerInput(Unit) { detectTapGestures { dismiss() } },
        )
        Layout(
            modifier = Modifier.fillMaxSize(),
            content = {
                MaterialTheme(colorScheme = scheme.copy(onSurface = text, onSurfaceVariant = text, primary = text)) {
                    Surface(
                        modifier = Modifier.semantics { paneTitle = request.label }.pointerInput(Unit) { detectTapGestures {} },
                        shape = RoundedCornerShape(cornerRadius),
                        color = background,
                        contentColor = text,
                        shadowElevation = 8.dp,
                    ) {
                        Column(
                            Modifier.graphicsLayer { alpha = expansion.value }
                                .verticalScroll(rememberScrollState())
                                .padding(horizontal = 16.dp, vertical = 8.dp),
                        ) {
                            Row(
                                Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    request.label,
                                    Modifier.weight(1f).padding(vertical = 8.dp).semantics { heading() },
                                    style = MaterialTheme.typography.titleLarge,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                if (onAppInfo != null) {
                                    TileMenuButton(R.drawable.ic_app_info, stringResource(R.string.app_info), onClick = onAppInfo)
                                }
                            }
                            HorizontalDivider(color = text.copy(alpha = 0.28f))
                            SettingsHeading(stringResource(R.string.launcher_tools))
                            Row(
                                Modifier.fillMaxWidth().height(IntrinsicSize.Min).padding(bottom = 8.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                content = launcherTools,
                            )
                            if (appShortcuts.isNotEmpty()) {
                                HorizontalDivider(color = text.copy(alpha = 0.28f))
                                SettingsHeading(stringResource(R.string.native_app_shortcuts))
                                for (shortcut in appShortcuts) {
                                    MenuAction(shortcut.shortLabel?.toString() ?: shortcut.id) {
                                        onOpenAppShortcut(shortcut)
                                    }
                                }
                            }
                        }
                    }
                }
            },
        ) { children, constraints ->
            val width = constraints.maxWidth
            val height = constraints.maxHeight
            val margin = 8.dp.roundToPx()
            val left = (insets.getLeft(this, layoutDirection) + margin).coerceAtMost(width)
            val right = (width - insets.getRight(this, layoutDirection) - margin).coerceAtLeast(left)
            val top = (insets.getTop(this) + margin).coerceAtMost(height)
            val bottom = (height - insets.getBottom(this) - margin).coerceAtLeast(top)
            val source = request.origin
            val menuWidth = source.width.roundToInt().coerceIn(232.dp.roundToPx(), 320.dp.roundToPx())
                .coerceAtMost(right - left)
            val menu = children.single().measure(Constraints.fixedWidth(menuWidth).copy(maxHeight = bottom - top))
            val alignedX = if (layoutDirection == LayoutDirection.Ltr) source.left else source.right - menu.width
            val x = alignedX.roundToInt().coerceIn(left, right - menu.width)
            val below = source.bottom.roundToInt() + margin
            val above = source.top.roundToInt() - margin - menu.height
            val y = when {
                below in top..(bottom - menu.height) -> below
                above in top..(bottom - menu.height) -> above
                else -> source.top.roundToInt().coerceIn(top, bottom - menu.height)
            }
            layout(width, height) {
                if (menu.width > 0 && menu.height > 0) {
                    menu.placeWithLayer(x, y) {
                        val progress = expansion.value
                        transformOrigin = TransformOrigin(0f, 0f)
                        translationX = (source.left - x) * (1f - progress)
                        translationY = (source.top - y) * (1f - progress)
                        scaleX = lerp(source.width / size.width, 1f, progress)
                        scaleY = lerp(source.height / size.height, 1f, progress)
                    }
                }
            }
        }
    }
}

@Composable
internal fun RowScope.TileLauncherTool(@DrawableRes icon: Int, label: String, onClick: () -> Unit) {
    val shape = RoundedCornerShape(4.dp)
    TileMenuButton(
        icon, label,
        Modifier.weight(1f).fillMaxHeight().sizeIn(minHeight = 64.dp).clip(shape)
            .border(1.dp, MaterialTheme.colorScheme.onSurface.copy(alpha = 0.40f), shape),
        onClick,
    )
}

@Composable
private fun TileMenuButton(
    @DrawableRes icon: Int,
    label: String,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    Column(
        modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 6.dp, vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Icon(painterResource(icon), contentDescription = null, modifier = Modifier.size(20.dp))
        Text(label, style = MaterialTheme.typography.labelMedium, textAlign = TextAlign.Center)
    }
}
