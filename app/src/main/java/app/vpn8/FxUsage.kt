package app.vpn8

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale

/** One day of one account's (or all accounts') data use. [key] is yyyyMMdd. */
class DayUsage(val key: String, val bytes: Long)

/** The active account as last seen: shown by the widget while the VPN is off. */
class FxSummary(val email: String, val leftText: String)

/**
 * Daily data use of the Firefox VPN accounts. Mozilla only reports "data left", so the use of a day is
 * the drop of that number between two samples (taken while a Firefox session runs). A rise (the monthly
 * reset) only moves the baseline. Everything lives in one small JSON string, 62 days per account.
 */
object FxUsage {
    private const val KEEP_DAYS = 62
    private lateinit var prefs: SharedPreferences
    private val lock = Any()

    private fun p(ctx: Context): SharedPreferences {
        if (!::prefs.isInitialized) prefs = ctx.applicationContext.getSharedPreferences("fx_usage", Context.MODE_PRIVATE)
        return prefs
    }

    private fun dayKey(cal: Calendar): String = SimpleDateFormat("yyyyMMdd", Locale.US).format(cal.time)

    private fun load(ctx: Context): JSONObject =
        try { JSONObject(p(ctx).getString("data", null) ?: "{}") } catch (_: Exception) { JSONObject() }

    private fun save(ctx: Context, o: JSONObject) {
        p(ctx).edit().putString("data", o.toString()).apply()
    }

    /** Short "12.3 GB" text. */
    fun gb(bytes: Long): String = String.format(Locale.US, "%.1f GB", bytes.coerceAtLeast(0) / 1_073_741_824.0)

    /** "850 MB" or "1.2 GB" for chart numbers. */
    fun size(bytes: Long): String = when {
        bytes >= 1_073_741_824L -> String.format(Locale.US, "%.1f GB", bytes / 1_073_741_824.0)
        bytes >= 1_048_576L -> String.format(Locale.US, "%d MB", bytes / 1_048_576L)
        bytes >= 1024L -> String.format(Locale.US, "%d KB", bytes / 1024L)
        else -> "$bytes B"
    }

    /**
     * Takes one sample of every account: adds the day's use, then raises the low-data alert and the
     * account-changed notice when they are due. Cheap: one JSON read and write.
     */
    fun record(ctx: Context, list: List<FxAccountInfo>, alertPercent: Int, notifySwitch: Boolean) {
        val alerts = ArrayList<FxAccountInfo>()
        var switchedTo: FxAccountInfo? = null
        synchronized(lock) {
            val root = load(ctx)
            val accs = root.optJSONObject("acc") ?: JSONObject().also { root.put("acc", it) }
            val today = dayKey(Calendar.getInstance())
            val oldest = Calendar.getInstance().also { it.add(Calendar.DAY_OF_YEAR, -KEEP_DAYS) }.let { dayKey(it) }
            val ids = list.map { it.id }.toSet()
            // Accounts that were removed take their history with them.
            val gone = ArrayList<String>()
            accs.keys().forEach { if (it !in ids) gone.add(it) }
            gone.forEach { accs.remove(it) }

            for (a in list) {
                val e = accs.optJSONObject(a.id) ?: JSONObject().also { accs.put(a.id, it) }
                e.put("email", a.email)
                if (a.needsSignIn || a.unlimited || a.limitBytes <= 0) continue
                val days = e.optJSONObject("days") ?: JSONObject().also { e.put("days", it) }
                val prev = e.optLong("last", -1L)
                val now = a.remainingBytes.coerceAtLeast(0)
                // A gap of more than 15 minutes (the VPN was off) only moves the baseline: whatever
                // dropped in between is not use of this session and must not be put on today's bar.
                val fresh = System.currentTimeMillis() - e.optLong("t", 0L) <= 15 * 60_000L
                if (fresh && prev >= 0 && e.optString("reset") == a.resetDate && now < prev) {
                    days.put(today, days.optLong(today, 0L) + (prev - now))
                }
                e.put("t", System.currentTimeMillis())
                e.put("last", now)
                e.put("limit", a.limitBytes)
                e.put("reset", a.resetDate)
                val old = ArrayList<String>()
                days.keys().forEach { if (it < oldest) old.add(it) }
                old.forEach { days.remove(it) }

                if (alertPercent > 0 && a.enabled) {
                    val used = (a.limitBytes - now) * 100.0 / a.limitBytes
                    val key = a.resetDate + "#" + alertPercent
                    if (used >= alertPercent && e.optString("alert") != key) {
                        e.put("alert", key)
                        alerts.add(a)
                    }
                }
            }

            val active = list.firstOrNull { it.active }
            val before = root.optString("active")
            if (active != null) {
                if (notifySwitch && alertPercent > 0 && before.isNotEmpty() && before != active.id) switchedTo = active
                root.put("active", active.id)
            }
            save(ctx, root)
        }
        for (a in alerts) FxAlerts.lowData(ctx, a, alertPercent)
        switchedTo?.let { FxAlerts.switched(ctx, it) }
    }

    /** Last [days] days, oldest first, zeros included. [id] null = all accounts together. */
    fun daily(ctx: Context, id: String?, days: Int): List<DayUsage> {
        val accs = synchronized(lock) { load(ctx).optJSONObject("acc") } ?: JSONObject()
        val out = ArrayList<DayUsage>()
        val cal = Calendar.getInstance()
        cal.add(Calendar.DAY_OF_YEAR, -(days - 1))
        repeat(days) {
            val k = dayKey(cal)
            var sum = 0L
            if (id != null) sum = accs.optJSONObject(id)?.optJSONObject("days")?.optLong(k, 0L) ?: 0L
            else accs.keys().forEach { sum += accs.optJSONObject(it)?.optJSONObject("days")?.optLong(k, 0L) ?: 0L }
            out.add(DayUsage(k, sum))
            cal.add(Calendar.DAY_OF_YEAR, 1)
        }
        return out
    }

    /** The active account and what is left on it, from the last sample (null before the first one). */
    fun summary(ctx: Context): FxSummary? {
        val root = synchronized(lock) { load(ctx) }
        val id = root.optString("active").ifEmpty { return null }
        val e = root.optJSONObject("acc")?.optJSONObject(id) ?: return null
        if (e.optLong("limit", 0) <= 0) return null
        return FxSummary(e.optString("email"), gb(e.optLong("last", 0)))
    }

    /** True once any use has been recorded (the widget shows its chart only then). */
    fun hasData(ctx: Context): Boolean {
        val accs = synchronized(lock) { load(ctx).optJSONObject("acc") } ?: return false
        accs.keys().forEach { id ->
            val days = accs.optJSONObject(id)?.optJSONObject("days") ?: return@forEach
            days.keys().forEach { k -> if (days.optLong(k, 0L) > 0L) return true }
        }
        return false
    }

    /** "name" of "name@host" for chips and the widget. */
    fun shortName(email: String): String = email.substringBefore('@').ifEmpty { email }
}

/** Low-data and account-changed notifications (their own channel, louder than the VPN status one). */
object FxAlerts {
    private const val CHANNEL = "fx_alerts"
    private const val SWITCH_ID = 9

    private fun nm(ctx: Context): NotificationManager {
        val m = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (android.os.Build.VERSION.SDK_INT >= 26) {
            m.createNotificationChannel(
                NotificationChannel(CHANNEL, ctx.getString(R.string.notif_channel_alerts), NotificationManager.IMPORTANCE_DEFAULT)
            )
        }
        return m
    }

    private fun builder(ctx: Context, title: String, text: String): Notification.Builder {
        val open = PendingIntent.getActivity(ctx, 2, Intent(ctx, MainActivity::class.java), Compat.immutable())
        @Suppress("DEPRECATION")
        val nb = if (android.os.Build.VERSION.SDK_INT >= 26) Notification.Builder(ctx, CHANNEL) else Notification.Builder(ctx)
        return nb
            .setSmallIcon(R.drawable.ic_stat)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(Notification.BigTextStyle().bigText(text))
            .setContentIntent(open)
            .setAutoCancel(true)
    }

    fun lowData(ctx: Context, a: FxAccountInfo, percent: Int) {
        val used = ((a.limitBytes - a.remainingBytes) * 100.0 / a.limitBytes).toInt().coerceIn(0, 100)
        val n = builder(
            ctx, ctx.getString(R.string.fx_alert_low_title, FxUsage.shortName(a.email)),
            ctx.getString(R.string.fx_alert_low_text, used, FxUsage.gb(a.remainingBytes))
        ).build()
        runCatching { nm(ctx).notify(("low" + a.id).hashCode(), n) }
    }

    fun switched(ctx: Context, a: FxAccountInfo) {
        val left = if (a.unlimited) ctx.getString(R.string.fx_unlimited) else FxUsage.gb(a.remainingBytes)
        val n = builder(
            ctx, ctx.getString(R.string.fx_alert_switched_title),
            ctx.getString(R.string.fx_alert_switched_text, FxUsage.shortName(a.email), left)
        ).build()
        runCatching { nm(ctx).notify(SWITCH_ID, n) }
    }
}
