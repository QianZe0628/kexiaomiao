package cn.edu.haust.campusassistant

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context
import android.content.Intent
import cn.edu.haust.campusassistant.widget.CampusWidgetStore

class WeekScheduleWidgetProvider : AppWidgetProvider() {
    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        when (intent.action) {
            ACTION_PREV_WEEK -> {
                CampusWidgetStore.shiftWeekOffset(context, -1)
                CampusWidgetStore.refreshAllWidgets(context)
            }
            ACTION_NEXT_WEEK -> {
                CampusWidgetStore.shiftWeekOffset(context, +1)
                CampusWidgetStore.refreshAllWidgets(context)
            }
            ACTION_RESET_WEEK -> {
                CampusWidgetStore.resetWeekOffset(context)
                CampusWidgetStore.refreshAllWidgets(context)
            }
        }
    }

    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        appWidgetIds.forEach { id -> updateWidget(context, appWidgetManager, id) }
    }

    companion object {
        const val ACTION_PREV_WEEK = "cn.edu.haust.campusassistant.widget.ACTION_PREV_WEEK"
        const val ACTION_NEXT_WEEK = "cn.edu.haust.campusassistant.widget.ACTION_NEXT_WEEK"
        const val ACTION_RESET_WEEK = "cn.edu.haust.campusassistant.widget.ACTION_RESET_WEEK"

        fun updateWidget(ctx: Context, mgr: AppWidgetManager, appWidgetId: Int) {
            runCatching {
                mgr.updateAppWidget(
                    appWidgetId,
                    CampusWidgetStore.buildWeekRemoteViews(ctx, 32001 + (appWidgetId and 0xFF)),
                )
            }
        }
    }
}
