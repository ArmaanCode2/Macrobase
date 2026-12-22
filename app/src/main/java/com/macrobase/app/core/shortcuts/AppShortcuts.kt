package com.macrobase.app.core.shortcuts

import android.content.Context
import android.content.Intent
import android.content.pm.ShortcutInfo
import android.content.pm.ShortcutManager
import android.graphics.drawable.Icon
import android.util.Log
import androidx.annotation.DrawableRes
import com.macrobase.app.MainActivity
import com.macrobase.app.R

/** What a long press on the app's icon offers, in the order the launcher shows it. */
enum class AppShortcut(val id: String, val action: String, val label: String, @DrawableRes val icon: Int) {
    SEARCH("search", "com.macrobase.app.ACTION_SHORTCUT_SEARCH", "Search foods", R.drawable.ic_shortcut_search),
    SCAN_LABEL("scan_label", "com.macrobase.app.ACTION_SHORTCUT_SCAN_LABEL", "Scan label", R.drawable.ic_shortcut_scan),
    LOG_WATER("log_water", "com.macrobase.app.ACTION_SHORTCUT_LOG_WATER", "Log water", R.drawable.ic_shortcut_water)
}

/**
 * The shortcut a launch came from, or null. As for a widget tap (BUG-030), a recreated activity and
 * a task reopened from Recents still carry the intent that started them, and it was handled then.
 */
internal fun shortcutToOpen(action: String?, isRecreated: Boolean, launchedFromHistory: Boolean): AppShortcut? =
    if (isRecreated || launchedFromHistory) null else AppShortcut.entries.firstOrNull { it.action == action }

/**
 * Tells the launcher the app's shortcuts. They are set from code because a shortcuts.xml names one
 * fixed package, and the debug and fast builds are installed under their own.
 */
internal fun publishAppShortcuts(context: Context) {
    val manager = context.getSystemService(ShortcutManager::class.java) ?: return
    val shortcuts = AppShortcut.entries.mapIndexed { rank, shortcut ->
        ShortcutInfo.Builder(context, shortcut.id)
            .setShortLabel(shortcut.label)
            .setIcon(Icon.createWithResource(context, shortcut.icon))
            .setRank(rank)
            .setIntent(
                Intent(context, MainActivity::class.java)
                    .setAction(shortcut.action)
                    // As the widget's: the running activity gets onNewIntent and keeps its screens
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            )
            .build()
    }
    try {
        manager.dynamicShortcuts = shortcuts
    } catch (e: Exception) {
        // The phone is still locked after a restart, or the launcher has no shortcuts: the app works without
        Log.w("AppShortcuts", "Shortcuts not set: ${e.message}")
    }
}
