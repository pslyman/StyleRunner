package io.github.pslyman.stylerunner

import android.app.Activity
import android.appwidget.AppWidgetHost
import android.appwidget.AppWidgetHostView
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProviderInfo
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.drawable.Drawable
import android.os.Build
import android.os.Bundle
import android.os.Process
import android.util.SizeF
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.widget.FrameLayout
import android.widget.RemoteViews
import android.widget.Toast
import androidx.compose.ui.unit.IntOffset
import androidx.core.os.BundleCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.asExecutor
import org.json.JSONObject
import java.text.Collator
import kotlin.math.abs

internal const val CONFIGURE_WIDGET = 2

internal class HomeWidgets(
    private val activity: Activity,
    private val store: HomeStore,
    private val requestBind: (Intent) -> Unit,
) {
    private val manager = AppWidgetManager.getInstance(activity)
    private val widgetInflater = Dispatchers.Default.limitedParallelism(2).asExecutor()
    private val widgetViews = mutableMapOf<Int, HostedWidgetView>()
    var exclusiveTouchDownTime: Long? = null
        private set
    private val host = object : AppWidgetHost(activity, 1024) {
        override fun onCreateView(context: Context, appWidgetId: Int, info: AppWidgetProviderInfo) =
            HostedWidgetView(context).apply {
                setExecutor(widgetInflater)
                onInterceptRequest = { downTime, disallow ->
                    if (disallow) exclusiveTouchDownTime = downTime
                    else if (exclusiveTouchDownTime == downTime) exclusiveTouchDownTime = null
                }
            }
    }
    private var pending: PendingWidget? = null

    fun restore(state: Bundle?) {
        val pageId = state?.getString("widget.page")
        val provider = state?.getString("widget.provider")?.let(ComponentName::unflattenFromString)
        val tile = state?.getString("widget.tile")
        if (pageId != null && provider != null && tile != null) {
            pending = PendingWidget(pageId, provider, tileFromJson(JSONObject(tile)), state.getBoolean("widget.replacing"))
        }
        val retained = store.pages.flatMap { it.tiles }
            .mapNotNull { (it.content as? TileContent.Widget)?.widgetId }
            .toSet() + listOfNotNull(pending?.id)
        host.appWidgetIds.filterNot(retained::contains).forEach(host::deleteAppWidgetId)
    }

    fun save(state: Bundle) {
        val widget = pending ?: return
        state.putString("widget.page", widget.pageId)
        state.putString("widget.provider", widget.provider.flattenToString())
        state.putString("widget.tile", widget.tile.toJson().toString())
        state.putBoolean("widget.replacing", widget.replacing)
    }

    fun start() = host.startListening()
    fun stop() = host.stopListening()

    fun available(): List<WidgetChoice> {
        val collator = Collator.getInstance()
        val packages = activity.packageManager
        val names = mutableMapOf<String, String>()
        return manager.getInstalledProvidersForProfile(Process.myUserHandle())
            .filter { it.widgetCategory and AppWidgetProviderInfo.WIDGET_CATEGORY_HOME_SCREEN != 0 }
            .map { info ->
                val name = names.getOrPut(info.provider.packageName) {
                    try {
                        packages.getApplicationInfo(info.provider.packageName, 0).loadLabel(packages).toString()
                    } catch (_: PackageManager.NameNotFoundException) {
                        info.provider.packageName
                    }
                }
                WidgetChoice(info, info.loadLabel(packages), name)
            }
            .sortedWith(compareBy<WidgetChoice, String>(collator) { it.providerName }.thenBy(collator) { it.label })
    }

    fun preview(choice: WidgetChoice): WidgetPreview {
        val info = choice.info
        val category = AppWidgetProviderInfo.WIDGET_CATEGORY_HOME_SCREEN
        val generated = if (Build.VERSION.SDK_INT >= 35 && info.generatedPreviewCategories and category != 0) {
            try {
                manager.getWidgetPreview(info.provider, info.profile, category)
            } catch (_: RuntimeException) {
                null
            }
        } else null
        val dpi = activity.resources.displayMetrics.densityDpi
        val layout = if (Build.VERSION.SDK_INT >= 31 && info.previewLayout != 0) info.previewLayout else 0
        return WidgetPreview(
            generated = generated,
            layout = layout.takeIf { it != 0 }?.let { RemoteViews(info.provider.packageName, it) },
            image = if (info.previewImage != 0) info.loadPreviewImage(activity, dpi) else null,
            initial = info.initialLayout.takeIf { it != 0 }?.let { RemoteViews(info.provider.packageName, it) },
            icon = info.loadIcon(activity, dpi),
        )
    }

    private fun add(
        pageId: String,
        choice: WidgetChoice,
        placement: Tile,
        replacing: Boolean,
    ) {
        if (pending != null) {
            Toast.makeText(activity, R.string.widget_pending, Toast.LENGTH_SHORT).show()
            return
        }
        val id = host.allocateAppWidgetId()
        val provider = choice.info.provider
        val tile = placement.copy(content = (placement.content as TileContent.Widget).copy(widgetId = id, provider = provider))
        pending = PendingWidget(pageId, provider, tile, replacing)
        try {
            if (manager.bindAppWidgetIdIfAllowed(id, provider)) {
                configureOrPlace()
            } else {
                requestBind(
                    Intent(AppWidgetManager.ACTION_APPWIDGET_BIND)
                        .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id)
                        .putExtra(AppWidgetManager.EXTRA_APPWIDGET_PROVIDER, provider)
                        .putExtra(AppWidgetManager.EXTRA_APPWIDGET_PROVIDER_PROFILE, choice.info.profile),
                )
            }
        } catch (_: ActivityNotFoundException) {
            cancel(unavailable = true)
        } catch (_: SecurityException) {
            cancel(unavailable = true)
        }
    }

    fun add(pageId: String, choice: WidgetChoice, placement: Tile) = add(pageId, choice, placement, replacing = false)

    fun reconnect(pageId: String, tile: Tile) {
        val item = tile.content as TileContent.Widget
        val choice = available().firstOrNull { it.info.provider == item.provider }
        if (choice == null) Toast.makeText(activity, R.string.widget_unavailable, Toast.LENGTH_SHORT).show()
        else add(pageId, choice, tile, replacing = true)
    }

    fun onBindResult(resultCode: Int) {
        if (resultCode == Activity.RESULT_OK) configureOrPlace() else cancel()
    }

    private fun configureOrPlace() {
        val widget = pending ?: return
        val info = manager.getAppWidgetInfo(widget.id)
        if (info == null || info.provider != widget.provider) {
            cancel(unavailable = true)
            return
        }
        val optionalConfiguration = Build.VERSION.SDK_INT >= 31 &&
            info.widgetFeatures and AppWidgetProviderInfo.WIDGET_FEATURE_CONFIGURATION_OPTIONAL != 0
        if (info.configure == null || optionalConfiguration) {
            place()
            return
        }
        try {
            host.startAppWidgetConfigureActivityForResult(activity, widget.id, 0, CONFIGURE_WIDGET, null)
        } catch (_: ActivityNotFoundException) {
            cancel(unavailable = true)
        } catch (_: SecurityException) {
            cancel(unavailable = true)
        }
    }

    fun onConfigureResult(resultCode: Int) {
        if (resultCode == Activity.RESULT_OK) place() else cancel()
    }

    private fun place() {
        val widget = pending ?: return
        val matchesPlaceholder = !widget.replacing || store.pages.find { it.id == widget.pageId }?.tiles?.any {
            val item = it.content as? TileContent.Widget
            it.cell == widget.tile.cell && item?.widgetId == 0 && item.provider == widget.provider
        } == true
        if (matchesPlaceholder && store.putTile(widget.pageId, widget.tile, replace = widget.replacing)) {
            pending = null
        } else {
            cancel(unavailable = true)
        }
    }

    private fun cancel(unavailable: Boolean = false) {
        val widget = pending ?: return
        pending = null
        host.deleteAppWidgetId(widget.id)
        if (unavailable) {
            Toast.makeText(activity, R.string.widget_unavailable, Toast.LENGTH_SHORT).show()
        }
    }

    fun remove(id: Int) {
        if (id > 0) {
            widgetViews.remove(id)
            host.deleteAppWidgetId(id)
        }
    }

    fun viewFor(context: Context, id: Int): HostedWidgetView? {
        val info = manager.getAppWidgetInfo(id)
        if (info == null) {
            widgetViews.remove(id)
            return null
        }
        // Android's host already retains its view for this ID. Reattach it after lazy
        // row eviction so the widget keeps its rendered contents, actions, and updates.
        return widgetViews[id] ?: (host.createView(context, id, info) as? HostedWidgetView)?.also {
            widgetViews[id] = it
        }
    }

    fun provider(id: Int): ComponentName? = if (id > 0) manager.getAppWidgetInfo(id)?.provider else null

    fun portablePages(pages: List<HomePage>) = pages.map { page ->
        page.copy(tiles = page.tiles.map { tile ->
            val widget = tile.content as? TileContent.Widget
            if (widget == null) tile else tile.copy(
                content = widget.copy(widgetId = 0, provider = widget.provider ?: provider(widget.widgetId)),
            )
        })
    }

    fun restoreAvailableWidgets() {
        val installed = manager.getInstalledProvidersForProfile(Process.myUserHandle()).associateBy { it.provider }
        for (page in store.pages) for (tile in page.tiles) {
            val widget = tile.content as? TileContent.Widget ?: continue
            if (widget.widgetId != 0) continue
            val info = installed[widget.provider] ?: continue
            val optional = Build.VERSION.SDK_INT >= 31 &&
                info.widgetFeatures and AppWidgetProviderInfo.WIDGET_FEATURE_CONFIGURATION_OPTIONAL != 0
            if (info.configure != null && !optional) continue
            val id = host.allocateAppWidgetId()
            var retained = false
            try {
                retained = manager.bindAppWidgetIdIfAllowed(id, info.provider) &&
                    store.putTile(page.id, tile.copy(content = widget.copy(widgetId = id)), replace = true)
            } catch (_: SecurityException) {
                // Other widgets remain available to set up manually.
            } finally {
                if (!retained) host.deleteAppWidgetId(id)
            }
        }
    }

    fun providerApp(widget: TileContent.Widget): ComponentName? {
        val provider = widget.provider ?: provider(widget.widgetId) ?: return null
        return activity.packageManager.getLaunchIntentForPackage(provider.packageName)?.component
    }

    private data class PendingWidget(val pageId: String, val provider: ComponentName, val tile: Tile, val replacing: Boolean) {
        val id get() = (tile.content as TileContent.Widget).widgetId
    }
}

internal data class WidgetChoice(val info: AppWidgetProviderInfo, val label: String, val providerName: String)

internal data class WidgetPreview(
    val generated: RemoteViews?,
    val layout: RemoteViews?,
    val image: Drawable?,
    val initial: RemoteViews?,
    val icon: Drawable?,
)

internal class HostedWidgetView(context: Context) : AppWidgetHostView(context) {
    private var reportedSize: SizeF? = null
    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop
    private var press: MotionEvent? = null
    private var touchDownTime: Long? = null
    private var handledLongPress = false
    private val checkLongPress = Runnable { openActions() }
    var onInterceptRequest: ((Long, Boolean) -> Unit)? = null
    var onActions: (() -> Unit)? = null
    var contentOffset = IntOffset.Zero
        set(value) {
            if (field == value) return
            field = value
            clipToPadding = value == IntOffset.Zero
            requestLayout()
        }
    var zeroPadding = false
        set(value) {
            if (field == value) return
            field = value
            applyWidgetPadding()
        }

    override fun setAppWidget(appWidgetId: Int, info: AppWidgetProviderInfo?) {
        super.setAppWidget(appWidgetId, info)
        applyWidgetPadding()
    }

    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                finishTouch()
                touchDownTime = event.eventTime
                handledLongPress = false
                if (onActions != null) {
                    press = MotionEvent.obtain(event)
                    postDelayed(checkLongPress, ViewConfiguration.getLongPressTimeout().toLong())
                }
            }
            MotionEvent.ACTION_MOVE -> press?.let { down ->
                if (abs(event.x - down.x) > touchSlop || abs(event.y - down.y) > touchSlop) cancelPress()
            }
            MotionEvent.ACTION_POINTER_DOWN -> cancelPress()
        }
        val handled = handledLongPress || super.dispatchTouchEvent(event)
        if (event.actionMasked == MotionEvent.ACTION_UP || event.actionMasked == MotionEvent.ACTION_CANCEL) finishTouch()
        // Keep receiving the gesture even on empty parts of a widget with no native tap action.
        return handled || onActions != null
    }

    override fun requestDisallowInterceptTouchEvent(disallowIntercept: Boolean) {
        touchDownTime?.let { onInterceptRequest?.invoke(it, disallowIntercept) }
        super.requestDisallowInterceptTouchEvent(disallowIntercept)
    }

    private fun openActions() {
        val down = press ?: return
        val action = onActions
        if (action != null && isAttachedToWindow) {
            // The RemoteViews child got the original down. Cancel its click before the menu opens.
            handledLongPress = true
            down.action = MotionEvent.ACTION_CANCEL
            super.dispatchTouchEvent(down)
            finishTouch()
            performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
            action()
        } else cancelPress()
    }

    private fun cancelPress() {
        removeCallbacks(checkLongPress)
        press?.recycle()
        press = null
    }

    private fun finishTouch() {
        cancelPress()
        touchDownTime?.let { onInterceptRequest?.invoke(it, false) }
        touchDownTime = null
    }

    override fun onDetachedFromWindow() {
        finishTouch()
        super.onDetachedFromWindow()
    }

    fun clearTileTouch() {
        onActions = null
        finishTouch()
    }

    override fun prepareView(view: View) {
        super.prepareView(view)
        // RemoteViews can give their root a fixed or wrap-content size. The host owns the tile bounds.
        view.layoutParams.width = MATCH_PARENT
        view.layoutParams.height = MATCH_PARENT
        (view.layoutParams as? FrameLayout.LayoutParams)?.gravity = Gravity.CENTER
    }

    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        val content = getChildAt(0)
        if (content != null && content.visibility != GONE &&
            (content.isLayoutRequested || content.measuredWidth == 0 || content.measuredHeight == 0)
        ) {
            // Async RemoteViews can arrive between a prefetched tile's measure and layout.
            // Measure the new child before layout so it has both drawing and touch bounds.
            measureChildWithMargins(
                content,
                MeasureSpec.makeMeasureSpec(right - left, MeasureSpec.EXACTLY), 0,
                MeasureSpec.makeMeasureSpec(bottom - top, MeasureSpec.EXACTLY), 0,
            )
        }
        super.onLayout(changed, left, top, right, bottom)
        // Keep the host's footprint and provider size; move the child and its touch targets together.
        getChildAt(0)?.apply {
            offsetLeftAndRight(contentOffset.x)
            offsetTopAndBottom(contentOffset.y)
        }
    }

    private fun applyWidgetPadding() {
        val provider = appWidgetInfo?.provider ?: return
        if (zeroPadding) {
            setPadding(0, 0, 0, 0)
        } else {
            val padding = getDefaultPaddingForWidget(context, provider, null)
            setPadding(padding.left, padding.top, padding.right, padding.bottom)
        }
        reportSize()
    }

    override fun onSizeChanged(width: Int, height: Int, oldWidth: Int, oldHeight: Int) {
        super.onSizeChanged(width, height, oldWidth, oldHeight)
        reportSize()
    }

    private fun reportSize() {
        if (appWidgetInfo == null) return
        val density = resources.displayMetrics.density
        val contentWidth = width - paddingLeft - paddingRight
        val contentHeight = height - paddingTop - paddingBottom
        if (contentWidth <= 0 || contentHeight <= 0) return
        val size = SizeF(contentWidth / density, contentHeight / density)
        if (size == reportedSize) return
        reportedSize = size
        val widthDp = size.width.toInt()
        val heightDp = size.height.toInt()
        val sizes = if (Build.VERSION.SDK_INT >= 31) arrayListOf(size) else null
        val existing = AppWidgetManager.getInstance(context).getAppWidgetOptions(appWidgetId)
        val existingSizes = if (Build.VERSION.SDK_INT >= 31) {
            BundleCompat.getParcelableArrayList(existing, AppWidgetManager.OPTION_APPWIDGET_SIZES, SizeF::class.java)
        } else null
        // Recreating Home can create a new host without resizing the widget. Avoid asking the
        // provider to rebuild its RemoteViews when Android already has the same dimensions.
        if (existing.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, -1) == widthDp &&
            existing.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH, -1) == widthDp &&
            existing.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, -1) == heightDp &&
            existing.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, -1) == heightDp &&
            existingSizes == sizes
        ) return

        updateAppWidgetOptions(Bundle().apply {
            putInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, widthDp)
            putInt(AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH, widthDp)
            putInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, heightDp)
            putInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, heightDp)
            if (Build.VERSION.SDK_INT >= 31) putParcelableArrayList(AppWidgetManager.OPTION_APPWIDGET_SIZES, sizes)
        })
    }
}
