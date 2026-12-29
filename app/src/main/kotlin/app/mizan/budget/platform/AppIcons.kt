package app.mizan.budget.platform

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import app.mizan.core.theme.AppIcon

/** Switches between the launcher icons in the manifest. */
object AppIcons {
    private val names = mapOf(AppIcon.EMERALD to "MainActivity", AppIcon.OLED_GOLD to "IconOledGold", AppIcon.PHANTOM to "IconPhantom", AppIcon.AURORA to "IconAurora", AppIcon.LIGHT to "IconLight", AppIcon.ROSE to "IconRose")
    private fun part(c: Context, i: AppIcon) = ComponentName(c.packageName, "app.mizan.budget." + names.getValue(i))

    fun use(c: Context, icon: AppIcon) {
        val p = c.packageManager
        // The new one first: without any icon for a moment, some launchers remove the app from the home screen.
        for (i in listOf(icon) + (AppIcon.entries - icon)) {
            val on = i == icon
            val state = if (on == (i == AppIcon.EMERALD)) PackageManager.COMPONENT_ENABLED_STATE_DEFAULT else if (on) PackageManager.COMPONENT_ENABLED_STATE_ENABLED else PackageManager.COMPONENT_ENABLED_STATE_DISABLED
            if (p.getComponentEnabledSetting(part(c, i)) != state) p.setComponentEnabledSetting(part(c, i), state, PackageManager.DONT_KILL_APP)
        }
    }

    fun current(c: Context): AppIcon = AppIcon.entries.firstOrNull { it != AppIcon.EMERALD && c.packageManager.getComponentEnabledSetting(part(c, it)) == PackageManager.COMPONENT_ENABLED_STATE_ENABLED } ?: AppIcon.EMERALD
}
