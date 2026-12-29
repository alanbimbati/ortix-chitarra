package dev.ortix.chitarra

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.net.Uri
import android.os.Bundle
import android.view.View
import android.widget.RemoteViews

/**
 * I due widget. Nessun servizio né aggiornamento periodico: si ridisegnano quando Android li
 * crea o ridimensiona e quando [Store] salva o elimina una trascrizione.
 */
object Widgets {
    const val ACTION_PICK = "dev.ortix.chitarra.action.PICK"
    const val ACTION_OPEN = "dev.ortix.chitarra.action.OPEN"

    fun refresh(ctx: Context) {
        // un widget che non si ridisegna non deve far fallire il salvataggio
        runCatching {
            val m = AppWidgetManager.getInstance(ctx)
            newTab(ctx, m, m.getAppWidgetIds(ComponentName(ctx, NewTabWidget::class.java)))
            for (id in m.getAppWidgetIds(ComponentName(ctx, RecentWidget::class.java))) recent(ctx, m, id)
        }
    }

    private fun tap(ctx: Context, action: String?, tabId: String? = null): PendingIntent {
        val i = Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (action == null) i.setAction(Intent.ACTION_MAIN) else i.setAction(action)
        // il dato distingue i PendingIntent di righe diverse
        if (tabId != null) i.data = Uri.fromParts("tab", tabId, null)
        return PendingIntent.getActivity(ctx, 0, i, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    }

    fun newTab(ctx: Context, m: AppWidgetManager, ids: IntArray) {
        if (ids.isEmpty()) return
        val last = Store.all(ctx).firstOrNull()
        val v = RemoteViews(ctx.packageName, R.layout.widget_new_tab)
        v.setTextViewText(R.id.widgetTitle, last?.title ?: ctx.getString(R.string.widget_new_name))
        v.setTextViewText(R.id.widgetMeta,
            last?.let { WidgetText.meta(it.key, it.bpm) } ?: ctx.getString(R.string.widget_empty_short))
        v.setOnClickPendingIntent(R.id.widgetLast, if (last == null) tap(ctx, null) else tap(ctx, ACTION_OPEN, last.id))
        v.setOnClickPendingIntent(R.id.widgetNew, tap(ctx, ACTION_PICK))
        m.updateAppWidget(ids, v)
    }

    fun recent(ctx: Context, m: AppWidgetManager, id: Int) {
        val o = m.getAppWidgetOptions(id)
        // in verticale vale l'altezza massima, in orizzontale la minima
        val landscape = ctx.resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
        val height = o.getInt(if (landscape) AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT else AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT)
        val items = Store.all(ctx).take(WidgetText.rows(height))
        val v = RemoteViews(ctx.packageName, R.layout.widget_recent)
        v.removeAllViews(R.id.widgetRows)
        for (item in items) {
            val row = RemoteViews(ctx.packageName, R.layout.widget_row)
            row.setTextViewText(R.id.widgetTitle, item.title)
            row.setTextViewText(R.id.widgetMeta, WidgetText.meta(item.key, item.bpm))
            row.setOnClickPendingIntent(R.id.widgetRow, tap(ctx, ACTION_OPEN, item.id))
            v.addView(R.id.widgetRows, row)
        }
        v.setViewVisibility(R.id.widgetEmpty, if (items.isEmpty()) View.VISIBLE else View.GONE)
        v.setOnClickPendingIntent(R.id.widgetHeader, tap(ctx, null))
        v.setOnClickPendingIntent(R.id.widgetEmpty, tap(ctx, ACTION_PICK))
        m.updateAppWidget(id, v)
    }
}

class NewTabWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) = Widgets.newTab(context, manager, ids)
}

class RecentWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        for (id in ids) Widgets.recent(context, manager, id)
    }

    override fun onAppWidgetOptionsChanged(context: Context, manager: AppWidgetManager, id: Int, options: Bundle) =
        Widgets.recent(context, manager, id)
}
