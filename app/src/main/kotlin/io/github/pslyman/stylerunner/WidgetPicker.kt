package io.github.pslyman.stylerunner

import android.content.Context
import android.os.Build
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.RemoteViews
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

@Composable
internal fun WidgetPicker(
    widgets: HomeWidgets,
    colors: HomeColors,
    onClose: () -> Unit,
    onNote: () -> Unit,
    onClock: () -> Unit,
    onAllApps: () -> Unit,
    onFolder: () -> Unit,
    onWidget: (WidgetChoice) -> Unit,
) {
    val choices by produceState<List<WidgetChoice>?>(null, widgets) {
        value = withContext(Dispatchers.IO) { widgets.available() }
    }
    var query by remember { mutableStateOf("") }
    val search = query.trim()
    val builtInName = stringResource(R.string.app_name)
    val note = stringResource(R.string.sticky_note)
    val clock = stringResource(R.string.clock_date)
    val allApps = stringResource(R.string.all_apps)
    val folder = stringResource(R.string.folder)
    val builtIns = listOf(note to onNote, clock to onClock, allApps to onAllApps, folder to onFolder)
        .filter { (name, _) -> builtInName.contains(search, true) || name.contains(search, true) }
    val groups = remember(choices, search) {
        choices.orEmpty().filter { it.label.contains(search, true) || it.providerName.contains(search, true) }
            .groupBy { it.info.provider.packageName }
    }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(stringResource(R.string.pick_widget)) },
        text = {
            Column {
                OutlinedTextField(
                    query, { query = it }, Modifier.fillMaxWidth(),
                    label = { Text(stringResource(R.string.search_widgets)) }, singleLine = true,
                )
                LazyColumn(Modifier.fillMaxWidth().heightIn(max = 400.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    if (builtIns.isNotEmpty()) item(key = "built-in") { WidgetGroupHeading(builtInName) }
                    items(builtIns, key = { it.first }) { (label, action) ->
                        WidgetCard(label, stringResource(R.string.built_in_widget), action) {
                            if (label == clock) {
                                ClockDateFace(Color(colors.text), Modifier.size(164.dp, 88.dp).background(Color(colors.tile)))
                            } else {
                                val isNote = label == note
                                BuiltInPreview(colors, if (isNote) stringResource(R.string.note_placeholder) else label, note = isNote)
                            }
                        }
                    }
                    for ((packageName, members) in groups) {
                        item(key = packageName) { WidgetGroupHeading(members.first().providerName) }
                        items(members, key = { it.info.provider.flattenToString() }) { choice ->
                            val info = choice.info
                            val subtitle = if (Build.VERSION.SDK_INT >= 31 && info.targetCellWidth > 0 && info.targetCellHeight > 0) {
                                stringResource(R.string.widget_suggested_size, info.targetCellWidth, info.targetCellHeight)
                            } else null
                            WidgetCard(choice.label, subtitle, onClick = { onWidget(choice) }) {
                                val preview by produceState<WidgetPreview?>(null, widgets, choice) {
                                    value = withContext(Dispatchers.IO) { widgets.preview(choice) }
                                }
                                preview?.let { loaded ->
                                    key(loaded) {
                                        AndroidView(factory = { loaded.createView(it) }, modifier = Modifier.fillMaxSize())
                                    }
                                }
                            }
                        }
                    }
                    if (choices == null) {
                        item(key = "loading") { Text(stringResource(R.string.loading_choices)) }
                    } else if (builtIns.isEmpty() && groups.isEmpty()) {
                        item(key = "empty") { Text(stringResource(R.string.no_widgets_found)) }
                    }
                }
            }
        },
        confirmButton = { CancelButton(onClose) },
    )
}

@Composable
private fun WidgetGroupHeading(name: String) {
    Text(name, Modifier.padding(top = 8.dp).semantics { heading() }, style = MaterialTheme.typography.titleMedium)
}

@Composable
private fun WidgetCard(
    label: String,
    subtitle: String?,
    onClick: () -> Unit,
    preview: @Composable () -> Unit,
) {
    Column(Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onClick)) {
        Text(label, style = MaterialTheme.typography.bodyLarge)
        if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.bodySmall)
        Box(
            Modifier.padding(top = 5.dp).fillMaxWidth().height(104.dp).clipToBounds()
                .background(MaterialTheme.colorScheme.surfaceVariant),
            contentAlignment = Alignment.Center,
        ) { preview() }
    }
}

@Composable
private fun BuiltInPreview(colors: HomeColors, label: String, note: Boolean = false) {
    Box(
        Modifier.size(width = if (note) 144.dp else 88.dp, height = 88.dp).background(Color(colors.tile)),
        contentAlignment = if (note) Alignment.TopStart else Alignment.BottomStart,
    ) {
        Text(label, Modifier.padding(8.dp), color = Color(colors.text),
            style = if (note) MaterialTheme.typography.bodySmall else MaterialTheme.typography.titleMedium)
    }
}

private fun WidgetPreview.createView(context: Context): FrameLayout {
    val frame = object : FrameLayout(context) {
        override fun dispatchTouchEvent(event: MotionEvent): Boolean = false
    }.apply {
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        descendantFocusability = FrameLayout.FOCUS_BLOCK_DESCENDANTS
    }
    fun inflate(remote: RemoteViews?): View? = try {
        remote?.apply(context, frame)
    } catch (_: RuntimeException) {
        null
    }

    val child = inflate(generated) ?: inflate(layout) ?: image?.let { drawable ->
        ImageView(context).apply {
            scaleType = ImageView.ScaleType.FIT_CENTER
            setImageDrawable(drawable)
        }
    } ?: inflate(initial) ?: icon?.let { drawable ->
        val size = (40 * context.resources.displayMetrics.density).roundToInt()
        ImageView(context).apply {
            layoutParams = FrameLayout.LayoutParams(size, size, Gravity.CENTER)
            setImageDrawable(drawable)
        }
    }
    if (child != null) {
        val params = child.layoutParams as? FrameLayout.LayoutParams
            ?: FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT)
        params.gravity = Gravity.CENTER
        frame.addView(child, params)
    }
    return frame
}
