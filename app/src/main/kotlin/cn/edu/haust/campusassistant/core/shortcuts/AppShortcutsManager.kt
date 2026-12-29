package cn.edu.haust.campusassistant.core.shortcuts

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.graphics.drawable.IconCompat
import cn.edu.haust.campusassistant.MainActivity
import cn.edu.haust.campusassistant.R
import cn.edu.haust.campusassistant.core.push.PushContract

object AppShortcutsManager {
    const val ROUTE_SCHEDULE = "schedule"
    const val ROUTE_CHARGERS = "chargers"
    const val ROUTE_ELECTIVES = "electives"
    const val ROUTE_GRADES = "grades"

    internal data class Destination(val id: String, val route: String, @StringRes val label: Int, @DrawableRes val icon: Int)

    internal val destinations = listOf(
        Destination("shortcut_schedule", ROUTE_SCHEDULE, R.string.widget_today_label, R.drawable.ic_shortcut_schedule),
        Destination("shortcut_chargers", ROUTE_CHARGERS, R.string.shortcut_chargers_label, R.drawable.ic_shortcut_chargers),
        Destination("shortcut_electives", ROUTE_ELECTIVES, R.string.shortcut_electives_label, R.drawable.ic_shortcut_electives),
        Destination("shortcut_grades", ROUTE_GRADES, R.string.shortcut_grades_label, R.drawable.ic_shortcut_grades),
    )

    fun routeIntent(context: Context, route: String, action: String = Intent.ACTION_VIEW): Intent {
        require(destinations.any { it.route == route })
        return Intent(action).setClass(context, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            .putExtra(PushContract.EXTRA_ROUTE, route)
    }

    fun ensureDynamicShortcuts(context: Context) {
        runCatching {
            val flags = ShortcutManagerCompat.FLAG_MATCH_MANIFEST or ShortcutManagerCompat.FLAG_MATCH_DYNAMIC or
                ShortcutManagerCompat.FLAG_MATCH_PINNED
            val registered = ShortcutManagerCompat.getShortcuts(context, flags)
            val immutable = registered.filter { it.isImmutable || it.isDeclaredInManifest }.mapTo(hashSetOf()) { it.id }
            val component = ComponentName(context, MainActivity::class.java)
            val occupied = registered.count {
                (it.isDeclaredInManifest || it.isDynamic) && it.activity == component
            }
            val capacity = (ShortcutManagerCompat.getMaxShortcutCountPerActivity(context) - occupied).coerceAtLeast(0)
            val dynamic = registered.filter { it.isDynamic }.mapTo(hashSetOf()) { it.id }
            val mutable = destinations.filter { it.id !in immutable }
            val updates = mutable.filter { it.id in dynamic }.map { shortcut(context, it) }
            val additions = mutable.filterNot { it.id in dynamic }.take(capacity).map { shortcut(context, it) }
            if (updates.isNotEmpty()) ShortcutManagerCompat.updateShortcuts(context, updates)
            if (additions.isNotEmpty()) ShortcutManagerCompat.addDynamicShortcuts(context, additions)
        }
    }

    fun reportUsed(context: Context, route: String) {
        val id = destinations.firstOrNull { it.route == route }?.id ?: return
        runCatching { ShortcutManagerCompat.reportShortcutUsed(context, id) }
    }

    private fun shortcut(context: Context, destination: Destination): ShortcutInfoCompat =
        ShortcutInfoCompat.Builder(context, destination.id)
            .setActivity(ComponentName(context, MainActivity::class.java))
            .setShortLabel(context.getString(destination.label))
            .setIcon(IconCompat.createWithResource(context, destination.icon))
            .setRank(destinations.indexOf(destination))
            .setIntent(routeIntent(context, destination.route))
            .build()
}
