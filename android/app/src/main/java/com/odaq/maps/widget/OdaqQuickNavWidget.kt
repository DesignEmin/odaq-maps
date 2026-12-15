package com.odaq.maps.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import com.odaq.maps.MainActivity
import com.odaq.maps.R

class OdaqQuickNavWidget : AppWidgetProvider() {

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray
    ) {
        for (widgetId in appWidgetIds) {
            val views = RemoteViews(context.packageName, R.layout.widget_quick_nav)
            views.setOnClickPendingIntent(
                R.id.widget_search_btn,
                createActionPendingIntent(context, ACTION_WIDGET_SEARCH, 101)
            )
            views.setOnClickPendingIntent(
                R.id.widget_home_btn,
                createActionPendingIntent(context, ACTION_WIDGET_HOME, 102)
            )
            views.setOnClickPendingIntent(
                R.id.widget_work_btn,
                createActionPendingIntent(context, ACTION_WIDGET_WORK, 103)
            )
            views.setOnClickPendingIntent(
                R.id.widget_parked_btn,
                createActionPendingIntent(context, ACTION_WIDGET_PARKED, 104)
            )
            appWidgetManager.updateAppWidget(widgetId, views)
        }
    }

    private fun createActionPendingIntent(
        context: Context,
        action: String,
        requestCode: Int
    ): PendingIntent {
        val intent = Intent(context, MainActivity::class.java).apply {
            this.action = action
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        return PendingIntent.getActivity(
            context,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    companion object {
        const val ACTION_WIDGET_SEARCH = "com.odaq.maps.WIDGET_SEARCH"
        const val ACTION_WIDGET_HOME = "com.odaq.maps.WIDGET_HOME"
        const val ACTION_WIDGET_WORK = "com.odaq.maps.WIDGET_WORK"
        const val ACTION_WIDGET_PARKED = "com.odaq.maps.WIDGET_PARKED"
    }
}
