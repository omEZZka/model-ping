package com.modelping.app.widget

import android.content.Context
import android.graphics.Color
import android.widget.RemoteViews
import android.widget.RemoteViewsService
import com.modelping.app.R
import com.modelping.app.data.Store

class WidgetFactory(private val context: Context) : RemoteViewsService.RemoteViewsFactory {
    private var rows: List<Row> = emptyList()

    data class Row(val model: String, val provider: String, val status: String, val line: String, val color: Int)

    override fun onCreate() {}

    override fun onDataSetChanged() {
        val store = Store(context)
        val favorites = store.loadFavorites()
        val results = store.loadResults().associateBy { "${it.providerId}::${it.modelId}" }
        val providers = store.loadProviders().associateBy { it.id }
        rows = favorites.map { key ->
            val providerId = key.substringBefore("::")
            val modelId = key.substringAfter("::")
            val providerName = providers[providerId]?.name ?: providerId
            val r = results[key]
            if (r == null) {
                Row(modelId, providerName, "—", "$modelId | $providerName : — | —", Color.rgb(167, 181, 200))
            } else {
                val ttft = r.ttftMs?.let { "${it}мс" } ?: "—"
                val rate = r.tokPerSec?.let { "%.1f".format(it) } ?: "—"
                val sym = when (r.status) { "OK" -> "✓"; "WARN" -> "△"; else -> "✗" }
                val color = when (r.status) {
                    "OK" -> Color.rgb(0x5E, 0xEA, 0xD4)
                    "WARN" -> Color.rgb(0xFF, 0xD6, 0x6E)
                    else -> Color.rgb(0xFF, 0x8A, 0x86)
                }
                Row(modelId, providerName, r.status, "$sym $modelId | $providerName : $ttft | $rate tok/s", color)
            }
        }.sortedWith(compareBy({ it.status == "—" }, { it.provider.lowercase() }, { it.model.lowercase() }))
    }

    override fun onDestroy() { rows = emptyList() }

    override fun getCount() = rows.size

    override fun getViewAt(position: Int): RemoteViews {
        val row = rows.getOrNull(position)
        val rv = RemoteViews(context.packageName, R.layout.widget_row)
        rv.setTextViewText(R.id.widget_row_text, row?.line ?: "")
        rv.setTextColor(R.id.widget_row_text, row?.color ?: Color.WHITE)
        rv.setOnClickFillInIntent(R.id.widget_row_text, android.content.Intent())
        return rv
    }

    override fun getLoadingView(): RemoteViews? = null
    override fun getViewTypeCount() = 1
    override fun getItemId(position: Int): Long = position.toLong()
    override fun hasStableIds() = true
}
