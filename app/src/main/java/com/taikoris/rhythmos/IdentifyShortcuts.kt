package com.taikoris.rhythmos

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context
import android.content.Intent
import android.os.Build
import android.service.quicksettings.TileService
import android.widget.RemoteViews

internal const val IDENTIFY_ACTION = "com.taikoris.rhythmos.IDENTIFY"

private fun identifyIntent(context: Context) = Intent(context, MainActivity::class.java)
    .setAction(IDENTIFY_ACTION).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)

internal fun identifyPending(context: Context) = PendingIntent.getActivity(
    context, 30, identifyIntent(context), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
)

class IdentifyTileService : TileService() {
    @SuppressLint("StartActivityAndCollapseDeprecated")
    @Suppress("DEPRECATION")
    override fun onClick() {
        super.onClick()
        if (Build.VERSION.SDK_INT >= 34) startActivityAndCollapse(identifyPending(this))
        else startActivityAndCollapse(identifyIntent(this))
    }
}

class IdentifyWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        val widget = RemoteViews(context.packageName, R.layout.identify_widget).apply {
            setOnClickPendingIntent(R.id.identify_widget, identifyPending(context))
        }
        ids.forEach { manager.updateAppWidget(it, widget) }
    }
}
