package cn.edu.haust.campusassistant

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context
import cn.edu.haust.campusassistant.widget.CampusWidgetStore

class CampusStatusWidgetProvider : AppWidgetProvider() {
    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        appWidgetIds.forEach { id -> updateWidget(context, appWidgetManager, id) }
    }

    companion object {
        fun updateWidget(ctx: Context, mgr: AppWidgetManager, appWidgetId: Int) {
            runCatching {
                mgr.updateAppWidget(
                    appWidgetId,
                    CampusWidgetStore.buildStatusRemoteViews(ctx, 33001 + (appWidgetId and 0xFF)),
                )
            }
        }
    }
}
