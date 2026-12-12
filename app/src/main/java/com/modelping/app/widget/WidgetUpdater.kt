package com.modelping.app.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.RemoteViews
import com.modelping.app.MainActivity
import com.modelping.app.R
import com.modelping.app.data.Store
import java.text.SimpleDateFormat
import java.util.Locale

class ModelPingWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        WidgetUpdater.update(context)
    }

    companion object {
        const val ACTION_REFRESH = "com.modelping.app.WIDGET_REFRESH"
        val EXTRA = "appwidget"
    }
}

/**
 * Отображает избранные модели в формате:
 *   Model | Provider : ttft | tok/s
 */
object WidgetUpdater {
    fun update(context: Context) {
        val manager = AppWidgetManager.getInstance(context)
        val id = ComponentName(context, ModelPingWidget::class.java)
        val ids = manager.getAppWidgetIds(id)
        val store = Store(context)
        val favorites = store.loadFavorites()
        val results = store.loadResults().associateBy { "${it.providerId}::${it.modelId}" }
        val providers = store.loadProviders().associateBy { it.id }
        val settings = store.loadSettings()

        val now = System.currentTimeMillis()
        val timeStr = SimpleDateFormat("HH:mm", Locale.getDefault()).format(java.util.Date(now))

        for (widgetId in ids) {
            val views = RemoteViews(context.packageName, R.layout.widget_modelping)
            views.setTextViewText(R.id.widget_header, "ModelPing · $timeStr")

            val intent = Intent(context, WidgetService::class.java).apply {
                putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, widgetId)
                data = Uri.parse(toUri(Intent.URI_INTENT_SCHEME))
            }
            views.setRemoteAdapter(R.id.widget_list, intent)
            views.setEmptyView(R.id.widget_list, R.id.widget_empty)

            val open = PendingIntent.getActivity(
                context, 0,
                Intent(context, MainActivity::class.java),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            views.setOnClickPendingIntent(R.id.widget_header, open)
            val template = PendingIntent.getActivity(
                context, 1,
                Intent(context, MainActivity::class.java),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE
            )
            views.setPendingIntentTemplate(R.id.widget_list, template)
            manager.updateAppWidget(widgetId, views)
        }
    }
}
