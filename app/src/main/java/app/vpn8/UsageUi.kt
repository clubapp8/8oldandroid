package app.vpn8

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.text.SimpleDateFormat
import java.util.Locale

/**
 * Daily data use as light bars drawn on a plain Canvas (no chart library). One account or all of them,
 * the last 7 or 30 days. The timeline always runs left to right, also in Persian.
 */
@Composable
fun FxUsageCard(accounts: List<FxAccountInfo>) {
    val ctx = LocalContext.current
    val c = MaterialTheme.colorScheme
    val accent = LocalExtra.current.a
    var picked by rememberSaveable { mutableStateOf<String?>(null) } // null = all accounts
    var range by rememberSaveable { mutableIntStateOf(7) }
    val id = picked?.takeIf { p -> accounts.any { it.id == p } }
    val days = remember(id, range, accounts) { FxUsage.daily(ctx, id, range) }
    val peak = days.maxOfOrNull { it.bytes } ?: 0L
    val total = days.sumOf { it.bytes }
    val locale = remember { ctx.resources.configuration.locales[0] ?: Locale.getDefault() }

    AppCard {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(stringResource(R.string.fx_usage_title), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, color = c.primary)

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(selected = range == 7, onClick = { range = 7 }, label = { Text(stringResource(R.string.fx_usage_7)) })
                FilterChip(selected = range == 30, onClick = { range = 30 }, label = { Text(stringResource(R.string.fx_usage_30)) })
            }
            if (accounts.size > 1) {
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(selected = id == null, onClick = { picked = null }, label = { Text(stringResource(R.string.fx_usage_all)) })
                    accounts.forEach { a ->
                        FilterChip(selected = id == a.id, onClick = { picked = a.id }, label = { Text(FxUsage.shortName(a.email)) })
                    }
                }
            }

            if (peak <= 0L) {
                Hint(stringResource(R.string.fx_usage_empty))
            } else {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(stringResource(R.string.fx_usage_total, FxUsage.size(total)), Modifier.weight(1f), style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                    Text(stringResource(R.string.fx_usage_today, FxUsage.size(days.last().bytes)), Modifier.weight(1f), style = MaterialTheme.typography.labelMedium, color = c.onSurfaceVariant)
                    Text(stringResource(R.string.fx_usage_peak, FxUsage.size(peak)), Modifier.weight(1f), style = MaterialTheme.typography.labelMedium, color = c.onSurfaceVariant)
                }
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                    Column(Modifier.fillMaxWidth()) {
                        Canvas(Modifier.fillMaxWidth().height(120.dp)) {
                            val n = days.size
                            val stride = size.width / n
                            val gap = if (n <= 7) 10.dp.toPx() else 3.dp.toPx()
                            val bw = stride - gap
                            val stub = 3.dp.toPx()
                            val radius = minOf(bw / 2f, 6.dp.toPx())
                            days.forEachIndexed { i, d ->
                                val h = if (d.bytes <= 0L) stub else d.bytes.toFloat() / peak * (size.height - stub) + stub
                                drawRoundRect(
                                    color = when {
                                        d.bytes <= 0L -> c.outlineVariant
                                        i == n - 1 -> accent
                                        else -> c.primary
                                    },
                                    topLeft = Offset(i * stride + gap / 2f, size.height - h),
                                    size = Size(bw, h),
                                    cornerRadius = CornerRadius(radius, radius),
                                )
                            }
                        }
                        Row(Modifier.fillMaxWidth().padding(top = 4.dp)) {
                            days.forEachIndexed { i, d ->
                                Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                                    if (range <= 7 || i in setOf(0, 7, 14, 21, 29)) {
                                        Text(
                                            dayLabel(d.key, range <= 7, locale), style = MaterialTheme.typography.labelSmall,
                                            color = c.onSurfaceVariant, maxLines = 1, softWrap = false,
                                            modifier = Modifier.wrapContentWidth(unbounded = true),
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                // Per account (all accounts view) and day by day, as plain numbers under the bars.
                if (id == null && accounts.size > 1) {
                    Text(stringResource(R.string.fx_usage_by_account), style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold, color = c.primary)
                    accounts.forEach { a ->
                        UsageLine(FxUsage.shortName(a.email), FxUsage.size(FxUsage.daily(ctx, a.id, range).sumOf { it.bytes }))
                    }
                }
                val rows = days.asReversed().filter { it.bytes > 0L }.take(7)
                if (rows.isNotEmpty()) {
                    Text(stringResource(R.string.fx_usage_by_day), style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold, color = c.primary)
                    rows.forEach { d -> UsageLine(dayName(d.key, locale), FxUsage.size(d.bytes)) }
                }
            }
            Hint(stringResource(R.string.fx_usage_note))
        }
    }
}

@Composable
private fun UsageLine(label: String, value: String) {
    val c = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label, style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant)
        Text(value, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold)
    }
}

private fun dayName(key: String, locale: Locale): String {
    val date = runCatching { SimpleDateFormat("yyyyMMdd", Locale.US).parse(key) }.getOrNull() ?: return key
    return SimpleDateFormat("EEE d MMM", locale).format(date)
}

private fun dayLabel(key: String, weekday: Boolean, locale: Locale): String {
    val date = runCatching { SimpleDateFormat("yyyyMMdd", Locale.US).parse(key) }.getOrNull() ?: return ""
    return if (weekday) SimpleDateFormat("EEEEE", locale).format(date) else SimpleDateFormat("d", Locale.US).format(date)
}

/** Switch and slider for the low-data alert (the notification when an account passes this share of its data). */
@Composable
fun FxAlertCard() {
    val c = MaterialTheme.colorScheme
    val st by SettingsStore.flow.collectAsStateWithLifecycle()
    var value by remember { mutableFloatStateOf(st.fxAlertPercent.toFloat().coerceIn(50f, 100f)) }
    AppCard {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(R.string.fx_alert_title), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, color = c.primary)
            SwitchRow(stringResource(R.string.fx_alert_switch), st.fxAlertPercent > 0) { on ->
                SettingsStore.update { it.copy(fxAlertPercent = if (on) value.toInt() else 0) }
            }
            if (st.fxAlertPercent > 0) {
                Text(stringResource(R.string.fx_alert_value, value.toInt()), fontWeight = FontWeight.SemiBold)
                Slider(
                    value = value, onValueChange = { value = it },
                    valueRange = 50f..100f, steps = 9,
                    onValueChangeFinished = { SettingsStore.update { it.copy(fxAlertPercent = value.toInt()) } },
                )
                Hint(stringResource(R.string.fx_alert_note))
            }
        }
    }
}
