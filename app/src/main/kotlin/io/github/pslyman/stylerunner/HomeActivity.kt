package io.github.pslyman.stylerunner

import android.accessibilityservice.AccessibilityService
import android.app.ActivityOptions
import android.app.WallpaperManager
import android.app.WallpaperColors
import android.app.role.RoleManager
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Intent
import android.content.pm.LauncherActivityInfo
import android.content.pm.LauncherApps
import android.graphics.Color
import android.graphics.Rect
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.os.UserHandle
import android.provider.Settings
import android.view.WindowManager
import android.widget.Toast
import android.window.SplashScreen
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.setValue
import androidx.core.graphics.drawable.toDrawable
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONException
import java.io.IOException
import java.text.Collator
import java.util.concurrent.Executors
import java.util.concurrent.Future

class HomeActivity : ComponentActivity() {
    private val appLoader = Executors.newSingleThreadExecutor()
    private val user = Process.myUserHandle()
    private val shortcutReturn = ShortcutReturn(user)
    private var pendingLoad: Future<*>? = null
    private var loadVersion = 0
    private var started = false
    private var wasStopped = false

    private lateinit var launcherApps: LauncherApps
    private lateinit var roles: RoleManager
    private lateinit var store: HomeStore
    private lateinit var widgets: HomeWidgets
    private lateinit var wallpaper: WallpaperManager
    private var systemWallpaperAccent by mutableStateOf<Int?>(null)
    private val wallpaperChanges = WallpaperManager.OnColorsChangedListener { colors, which ->
        if (!configBusy && which and WallpaperManager.FLAG_SYSTEM != 0) refreshWallpaper(colors)
    }
    private var canSetHome by mutableStateOf(false)
    private var apps by mutableStateOf<List<AppEntry>?>(null)
    private var homeRequests by mutableIntStateOf(0)
    private var returnRequests by mutableIntStateOf(0)
    private val returnMotion = HomeReturnMotion()
    private var configBusy by mutableStateOf(false)
    private var restartForImport = false
    private val configExport = registerForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
        if (uri != null) transferConfiguration(uri, importing = false)
    }
    private val configImport = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) transferConfiguration(uri, importing = true)
    }
    private val imagePicker = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) importImage(uri)
    }
    private val requestHome = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        updateHomeRole()
    }
    private val bindWidget = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        widgets.onBindResult(it.resultCode)
    }

    private val appChanges = object : LauncherApps.Callback() {
        override fun onPackageAdded(packageName: String, user: UserHandle) = refreshFor(user)
        override fun onPackageRemoved(packageName: String, user: UserHandle) = refreshFor(user)
        override fun onPackageChanged(packageName: String, user: UserHandle) = refreshFor(user)
        override fun onPackagesAvailable(packages: Array<String>, user: UserHandle, replacing: Boolean) =
            refreshFor(user)

        override fun onPackagesUnavailable(packages: Array<String>, user: UserHandle, replacing: Boolean) =
            refreshFor(user)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
        )
        launcherApps = getSystemService(LauncherApps::class.java)
        roles = getSystemService(RoleManager::class.java)
        store = HomeStore(this)
        wallpaper = WallpaperManager.getInstance(this)
        window.addFlags(WindowManager.LayoutParams.FLAG_SHOW_WALLPAPER)
        window.setBackgroundDrawable(Color.TRANSPARENT.toDrawable())
        widgets = HomeWidgets(this, store, bindWidget::launch)
        widgets.restore(savedInstanceState)
        if (savedInstanceState?.getBoolean("configurationImported") == true) {
            widgets.restoreAvailableWidgets()
            homeRequests++
        }
        if (intent.hasExtra(HOME_GESTURE_CONTRACT)) returnMotion.prepare()
        setContent {
            val packName = store.iconPackPackage
            // Refresh resource mappings when the launcher list is reloaded after package changes.
            val pack by produceState<IconPack?>(null, packName, apps) {
                value = packName?.let { withContext(Dispatchers.IO) { store.iconPacks.load(it) } }
            }
            CompositionLocalProvider(
                LocalAppearanceStore provides store,
                LocalIconPack provides pack?.takeIf { it.packageName == packName },
            ) {
                HomeWorkspace(
                    store = store,
                    widgets = widgets,
                    apps = apps,
                    canSetHome = canSetHome,
                    wallpaperSupported = wallpaper.isWallpaperSupported,
                    systemWallpaperAccent = systemWallpaperAccent,
                    homeRequests = homeRequests,
                    returnRequests = returnRequests,
                    returnMotion = returnMotion,
                    onSetHome = { requestHome.launch(roles.createRequestRoleIntent(RoleManager.ROLE_HOME)) },
                    onSystemGesture = ::performSystemGesture,
                    onAccessibilitySettings = ::openAccessibilitySettings,
                    onPickBackground = ::chooseImage,
                    configBusy = configBusy,
                    onConfigExport = { openConfigPicker(importing = false) },
                    onConfigImport = { openConfigPicker(importing = true) },
                    onOpenApp = ::openApp,
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (intent.hasCategory(Intent.CATEGORY_HOME)) {
            shortcutReturn.onHome(intent, store.motionSettings.returnToTile && roles.isRoleHeld(RoleManager.ROLE_HOME))
            if (wasStopped || intent.hasExtra(HOME_GESTURE_CONTRACT)) {
                returnMotion.prepare()
                returnRequests++
            } else homeRequests++
        }
    }

    override fun onStart() {
        super.onStart()
        started = true
        launcherApps.registerCallback(appChanges)
        widgets.start()
        wallpaper.addOnColorsChangedListener(wallpaperChanges, Handler(Looper.getMainLooper()))
        loadApps()
    }

    override fun onResume() {
        super.onResume()
        wasStopped = false
        shortcutReturn.clear()
        updateHomeRole()
        if (!configBusy) refreshWallpaper()
    }

    private fun refreshWallpaper(colors: WallpaperColors? = wallpaper.getWallpaperColors(WallpaperManager.FLAG_SYSTEM)) {
        store.refreshSystemWallpaper()
        systemWallpaperAccent = colors.aeroAccent()
    }

    override fun onStop() {
        started = false
        wasStopped = true
        launcherApps.unregisterCallback(appChanges)
        pendingLoad?.cancel(false)
        widgets.stop()
        wallpaper.removeOnColorsChangedListener(wallpaperChanges)
        super.onStop()
    }

    override fun onDestroy() {
        appLoader.shutdownNow()
        super.onDestroy()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        widgets.save(outState)
        outState.putBoolean("configurationImported", restartForImport)
        super.onSaveInstanceState(outState)
    }

    @Deprecated("AppWidgetHost delivers configuration through onActivityResult.")
    @Suppress("DEPRECATION")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == CONFIGURE_WIDGET) widgets.onConfigureResult(resultCode)
    }

    private fun updateHomeRole() {
        canSetHome = roles.isRoleAvailable(RoleManager.ROLE_HOME) &&
            !roles.isRoleHeld(RoleManager.ROLE_HOME)
    }

    private fun performSystemGesture(action: GestureAction) {
        val completed = when (action) {
            GestureAction.NOTIFICATIONS -> expandShade(quickSettings = false) ||
                GestureActionsService.perform(AccessibilityService.GLOBAL_ACTION_NOTIFICATIONS)
            GestureAction.QUICK_SETTINGS -> expandShade(quickSettings = true) ||
                GestureActionsService.perform(AccessibilityService.GLOBAL_ACTION_QUICK_SETTINGS)
            GestureAction.LOCK -> GestureActionsService.perform(AccessibilityService.GLOBAL_ACTION_LOCK_SCREEN)
            GestureAction.OVERVIEW -> GestureActionsService.perform(AccessibilityService.GLOBAL_ACTION_RECENTS)
            else -> return
        }
        if (!completed) {
            val message = when (action) {
                GestureAction.LOCK, GestureAction.OVERVIEW -> R.string.gesture_service_description
                GestureAction.NOTIFICATIONS -> R.string.notifications_use_status_bar
                else -> R.string.gesture_action_unavailable
            }
            Toast.makeText(this, message, Toast.LENGTH_LONG).show()
        }
    }

    private fun openAccessibilitySettings() {
        try {
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        } catch (_: ActivityNotFoundException) {
            Toast.makeText(this, R.string.gesture_action_unavailable, Toast.LENGTH_SHORT).show()
        }
    }

    private fun chooseImage() {
        try {
            imagePicker.launch(arrayOf("image/*"))
        } catch (_: ActivityNotFoundException) {
            Toast.makeText(this, R.string.image_picker_unavailable, Toast.LENGTH_SHORT).show()
        }
    }

    private fun importImage(uri: Uri) {
        lifecycleScope.launch {
            if (!store.importBackground(uri)) {
                Toast.makeText(this@HomeActivity, R.string.image_import_failed, Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun openConfigPicker(importing: Boolean) {
        try {
            if (importing) configImport.launch(arrayOf("application/zip", "application/octet-stream"))
            else configExport.launch("StyleRunner-config.zip")
        } catch (_: ActivityNotFoundException) {
            Toast.makeText(this, R.string.config_picker_unavailable, Toast.LENGTH_SHORT).show()
        }
    }

    private fun transferConfiguration(uri: Uri, importing: Boolean) {
        if (configBusy || store.importingImage) return
        configBusy = true
        lifecycleScope.launch {
            try {
                val pages = if (importing) emptyList() else widgets.portablePages(store.pages)
                withContext(Dispatchers.IO) {
                    if (importing) store.configuration.import(uri) else store.configuration.export(uri, pages)
                }
                Toast.makeText(
                    this@HomeActivity, if (importing) R.string.config_imported else R.string.config_exported, Toast.LENGTH_SHORT,
                ).show()
                if (importing) {
                    restartForImport = true
                    recreate()
                }
            } catch (_: IOException) {
                showConfigurationError()
            } catch (_: JSONException) {
                showConfigurationError()
            } catch (_: IllegalArgumentException) {
                showConfigurationError()
            } catch (_: SecurityException) {
                showConfigurationError()
            } finally {
                if (!restartForImport) {
                    configBusy = false
                    refreshWallpaper()
                }
            }
        }
    }

    private fun showConfigurationError() {
        Toast.makeText(this, R.string.config_error, Toast.LENGTH_LONG).show()
    }

    private fun refreshFor(changedUser: UserHandle) {
        if (started && changedUser == user) loadApps()
    }

    private fun loadApps() {
        val version = ++loadVersion
        pendingLoad?.cancel(false)
        pendingLoad = appLoader.submit {
            val byLabel = compareBy<AppEntry, String>(Collator.getInstance()) { it.label }
            val entries = launcherApps.getActivityList(null, user)
                .filter { it.componentName.packageName != packageName }
                .map { AppEntry(it, it.label.toString()) }
                .sortedWith(byLabel.thenBy { it.component.flattenToString() })

            runOnUiThread {
                if (started && version == loadVersion) {
                    apps = entries
                }
            }
        }
    }

    private fun openApp(
        component: ComponentName, label: String, sourceBounds: Rect?, origin: ShortcutOrigin?, launch: TileLaunch,
    ): Boolean {
        return try {
            if (launch != TileLaunch.TILE_FEEDBACK || !startWithoutTransition(component, sourceBounds)) {
                val options = if (launch == TileLaunch.TILE_FEEDBACK) noAnimationOptions().toBundle()
                else launch.options(window.decorView, sourceBounds)
                try {
                    launcherApps.startMainActivity(component, user, sourceBounds, options)
                } catch (error: SecurityException) {
                    if (launch != TileLaunch.TILE_FADE) throw error
                    launcherApps.startMainActivity(component, user, sourceBounds, null)
                }
            }
            shortcutReturn.remember(component, origin)
            true
        } catch (_: ActivityNotFoundException) {
            showUnavailableApp(label)
            false
        } catch (_: SecurityException) {
            showUnavailableApp(label)
            false
        }
    }

    private fun startWithoutTransition(component: ComponentName, bounds: Rect?): Boolean {
        val intent = Intent.makeMainActivity(component).apply {
            addFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED or
                    Intent.FLAG_ACTIVITY_NO_ANIMATION,
            )
            sourceBounds = bounds
        }
        return try {
            startActivity(intent, noAnimationOptions().toBundle())
            true
        } catch (_: ActivityNotFoundException) {
            false
        } catch (_: SecurityException) {
            false
        }
    }

    private fun noAnimationOptions() = ActivityOptions.makeCustomAnimation(this, 0, 0).apply {
        if (Build.VERSION.SDK_INT >= 33) setSplashScreenStyle(SplashScreen.SPLASH_SCREEN_STYLE_ICON)
    }

    private fun showUnavailableApp(label: String) {
        Toast.makeText(this, getString(R.string.app_unavailable, label), Toast.LENGTH_SHORT).show()
        loadApps()
    }
}

internal data class AppEntry(val activity: LauncherActivityInfo, val label: String) {
    val component get() = activity.componentName
}
