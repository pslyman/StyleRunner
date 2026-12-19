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
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.widget.RemoteViews
import android.widget.Toast
import org.json.JSONObject
import java.text.Collator

internal const val CONFIGURE_WIDGET = 2

internal class HomeWidgets(
    private val activity: Activity,
    private val store: HomeStore,
    private val requestBind: (Intent) -> Unit,
) {
    private val manager = AppWidgetManager.getInstance(activity)
    private val host = object : AppWidgetHost(activity, 1024) {
        override fun onCreateView(context: Context, appWidgetId: Int, info: AppWidgetProviderInfo) =
            HostedWidgetView(context)
    }
    private var pending: PendingWidget? = null

    fun restore(state: Bundle?) {
        val pageId = state?.getString("widget.page")
        val provider = state?.getString("widget.provider")?.let(ComponentName::unflattenFromString)
        val tile = state?.getString("widget.tile")
        if (pageId != null && provider != null && tile != null) {
            pending = PendingWidget(pageId, provider, tileFromJson(JSONObject(tile)))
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
            .sortedWith(compareBy<WidgetChoice, String>(collator) { it.label }.thenBy { it.providerName })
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

    fun add(
        pageId: String,
        choice: WidgetChoice,
        placement: Tile,
    ) {
        if (pending != null) {
            Toast.makeText(activity, R.string.widget_pending, Toast.LENGTH_SHORT).show()
            return
        }
        val id = host.allocateAppWidgetId()
        val provider = choice.info.provider
        val tile = placement.copy(content = (placement.content as TileContent.Widget).copy(widgetId = id))
        pending = PendingWidget(pageId, provider, tile)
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
        if (store.putTile(widget.pageId, widget.tile)) {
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

    fun remove(id: Int) = host.deleteAppWidgetId(id)

    fun createView(context: Context, id: Int): AppWidgetHostView? {
        val info = manager.getAppWidgetInfo(id) ?: return null
        return host.createView(context, id, info)
    }

    private data class PendingWidget(val pageId: String, val provider: ComponentName, val tile: Tile) {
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

    override fun prepareView(view: View) {
        super.prepareView(view)
        // RemoteViews can give their root a fixed or wrap-content size. The host owns the tile bounds.
        view.layoutParams.width = MATCH_PARENT
        view.layoutParams.height = MATCH_PARENT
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
        val density = resources.displayMetrics.density
        val contentWidth = width - paddingLeft - paddingRight
        val contentHeight = height - paddingTop - paddingBottom
        if (contentWidth <= 0 || contentHeight <= 0) return
        val size = SizeF(contentWidth / density, contentHeight / density)
        if (size == reportedSize) return
        reportedSize = size
        updateAppWidgetOptions(Bundle().apply {
            putInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, size.width.toInt())
            putInt(AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH, size.width.toInt())
            putInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, size.height.toInt())
            putInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, size.height.toInt())
            if (Build.VERSION.SDK_INT >= 31) {
                putParcelableArrayList(AppWidgetManager.OPTION_APPWIDGET_SIZES, arrayListOf(size))
            }
        })
    }
}
