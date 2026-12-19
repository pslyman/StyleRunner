package io.github.pslyman.stylerunner

import android.app.role.RoleManager
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Intent
import android.content.pm.LauncherActivityInfo
import android.content.pm.LauncherApps
import android.graphics.Color
import android.graphics.Rect
import android.os.Bundle
import android.os.Process
import android.os.UserHandle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.text.Collator
import java.util.concurrent.Executors
import java.util.concurrent.Future

class HomeActivity : ComponentActivity() {
    private val appLoader = Executors.newSingleThreadExecutor()
    private val user = Process.myUserHandle()
    private var pendingLoad: Future<*>? = null
    private var loadVersion = 0
    private var started = false

    private lateinit var launcherApps: LauncherApps
    private lateinit var roles: RoleManager
    private lateinit var widgets: HomeWidgets
    private var canSetHome by mutableStateOf(false)
    private var apps by mutableStateOf<List<AppEntry>?>(null)
    private var homeRequests by mutableIntStateOf(0)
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
        val store = HomeStore(this)
        widgets = HomeWidgets(this, store, bindWidget::launch)
        widgets.restore(savedInstanceState)
        setContent {
            HomeWorkspace(
                store = store,
                widgets = widgets,
                apps = apps,
                canSetHome = canSetHome,
                homeRequests = homeRequests,
                onSetHome = { requestHome.launch(roles.createRequestRoleIntent(RoleManager.ROLE_HOME)) },
                onOpenApp = ::openApp,
            )
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (intent.hasCategory(Intent.CATEGORY_HOME)) homeRequests++
    }

    override fun onStart() {
        super.onStart()
        started = true
        launcherApps.registerCallback(appChanges)
        widgets.start()
        loadApps()
    }

    override fun onResume() {
        super.onResume()
        updateHomeRole()
    }

    override fun onStop() {
        started = false
        launcherApps.unregisterCallback(appChanges)
        pendingLoad?.cancel(false)
        widgets.stop()
        super.onStop()
    }

    override fun onDestroy() {
        appLoader.shutdownNow()
        super.onDestroy()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        widgets.save(outState)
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

    private fun openApp(component: ComponentName, label: String, sourceBounds: Rect?) {
        try {
            launcherApps.startMainActivity(component, user, sourceBounds, null)
        } catch (_: ActivityNotFoundException) {
            showUnavailableApp(label)
        } catch (_: SecurityException) {
            showUnavailableApp(label)
        }
    }

    private fun showUnavailableApp(label: String) {
        Toast.makeText(this, getString(R.string.app_unavailable, label), Toast.LENGTH_SHORT).show()
        loadApps()
    }
}

internal data class AppEntry(val activity: LauncherActivityInfo, val label: String) {
    val component get() = activity.componentName
}
