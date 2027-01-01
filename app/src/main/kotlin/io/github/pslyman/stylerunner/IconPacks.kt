package io.github.pslyman.stylerunner

import android.annotation.SuppressLint
import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Resources
import android.content.res.XmlResourceParser
import android.graphics.drawable.Drawable
import android.util.Xml
import androidx.annotation.StringRes
import androidx.compose.runtime.compositionLocalOf
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserException
import java.io.IOException

internal val LocalIconPack = compositionLocalOf<IconPack?> { null }
internal val LocalUseCustomAppIcons = compositionLocalOf { true }

internal enum class IconPackScope(
    @get:StringRes val label: Int,
    val includesAllApps: Boolean,
    val includesFolderApps: Boolean,
) {
    EVERYWHERE(R.string.icon_pack_everywhere, includesAllApps = true, includesFolderApps = true),
    HOME_AND_FOLDERS(R.string.icon_pack_home_and_folders, includesAllApps = false, includesFolderApps = true),
    HOME_AND_ALL_APPS(R.string.icon_pack_home_and_all_apps, includesAllApps = true, includesFolderApps = false),
    HOME_ONLY(R.string.icon_pack_home_only, includesAllApps = false, includesFolderApps = false),
}

internal data class IconPackChoice(val packageName: String, val label: String)
internal data class PackedIcon(val packageName: String, val drawable: String) {
    fun encode() = "$packageName/$drawable"

    companion object {
        fun decode(value: String): PackedIcon? {
            val packageName = value.substringBefore('/')
            val drawable = value.substringAfter('/', "")
            return if (packageName.isBlank() || drawable.isBlank()) null else PackedIcon(packageName, drawable)
        }
    }
}

internal class IconPacks(private val packages: PackageManager) {
    fun installed(): List<IconPackChoice> {
        val intents = listOf(
            Intent("org.adw.launcher.THEMES"),
            Intent("com.novalauncher.THEME"),
            Intent("com.teslacoilsw.launcher.THEME"),
            Intent("app.lawnchair.icons.THEMED_ICON"),
            Intent("ch.deletescape.lawnchair.ICONPACK"),
            Intent(Intent.ACTION_MAIN).addCategory("com.anddoes.launcher.THEME"),
        )
        return intents.flatMap { packages.queryIntentActivities(it, 0) }
            .distinctBy { it.activityInfo.packageName }
            .map { IconPackChoice(it.activityInfo.packageName, it.activityInfo.applicationInfo.loadLabel(packages).toString()) }
            .sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.label })
    }

    @SuppressLint("DiscouragedApi") // Pack resource names are supplied at runtime.
    fun load(packageName: String): IconPack? {
        return try {
            val resources = packages.getResourcesForApplication(packageName)
            val xml = resources.getIdentifier("appfilter", "xml", packageName)
            val compiled = if (xml != 0) resources.getXml(xml).use(::readMappings) else emptyMap()
            val names = if (compiled.isNotEmpty()) compiled else resources.assets.open("appfilter.xml").use { stream ->
                val parser = Xml.newPullParser().apply { setInput(stream, null) }
                readMappings(parser)
            }
            IconPack(resources, packageName, names)
        } catch (_: PackageManager.NameNotFoundException) {
            null
        } catch (_: IOException) {
            null
        } catch (_: XmlPullParserException) {
            null
        } catch (_: Resources.NotFoundException) {
            null
        } catch (_: SecurityException) {
            null
        }
    }

    private fun readMappings(parser: XmlPullParser): Map<ComponentName, String> = buildMap {
        var event = parser.eventType
        while (event != XmlPullParser.END_DOCUMENT) {
            if (event == XmlPullParser.START_TAG && parser.name == "item") {
                val name = parser.getAttributeValue(null, "component")?.trim().orEmpty()
                val component = ComponentName.unflattenFromString(name.removePrefix("ComponentInfo{").removeSuffix("}"))
                val drawable = parser.drawableName()
                if (component != null && !drawable.isNullOrEmpty()) putIfAbsent(component, drawable)
            }
            event = parser.next()
        }
    }

    fun getIcon(icon: PackedIcon): Drawable? = try {
        packages.getResourcesForApplication(icon.packageName).packDrawable(icon.packageName, icon.drawable)
    } catch (_: PackageManager.NameNotFoundException) {
        null
    } catch (_: SecurityException) {
        null
    }
}

internal class IconPack(
    private val resources: Resources,
    val packageName: String,
    private val names: Map<ComponentName, String>,
) {
    fun getIcon(component: ComponentName) = names[component]?.let(::getIcon)

    fun getIcon(name: String) = resources.packDrawable(packageName, name)

    @SuppressLint("DiscouragedApi") // Optional icon catalog is defined by the installed pack.
    fun iconNames(): List<String> {
        val catalog = resources.getIdentifier("drawable", "xml", packageName)
        val listed = if (catalog == 0) emptyList() else try {
            resources.getXml(catalog).use { parser ->
                buildList {
                    while (parser.next() != XmlPullParser.END_DOCUMENT) {
                        if (parser.eventType == XmlPullParser.START_TAG && parser.name == "item") {
                            parser.drawableName()?.let { add(it) }
                        }
                    }
                }
            }
        } catch (_: XmlPullParserException) {
            emptyList()
        } catch (_: IOException) {
            emptyList()
        } catch (_: Resources.NotFoundException) {
            emptyList()
        }
        return (listed + names.values).mapNotNull { name ->
            name.toIntOrNull()?.let { id ->
                try { resources.getResourceEntryName(id) } catch (_: Resources.NotFoundException) { null }
            } ?: name.takeUnless { it.toIntOrNull() != null }
        }.distinct().sortedWith(String.CASE_INSENSITIVE_ORDER)
    }
}

private fun XmlPullParser.drawableName(): String? {
    val resource = (this as? XmlResourceParser)?.getAttributeResourceValue(null, "drawable", 0)
    return resource?.takeIf { it != 0 }?.toString()
        ?: getAttributeValue(null, "drawable")?.trim()?.removePrefix("@")?.removePrefix("drawable/")
}

@SuppressLint("DiscouragedApi") // Pack artwork is referenced by name across installations.
private fun Resources.packDrawable(packageName: String, name: String): Drawable? = try {
    val id = getIdentifier(name, "drawable", packageName)
    if (id == 0) null else getDrawable(id, null)
} catch (_: RuntimeException) {
    null
}
