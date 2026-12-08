package app.vpn8

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.widget.RemoteViews

/**
 * The tiny widget (1 x 1, the size of an app icon): only the word "8VPN", red while disconnected,
 * green while connected, amber while it connects. Stretched wider or taller, a connect / disconnect
 * button appears under or beside it. Tapping the word opens the app.
 * It is redrawn together with the other widgets ([VpnWidget.refresh] calls [refresh]).
 */
class VpnWidgetMini : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        SettingsStore.init(context)
        for (id in ids) manager.updateAppWidget(id, build(context, manager.getAppWidgetOptions(id)))
    }

    override fun onAppWidgetOptionsChanged(context: Context, manager: AppWidgetManager, id: Int, newOptions: Bundle) {
        SettingsStore.init(context)
        manager.updateAppWidget(id, build(context, newOptions))
    }

    companion object {
        /** Redraws every placed tiny widget (nothing happens when there is none). */
        fun refresh(ctx: Context) {
            val app = ctx.applicationContext
            val mgr = AppWidgetManager.getInstance(app)
            val ids = mgr.getAppWidgetIds(ComponentName(app, VpnWidgetMini::class.java))
            if (ids.isEmpty()) return
            SettingsStore.init(app)
            for (id in ids) runCatching { mgr.updateAppWidget(id, build(app, mgr.getAppWidgetOptions(id))) }
        }

        private fun build(base: Context, options: Bundle?): RemoteViews {
            val ctx = LocaleHelper.wrap(base.applicationContext)
            val phase = Engine.status.value.phase
            val paused = Engine.paused.value && phase == Phase.CONNECTED

            // Size in dp as the launcher reports it (the portrait width and the landscape height are the safe ones).
            val w = options?.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 0) ?: 0
            val h = options?.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, 0) ?: 0
            val layout = when {
                h >= 100 -> R.layout.widget_vpn_mini_col
                w >= 110 -> R.layout.widget_vpn_mini_row
                else -> R.layout.widget_vpn_mini
            }
            val rv = RemoteViews(ctx.packageName, layout)

            val color = when {
                paused -> R.color.widget_mini_amber
                phase == Phase.CONNECTED -> R.color.widget_mini_green
                phase == Phase.IDLE -> R.color.widget_mini_red
                else -> R.color.widget_mini_amber // connecting, reconnecting, stopping
            }
            rv.setTextColor(R.id.w_mark, Compat.color(ctx, color))

            val flags = Compat.immutable() or PendingIntent.FLAG_UPDATE_CURRENT
            rv.setOnClickPendingIntent(
                R.id.widget_root,
                PendingIntent.getActivity(ctx, 15, Intent(ctx, MainActivity::class.java), flags)
            )

            if (layout != R.layout.widget_vpn_mini) {
                val on = phase == Phase.IDLE || phase == Phase.STOPPING || paused
                rv.setTextViewText(
                    R.id.w_toggle,
                    ctx.getString(if (paused) R.string.action_resume else if (on) R.string.action_connect else R.string.disconnect)
                )
                rv.setInt(R.id.w_toggle, "setBackgroundResource", if (on) R.drawable.widget_btn_on else R.drawable.widget_btn_off)
                rv.setTextColor(R.id.w_toggle, Compat.color(ctx, if (on) R.color.widget_btn_on_text else R.color.widget_btn_off_text))
                rv.setOnClickPendingIntent(
                    R.id.w_toggle,
                    PendingIntent.getActivity(ctx, 14, Intent(ctx, ToggleActivity::class.java).setAction(ToggleActivity.ACTION), flags)
                )
            }
            return rv
        }
    }
}
