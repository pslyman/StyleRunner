package io.github.pslyman.stylerunner

import android.content.ActivityNotFoundException
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.database.ContentObserver
import android.os.Handler
import android.os.Looper
import android.provider.AlarmClock
import android.provider.Settings
import android.text.format.DateFormat
import android.widget.Toast
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.absoluteOffset
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LifecycleStartEffect
import java.text.DateFormat.Field.AM_PM
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

internal val LocalClockReading = compositionLocalOf<State<ClockReading>?> { null }

internal data class ClockReading(val time: AnnotatedString, val date: String, val compactDate: String)

private fun clockReading(context: Context, locale: Locale): ClockReading {
    val now = Date()
    val format = DateFormat.getTimeFormat(context)
    val time = buildAnnotatedString {
        append(format.format(now))
        // Style the day period without assuming whether the locale puts it before or after the time.
        val runs = format.formatToCharacterIterator(now)
        while (runs.index < runs.endIndex) {
            val end = runs.getRunLimit(AM_PM)
            if (runs.getAttribute(AM_PM) != null) {
                addStyle(SpanStyle(fontSize = 0.40.em, fontWeight = FontWeight.Medium), runs.index, end)
            }
            runs.setIndex(end)
        }
    }
    fun date(skeleton: String) = SimpleDateFormat(DateFormat.getBestDateTimePattern(locale, skeleton), locale).format(now)
    return ClockReading(time, date("EEEEMMMMd"), date("EEEMMMd"))
}

@Composable
internal fun rememberClockReading(): State<ClockReading> {
    val context = LocalContext.current
    val locale = LocalConfiguration.current.locales[0] ?: Locale.getDefault()
    val reading = remember(context, locale) { mutableStateOf(clockReading(context, locale)) }
    LifecycleStartEffect(context, locale) {
        fun update() { reading.value = clockReading(context, locale) }
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) = update()
        }
        ContextCompat.registerReceiver(context, receiver, IntentFilter().apply {
            addAction(Intent.ACTION_TIME_TICK)
            addAction(Intent.ACTION_TIME_CHANGED)
            addAction(Intent.ACTION_TIMEZONE_CHANGED)
            addAction(Intent.ACTION_DATE_CHANGED)
        }, ContextCompat.RECEIVER_EXPORTED)
        val timeFormat = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) = update()
        }
        val resolver = context.contentResolver
        resolver.registerContentObserver(Settings.System.getUriFor(Settings.System.TIME_12_24), false, timeFormat)
        update()
        onStopOrDispose {
            context.unregisterReceiver(receiver)
            resolver.unregisterContentObserver(timeFormat)
        }
    }
    return reading
}

@Composable
internal fun ClockDateTile(
    color: Color,
    editing: Boolean,
    modifier: Modifier,
    contentOffset: IntOffset,
    onEdit: () -> Unit,
    onActions: (String) -> Unit,
) {
    val context = LocalContext.current
    val title = stringResource(R.string.clock_date)
    ClockDateFace(
        color,
        modifier.combinedClickable(
            role = Role.Button,
            onClickLabel = stringResource(if (editing) R.string.edit_tile else R.string.open_clock_app),
            onLongClickLabel = stringResource(R.string.tile_actions),
            onLongClick = if (editing) null else { { onActions(title) } },
            onClick = { if (editing) onEdit() else openClockApp(context) },
        ),
        contentOffset,
    )
}

private fun openClockApp(context: Context) {
    val alarms = Intent(AlarmClock.ACTION_SHOW_ALARMS)
    val packages = context.packageManager
    val systemClock = packages.queryIntentActivities(
        alarms, PackageManager.MATCH_DEFAULT_ONLY or PackageManager.MATCH_SYSTEM_ONLY,
    ).firstOrNull()?.activityInfo?.packageName
    // Open the clock's main screen when it has a launcher entry.
    val launch = systemClock?.let { packages.getLaunchIntentForPackage(it) ?: alarms.setPackage(it) } ?: alarms
    try {
        context.startActivity(launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        return
    } catch (_: ActivityNotFoundException) {
    } catch (_: SecurityException) {
    }
    Toast.makeText(context, R.string.clock_app_unavailable, Toast.LENGTH_SHORT).show()
}

@Composable
internal fun ClockDateFace(color: Color, modifier: Modifier = Modifier, contentOffset: IntOffset = IntOffset.Zero) {
    val reading by LocalClockReading.current ?: rememberClockReading()
    val density = LocalDensity.current
    BoxWithConstraints(modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        val width = maxWidth - minOf(maxWidth / 10, 20.dp) * 2
        val height = maxHeight - minOf(maxHeight / 10, 16.dp) * 2
        val timeHeight = height * 0.72f
        val dateHeight = height * 0.23f
        val timeFont = with(density) { minOf(timeHeight * 0.90f, width / 2, 160.dp).toSp() }
        val dateFont = with(density) { minOf(dateHeight * 0.88f, width / 6, 28.dp).toSp() }
        Column(
            Modifier.widthIn(max = width).absoluteOffset(contentOffset.x.dp, contentOffset.y.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(minOf(height * 0.04f, 6.dp)),
        ) {
            BasicText(
                reading.time, Modifier.heightIn(max = timeHeight),
                style = TextStyle(
                    color = color, fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Light,
                    fontFeatureSettings = "'tnum'", letterSpacing = (-0.025).em,
                ),
                softWrap = false, maxLines = 1,
                autoSize = TextAutoSize.StepBased(minOf(4f, timeFont.value).sp, timeFont, 0.5.sp),
            )
            BasicText(
                if (width >= 140.dp) reading.date else reading.compactDate, Modifier.heightIn(max = dateHeight),
                style = TextStyle(
                    color = color, fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Medium,
                    letterSpacing = 0.045.em,
                ),
                softWrap = false, maxLines = 1,
                autoSize = TextAutoSize.StepBased(minOf(4f, dateFont.value).sp, dateFont, 0.5.sp),
            )
        }
    }
}
