package io.github.pslyman.stylerunner

import android.app.Activity
import android.app.role.RoleManager
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.pm.LauncherApps
import android.graphics.Rect
import android.os.Build
import android.os.Bundle
import android.os.Process
import android.os.UserHandle
import android.view.View
import android.view.WindowInsets
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.ListView
import android.widget.TextView
import android.widget.Toast
import java.text.Collator
import java.util.concurrent.Executors
import java.util.concurrent.Future

class HomeActivity : Activity() {
    private val appLoader = Executors.newSingleThreadExecutor()
    private val user = Process.myUserHandle()
    private var pendingLoad: Future<*>? = null
    private var loadVersion = 0
    private var started = false

    private lateinit var launcherApps: LauncherApps
    private lateinit var roles: RoleManager
    private lateinit var setDefaultHome: Button
    private lateinit var appsStatus: TextView
    private lateinit var appsAdapter: ArrayAdapter<AppEntry>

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
        setContentView(R.layout.activity_home)
        launcherApps = getSystemService(LauncherApps::class.java)
        roles = getSystemService(RoleManager::class.java)
        setDefaultHome = findViewById(R.id.set_default_home)
        appsStatus = findViewById(R.id.apps_status)
        val appsList = findViewById<ListView>(R.id.apps)
        val home = findViewById<View>(R.id.home)

        setDefaultHome.setOnClickListener { requestHomeRole() }
        appsAdapter = ArrayAdapter(this, android.R.layout.simple_list_item_1)
        appsList.adapter = appsAdapter
        appsList.emptyView = appsStatus
        appsList.setOnItemClickListener { _, row, position, _ ->
            appsAdapter.getItem(position)?.let { openApp(it, row) }
        }

        if (Build.VERSION.SDK_INT >= 35) {
            home.setOnApplyWindowInsetsListener { view, insets ->
                val safeArea = insets.getInsets(
                    WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout()
                )
                view.setPadding(safeArea.left, safeArea.top, safeArea.right, safeArea.bottom)
                insets
            }
        }
    }

    override fun onStart() {
        super.onStart()
        started = true
        launcherApps.registerCallback(appChanges)
        loadApps()
    }

    override fun onResume() {
        super.onResume()
        val canSetHome = roles.isRoleAvailable(RoleManager.ROLE_HOME) &&
            !roles.isRoleHeld(RoleManager.ROLE_HOME)
        setDefaultHome.visibility = if (canSetHome) View.VISIBLE else View.GONE
    }

    override fun onStop() {
        started = false
        launcherApps.unregisterCallback(appChanges)
        pendingLoad?.cancel(false)
        super.onStop()
    }

    override fun onDestroy() {
        appLoader.shutdownNow()
        super.onDestroy()
    }

    @Suppress("DEPRECATION")
    private fun requestHomeRole() {
        startActivityForResult(roles.createRequestRoleIntent(RoleManager.ROLE_HOME), 1)
    }

    private fun refreshFor(changedUser: UserHandle) {
        if (started && changedUser == user) loadApps()
    }

    private fun loadApps() {
        val version = ++loadVersion
        pendingLoad?.cancel(false)
        pendingLoad = appLoader.submit {
            val byLabel = compareBy<AppEntry, String>(Collator.getInstance()) { it.label }
            val apps = launcherApps.getActivityList(null, user)
                .filter { it.componentName.packageName != packageName }
                .map { AppEntry(it.componentName, it.label.toString()) }
                .sortedWith(byLabel.thenBy { it.component.flattenToString() })

            runOnUiThread {
                if (started && version == loadVersion) {
                    appsStatus.setText(R.string.no_apps)
                    appsAdapter.setNotifyOnChange(false)
                    appsAdapter.clear()
                    appsAdapter.addAll(apps)
                    appsAdapter.notifyDataSetChanged()
                }
            }
        }
    }

    private fun openApp(app: AppEntry, row: View) {
        val sourceBounds = Rect()
        val location = IntArray(2)
        row.getLocationOnScreen(location)
        sourceBounds.set(location[0], location[1], location[0] + row.width, location[1] + row.height)

        try {
            launcherApps.startMainActivity(app.component, user, sourceBounds, null)
        } catch (_: ActivityNotFoundException) {
            showUnavailableApp(app)
        } catch (_: SecurityException) {
            showUnavailableApp(app)
        }
    }

    private fun showUnavailableApp(app: AppEntry) {
        Toast.makeText(this, getString(R.string.app_unavailable, app.label), Toast.LENGTH_SHORT).show()
        loadApps()
    }

    private data class AppEntry(val component: ComponentName, val label: String) {
        override fun toString() = label
    }
}
