package io.github.pslyman.stylerunner

import android.os.Build
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt

enum class TileLaunch(@get:StringRes val label: Int, @get:StringRes val description: Int? = null) {
    TILE_FEEDBACK(R.string.launch_tile_feedback, R.string.launch_tile_feedback_description),
    TILE_NATIVE_OVERLAP(R.string.launch_tile_native_overlap, R.string.launch_tile_native_overlap_description),
    TILE_FADE(R.string.launch_tile_fade, R.string.launch_tile_fade_description),
    SYSTEM(R.string.launch_system, R.string.launch_system_description),
    SCALE(R.string.launch_scale),
    CLIP(R.string.launch_clip);

    val expandsTile get() = this == TILE_FEEDBACK || this == TILE_NATIVE_OVERLAP || this == TILE_FADE

    companion object {
        val available = if (Build.VERSION.SDK_INT >= 36) entries.filterNot { it == SCALE || it == CLIP } else entries
    }
}

internal val animationDurationRange = 100..800
private const val ANIMATION_DURATION_STEP = 25

internal enum class MotionAnimation(
    val preferenceKey: String,
    @get:StringRes val label: Int,
    val defaultMillis: Int,
) {
    PAGE_SWIPE("pageSwipeDuration", R.string.motion_page_swipe, 250),
    TO_START("returnToStartDuration", R.string.motion_to_start, 375),
    TILE_PANEL("tilePanelDuration", R.string.motion_tile_panel, 325),
    APP_LAUNCH("appLaunchDuration", R.string.motion_app_launch, 300),
    APP_RETURN("appReturnDuration", R.string.motion_app_return, 525),
}

internal data class MotionSettings(
    val bendTiles: Boolean,
    val launch: TileLaunch,
    val returnToTile: Boolean,
    val durations: Map<MotionAnimation, Int> = emptyMap(),
) {
    fun duration(animation: MotionAnimation) = durations[animation] ?: animation.defaultMillis
}

private enum class MotionPage { OPENING, SPEEDS }

@Composable
internal fun MotionEditor(settings: MotionSettings, onChange: (MotionSettings) -> Unit, onClose: () -> Unit) {
    var page by rememberSaveable { mutableStateOf<MotionPage?>(null) }
    val back = { page = null }
    when (page) {
        MotionPage.OPENING -> AppOpeningPicker(settings.launch, { onChange(settings.copy(launch = it)) }, back)
        MotionPage.SPEEDS -> AnimationSpeedsEditor(settings, onChange, back)
        null -> AlertDialog(
            onDismissRequest = onClose,
            title = { Text(stringResource(R.string.motion)) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    MenuAction(
                        stringResource(R.string.tile_launch_style), stringResource(settings.launch.label), opensPage = true,
                    ) { page = MotionPage.OPENING }
                    MenuAction(stringResource(R.string.animation_speeds), opensPage = true) { page = MotionPage.SPEEDS }
                    ToggleOption(stringResource(R.string.bend_tiles), settings.bendTiles) {
                        onChange(settings.copy(bendTiles = it))
                    }
                    ToggleOption(stringResource(R.string.return_to_tile), settings.returnToTile) {
                        onChange(settings.copy(returnToTile = it))
                    }
                    Text(stringResource(R.string.return_to_tile_description), style = MaterialTheme.typography.bodySmall)
                }
            },
            confirmButton = { TextButton(onClick = onClose) { Text(stringResource(R.string.done)) } },
        )
    }
}

@Composable
private fun AppOpeningPicker(style: TileLaunch, onChoose: (TileLaunch) -> Unit, onClose: () -> Unit) {
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(stringResource(R.string.tile_launch_style)) },
        text = {
            Column(Modifier.selectableGroup().verticalScroll(rememberScrollState())) {
                for (option in TileLaunch.available) {
                    RadioOption(
                        stringResource(option.label), selected = style == option,
                        description = option.description?.let { stringResource(it) },
                    ) { onChoose(option) }
                }
            }
        },
        confirmButton = { TextButton(onClick = onClose) { Text(stringResource(R.string.done)) } },
    )
}

@Composable
private fun AnimationSpeedsEditor(settings: MotionSettings, onChange: (MotionSettings) -> Unit, onClose: () -> Unit) {
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(stringResource(R.string.animation_speeds)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text(stringResource(R.string.animation_speeds_description), style = MaterialTheme.typography.bodySmall)
                for (animation in MotionAnimation.entries) {
                    AnimationSpeedSlider(animation, settings.duration(animation)) { duration ->
                        val durations = if (duration == animation.defaultMillis) settings.durations - animation
                        else settings.durations + (animation to duration)
                        onChange(settings.copy(durations = durations))
                    }
                }
            }
        },
        dismissButton = {
            TextButton(
                enabled = settings.durations.isNotEmpty(),
                onClick = { onChange(settings.copy(durations = emptyMap())) },
            ) { Text(stringResource(R.string.reset_animation_speeds)) }
        },
        confirmButton = { TextButton(onClick = onClose) { Text(stringResource(R.string.done)) } },
    )
}

@Composable
private fun AnimationSpeedSlider(animation: MotionAnimation, duration: Int, onChange: (Int) -> Unit) {
    var value by rememberSaveable(duration) { mutableIntStateOf(duration) }
    val label = stringResource(animation.label)
    Text(stringResource(R.string.animation_duration, label, value), Modifier.padding(top = 10.dp))
    Slider(
        value = value.toFloat(),
        onValueChange = { value = it.roundToInt() },
        onValueChangeFinished = { if (value != duration) onChange(value) },
        valueRange = animationDurationRange.first.toFloat()..animationDurationRange.last.toFloat(),
        steps = (animationDurationRange.last - animationDurationRange.first) / ANIMATION_DURATION_STEP - 1,
        modifier = Modifier.fillMaxWidth().semantics { contentDescription = label },
    )
}
