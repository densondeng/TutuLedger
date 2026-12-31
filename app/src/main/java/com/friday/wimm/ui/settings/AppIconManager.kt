package com.friday.wimm.ui.settings

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.annotation.DrawableRes
import com.friday.wimm.MainActivity
import com.friday.wimm.R

internal enum class AppIcon(val title: String, @get:DrawableRes val preview: Int) {
    A("小金毛挥手", R.drawable.app_icon_a),
    B("马尔济斯送爱心", R.drawable.app_icon_b),
    C("双狗滑板车", R.drawable.app_icon_c),
    D("小狗厨师", R.drawable.app_icon_d),
    E("兔耳小狗", R.drawable.app_icon_e),
    F("开心庆祝", R.drawable.app_icon_f);

    companion object {
        val DEFAULT = E
    }
}

internal interface LauncherComponents {
    fun state(icon: AppIcon): Int
    fun update(changes: List<Pair<AppIcon, Int>>)
}

internal class AppIconManager(private val components: LauncherComponents) {
    constructor(context: Context) : this(AndroidLauncherComponents(context))

    // Component states are persisted by Android, including across process restarts and app updates.
    fun currentIcon(): AppIcon {
        return AppIcon.entries.firstOrNull { icon ->
            when (components.state(icon)) {
                PackageManager.COMPONENT_ENABLED_STATE_ENABLED -> true
                PackageManager.COMPONENT_ENABLED_STATE_DEFAULT -> icon == AppIcon.DEFAULT
                else -> false
            }
        } ?: AppIcon.DEFAULT
    }

    fun select(icon: AppIcon) {
        val previous = AppIcon.entries.map { it to components.state(it) }
        val changes = (listOf(icon) + AppIcon.entries.filter { it != icon }).map { candidate ->
            candidate to if (candidate == icon) {
                PackageManager.COMPONENT_ENABLED_STATE_ENABLED
            } else {
                PackageManager.COMPONENT_ENABLED_STATE_DISABLED
            }
        }
        try {
            components.update(changes)
        } catch (error: RuntimeException) {
            // Restore the old entry before undoing the other changes on older Android versions.
            runCatching {
                components.update(previous.sortedBy { (candidate, state) ->
                    if (state == PackageManager.COMPONENT_ENABLED_STATE_ENABLED ||
                        state == PackageManager.COMPONENT_ENABLED_STATE_DEFAULT && candidate == AppIcon.DEFAULT) 0 else 1
                })
            }
            throw error
        }
    }
}

private class AndroidLauncherComponents(context: Context) : LauncherComponents {
    private val packageManager = context.packageManager
    private val components = AppIcon.entries.associateWith {
        ComponentName(context, "${MainActivity::class.java.name}Icon${it.name}")
    }

    override fun state(icon: AppIcon): Int {
        return packageManager.getComponentEnabledSetting(components.getValue(icon))
    }

    override fun update(changes: List<Pair<AppIcon, Int>>) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            packageManager.setComponentEnabledSettings(changes.map { (icon, state) ->
                PackageManager.ComponentEnabledSetting(components.getValue(icon), state, PackageManager.DONT_KILL_APP)
            })
        } else {
            // Enable the destination first so older Android versions always retain a launcher entry.
            changes.forEach { (icon, state) ->
                packageManager.setComponentEnabledSetting(components.getValue(icon), state, PackageManager.DONT_KILL_APP)
            }
        }
    }
}
