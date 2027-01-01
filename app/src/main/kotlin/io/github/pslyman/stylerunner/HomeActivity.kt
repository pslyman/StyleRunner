package io.github.pslyman.stylerunner

import android.accessibilityservice.AccessibilityService
import android.animation.ValueAnimator
import android.app.ActivityOptions
import android.app.KeyguardManager
import android.app.WallpaperManager
import android.app.WallpaperColors
import android.app.role.RoleManager
import android.content.ActivityNotFoundException
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.LauncherActivityInfo
import android.content.pm.LauncherApps
import android.content.pm.ShortcutInfo
import android.graphics.Color
import android.graphics.Rect
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.Process
import android.os.SystemClock
import android.os.UserHandle
import android.provider.Settings
import android.view.WindowManager
import android.view.animation.DecelerateInterpolator
import android.widget.Toast
import android.window.SplashScreen
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import androidx.core.graphics.drawable.toDrawable
import androidx.core.os.BundleCompat
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONException
import java.io.IOException
import java.text.Collator
import java.util.concurrent.Executors
import java.util.concurrent.Future

private const val HOME_SCROLL_HANDOFF_MILLIS = 350L

class HomeActivity : ComponentActivity() {
    private val appLoader = Executors.newSingleThreadExecutor()
    private val user = Process.myUserHandle()
    private val shortcutReturn = ShortcutReturn(user)
    private val mainHandler = Handler(Looper.getMainLooper())
    private var pendingLoad: Future<*>? = null
    private var loadVersion = 0
    private var started = false
    private var wasStopped = false
    // A fast app return can animate without changing how a HOME intent navigates.
    private var wasAway = false

    private lateinit var launcherApps: LauncherApps
    private lateinit var roles: RoleManager
    private lateinit var store: HomeStore
    private lateinit var widgets: HomeWidgets
    private lateinit var wallpaper: WallpaperManager
    private var systemWallpaperColors by mutableStateOf<WallpaperColors?>(null)
    private val wallpaperChanges = WallpaperManager.OnColorsChangedListener { colors, which ->
        if (!configBusy && which and WallpaperManager.FLAG_SYSTEM != 0) refreshWallpaper(colors)
    }
    private var canSetHome by mutableStateOf(false)
    private var apps by mutableStateOf<List<AppEntry>?>(null)
    private var homeRequest by mutableStateOf<HomeResetRequest?>(null)
    private var returnRequests by mutableIntStateOf(0)
    private var unlockRequests by mutableIntStateOf(0)
    private val returnMotion = HomeReturnMotion()
    private val unlockBackdropProgress = mutableFloatStateOf(1f)
    private val unlockBackdropAnimator by lazy {
        ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 220
            interpolator = DecelerateInterpolator()
            addUpdateListener { unlockBackdropProgress.floatValue = it.animatedFraction }
        }
    }
    private lateinit var keyguard: KeyguardManager
    private lateinit var power: PowerManager
    private var awaitingUnlock = false
    private var scrollResetAfterUnlock = false
    private val expireUnlock = Runnable(::clearUnlock)
    private val screenEvents = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.action) {
                Intent.ACTION_SCREEN_OFF -> noteScreenLock()
                Intent.ACTION_SCREEN_ON -> if (screenUnlocked()) finishUnlock()
                Intent.ACTION_USER_PRESENT -> finishUnlock()
            }
        }
    }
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
        keyguard = getSystemService(KeyguardManager::class.java)
        power = getSystemService(PowerManager::class.java)
        noteScreenLock()
        ContextCompat.registerReceiver(
            this, screenEvents, IntentFilter().apply {
                addAction(Intent.ACTION_SCREEN_OFF)
                addAction(Intent.ACTION_SCREEN_ON)
                addAction(Intent.ACTION_USER_PRESENT)
            },
            // These protected system broadcasts can also arrive from System UI.
            ContextCompat.RECEIVER_EXPORTED,
        )
        store = HomeStore(this)
        lifecycleScope.launch { store.noteFiles.run { !configBusy && !restartForImport } }
        wallpaper = WallpaperManager.getInstance(this)
        window.addFlags(WindowManager.LayoutParams.FLAG_SHOW_WALLPAPER)
        window.setBackgroundDrawable(Color.TRANSPARENT.toDrawable())
        widgets = HomeWidgets(this, store, bindWidget::launch)
        widgets.restore(savedInstanceState)
        if (savedInstanceState?.getBoolean("configurationImported") == true) {
            widgets.restoreAvailableWidgets()
            homeRequest = HomeResetRequest(animateStartScroll = false)
        }
        if (!awaitingUnlock && homeGestureFromOtherApp(intent)) returnMotion.prepare()
        setContent {
            val packName = store.iconPackPackage
            // Refresh resource mappings when the launcher list is reloaded after package changes.
            val pack by produceState<IconPack?>(null, packName, apps) {
                value = packName?.let { withContext(Dispatchers.IO) { store.iconPacks.load(it) } }
            }
            val clock = if (store.pages.any { page -> page.tiles.any { it.content == TileContent.ClockDate } }) {
                rememberClockReading()
            } else null
            CompositionLocalProvider(
                LocalAppearanceStore provides store,
                LocalIconPack provides pack?.takeIf { it.packageName == packName },
                LocalClockReading provides clock,
                LocalSystemWallpaperColors provides systemWallpaperColors,
            ) {
                HomeWorkspace(
                    store = store,
                    widgets = widgets,
                    apps = apps,
                    canSetHome = canSetHome,
                    wallpaperSupported = wallpaper.isWallpaperSupported,
                    homeRequest = homeRequest,
                    returnRequests = returnRequests,
                    unlockRequests = unlockRequests,
                    returnMotion = returnMotion,
                    unlockBackdropProgress = unlockBackdropProgress,
                    onSetHome = { requestHome.launch(roles.createRequestRoleIntent(RoleManager.ROLE_HOME)) },
                    canLockScreen = GestureActionsService::canLockScreen,
                    onSystemGesture = ::performSystemGesture,
                    onAccessibilitySettings = ::openAccessibilitySettings,
                    onPickBackground = ::chooseImage,
                    configBusy = configBusy,
                    onConfigExport = { openConfigPicker(importing = false) },
                    onConfigImport = { openConfigPicker(importing = true) },
                    onOpenApp = ::openApp,
                    onAppInfo = ::openAppInfo,
                    appShortcuts = ::appShortcuts,
                    onOpenNativeShortcut = ::openNativeShortcut,
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (intent.hasCategory(Intent.CATEGORY_HOME)) {
            if (wasStopped || homeGestureFromOtherApp(intent)) {
                shortcutReturn.onHome(intent, store.motionSettings.returnToTile && roles.isRoleHeld(RoleManager.ROLE_HOME))
                if (awaitingUnlock) handleUnlock() else returnMotion.prepare()
                returnRequests++
            } else {
                // Android can briefly pause Home to deliver its own Home intent. That doesn't
                // count as an app return when onResume runs.
                wasAway = false
                shortcutReturn.clear()
                returnMotion.finish()
                // Gesture navigation can still be showing its own transition after the intent arrives.
                val scrollAfter = if (hasWindowFocus()) 0L else SystemClock.uptimeMillis() + HOME_SCROLL_HANDOFF_MILLIS
                homeRequest = HomeResetRequest(animateStartScroll = true, scrollAfter = scrollAfter)
            }
        }
    }

    private fun homeGestureFromOtherApp(intent: Intent): Boolean = try {
        val request = intent.getBundleExtra(HOME_GESTURE_CONTRACT)
        val component = request?.let {
            BundleCompat.getParcelable(it, Intent.EXTRA_COMPONENT_NAME, ComponentName::class.java)
        }
        component != null && component.packageName != packageName
    } catch (_: RuntimeException) {
        false
    }

    override fun onStart() {
        super.onStart()
        started = true
        launcherApps.registerCallback(appChanges)
        widgets.start()
        wallpaper.addOnColorsChangedListener(wallpaperChanges, mainHandler)
        loadApps()
    }

    override fun onResume() {
        super.onResume()
        store.noteFiles.setForeground(true)
        val unlocked = screenUnlocked()
        if (wasAway && unlocked && !awaitingUnlock && returnMotion.progress == 1f) returnMotion.prepare()
        wasStopped = false
        wasAway = false
        shortcutReturn.clear()
        updateHomeRole()
        if (!configBusy) refreshWallpaper()
        if (unlocked) handleUnlock() else noteScreenLock()
    }

    override fun onTopResumedActivityChanged(isTopResumedActivity: Boolean) {
        super.onTopResumedActivityChanged(isTopResumedActivity)
        // Android can give another activity the foreground without stopping Home. A dialog
        // owned by Home takes window focus but leaves this activity top-resumed.
        if (!isTopResumedActivity) wasAway = true
    }

    override fun onPause() {
        store.noteFiles.setForeground(false)
        returnMotion.finish()
        super.onPause()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) handleUnlock() else noteScreenLock()
    }

    private fun screenUnlocked() = power.isInteractive && !keyguard.isKeyguardLocked

    private fun noteScreenLock() {
        // Android can defer SCREEN_OFF while Home is stopped. Focus and resume also see the lock state.
        if (screenUnlocked()) return
        mainHandler.removeCallbacks(expireUnlock)
        awaitingUnlock = true
        scrollResetAfterUnlock = true
        returnMotion.finish()
        unlockBackdropAnimator.cancel()
        unlockBackdropProgress.floatValue = if (ValueAnimator.areAnimatorsEnabled()) 0f else 1f
    }

    private fun finishUnlock() {
        handleUnlock()
        // The unlock broadcast can precede window focus; allow that handoff, not a later return.
        if (awaitingUnlock) {
            mainHandler.removeCallbacks(expireUnlock)
            mainHandler.postDelayed(expireUnlock, 1000)
        }
    }

    private fun handleUnlock() {
        if (!screenUnlocked()) return
        // An unlock into another app still resets Home's scroll positions for the next visit.
        if (scrollResetAfterUnlock) {
            scrollResetAfterUnlock = false
            unlockRequests++
        }
        if (awaitingUnlock && hasWindowFocus()) {
            clearUnlock()
            if (ValueAnimator.areAnimatorsEnabled()) unlockBackdropAnimator.start()
        }
    }

    private fun clearUnlock() {
        awaitingUnlock = false
        mainHandler.removeCallbacks(expireUnlock)
        unlockBackdropAnimator.cancel()
        unlockBackdropProgress.floatValue = 1f
    }

    private fun refreshWallpaper(colors: WallpaperColors? = wallpaper.getWallpaperColors(WallpaperManager.FLAG_SYSTEM)) {
        store.refreshSystemWallpaper()
        systemWallpaperColors = colors
    }

    override fun onStop() {
        started = false
        wasStopped = true
        wasAway = true
        launcherApps.unregisterCallback(appChanges)
        pendingLoad?.cancel(false)
        widgets.stop()
        wallpaper.removeOnColorsChangedListener(wallpaperChanges)
        super.onStop()
    }

    override fun onDestroy() {
        unregisterReceiver(screenEvents)
        clearUnlock()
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

    private fun performSystemGesture(action: GestureAction): Boolean {
        val completed = when (action) {
            GestureAction.NOTIFICATIONS -> expandShade(quickSettings = false) ||
                GestureActionsService.perform(AccessibilityService.GLOBAL_ACTION_NOTIFICATIONS)
            GestureAction.QUICK_SETTINGS -> expandShade(quickSettings = true) ||
                GestureActionsService.perform(AccessibilityService.GLOBAL_ACTION_QUICK_SETTINGS)
            GestureAction.LOCK -> GestureActionsService.perform(AccessibilityService.GLOBAL_ACTION_LOCK_SCREEN)
            GestureAction.OVERVIEW -> GestureActionsService.perform(AccessibilityService.GLOBAL_ACTION_RECENTS)
            else -> return false
        }
        if (!completed) {
            val message = when (action) {
                GestureAction.LOCK, GestureAction.OVERVIEW -> R.string.gesture_service_description
                GestureAction.NOTIFICATIONS -> R.string.notifications_use_status_bar
                else -> R.string.gesture_action_unavailable
            }
            Toast.makeText(this, message, Toast.LENGTH_LONG).show()
        }
        return completed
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
                store.noteFiles.duringConfiguration {
                    withContext(Dispatchers.IO) {
                        if (importing) store.configuration.import(uri) else store.configuration.export(uri, pages)
                    }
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

    private fun openAppInfo(component: ComponentName, label: String): Boolean = try {
        launcherApps.startAppDetailsActivity(component, user, null, null)
        true
    } catch (_: ActivityNotFoundException) {
        showUnavailableApp(label)
        false
    } catch (_: SecurityException) {
        showUnavailableApp(label)
        false
    }

    private fun appShortcuts(component: ComponentName): List<ShortcutInfo> {
        if (!launcherApps.hasShortcutHostPermission()) return emptyList()
        return try {
            val query = LauncherApps.ShortcutQuery()
                .setPackage(component.packageName)
                .setQueryFlags(LauncherApps.ShortcutQuery.FLAG_MATCH_MANIFEST or LauncherApps.ShortcutQuery.FLAG_MATCH_DYNAMIC)
            launcherApps.getShortcuts(query, user).orEmpty().filter { it.isEnabled }.sortedBy { it.rank }
        } catch (_: SecurityException) {
            emptyList()
        } catch (_: IllegalStateException) {
            emptyList()
        }
    }

    private fun openNativeShortcut(shortcut: ShortcutInfo): Boolean = try {
        launcherApps.startShortcut(shortcut, null, null)
        shortcutReturn.clear()
        true
    } catch (_: ActivityNotFoundException) {
        showUnavailableApp(shortcut.shortLabel?.toString().orEmpty())
        false
    } catch (_: SecurityException) {
        showUnavailableApp(shortcut.shortLabel?.toString().orEmpty())
        false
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
