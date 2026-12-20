package com.example.stockwidget

import android.app.AlarmManager
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.SystemClock
import android.text.format.DateFormat
import android.util.TypedValue
import android.view.View
import android.widget.RemoteViews
import androidx.core.content.ContextCompat
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.concurrent.Executors

class MyWidget : AppWidgetProvider() {
    companion object {
        private const val REFRESH = "ACTION_REFRESH_WIDGET"
        private const val MANUAL_REFRESH = "ACTION_MANUAL_REFRESH_WIDGET"
        private const val INTERVAL = AlarmManager.INTERVAL_HALF_HOUR
        private const val MANUAL_REFRESH_DEBOUNCE_MS = 800L

        private val names = intArrayOf(R.id.name1, R.id.name2, R.id.name3)
        private val codes = intArrayOf(R.id.symbol1, R.id.symbol2, R.id.symbol3)
        private val prices = intArrayOf(R.id.price1, R.id.price2, R.id.price3)
        private val changes = intArrayOf(R.id.change1, R.id.change2, R.id.change3)
        private val rows = intArrayOf(R.id.row1, R.id.row2, R.id.row3)
        private val dividers = intArrayOf(R.id.divider1, R.id.divider2)
        private val cacheTimeFormat = DateTimeFormatter.ofPattern("yyyy/MM/dd HH:mm:ss")
        private val refreshExecutor = Executors.newSingleThreadExecutor { runnable ->
            Thread(runnable, "widget-quotes").apply { isDaemon = true }
        }
        @Volatile private var lastManualRefresh = 0L

        private fun refreshIntent(context: Context, action: String = REFRESH) =
            Intent(context, MyWidget::class.java).setAction(action)

        private fun pending(context: Context, id: Int, action: String = REFRESH) =
            PendingIntent.getBroadcast(
                context,
                id,
                refreshIntent(context, action),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            )

        private fun openAppPendingIntent(context: Context): PendingIntent {
            val intent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            }
            return PendingIntent.getActivity(
                context,
                2,
                intent,
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            )
        }

        fun refresh(context: Context) = context.sendBroadcast(refreshIntent(context))

        private fun alarmPendingIntent(context: Context): PendingIntent = pending(context, 0)

        private fun scheduleAlarm(context: Context) {
            val alarmManager = context.getSystemService(AlarmManager::class.java)
            val pendingIntent = alarmPendingIntent(context)
            alarmManager.cancel(pendingIntent)
            // 使用可在 Doze 中触发的唤醒型非精确闹钟，每次触发后重新安排下一次。
            alarmManager.setAndAllowWhileIdle(
                AlarmManager.ELAPSED_REALTIME_WAKEUP,
                SystemClock.elapsedRealtime() + INTERVAL,
                pendingIntent
            )
        }

        /**
         * 确保当前仍有桌面小组件时存在下一次刷新调度。
         * 覆盖安装、重启或重新打开 App 后都会恢复被系统清除的闹钟。
         */
        fun ensureScheduled(context: Context) {
            val ids = AppWidgetManager.getInstance(context)
                .getAppWidgetIds(ComponentName(context, MyWidget::class.java))
            if (ids.isEmpty()) {
                context.getSystemService(AlarmManager::class.java).cancel(alarmPendingIntent(context))
            } else {
                scheduleAlarm(context)
            }
        }
    }

    private data class WidgetPalette(
        val primary: Int,
        val secondary: Int,
        val divider: Int,
        val quoteUp: Int,
        val quoteDown: Int,
        val quoteFlat: Int,
        val backgroundRes: Int,
        val refreshIconRes: Int
    )

    override fun onEnabled(context: Context) {
        scheduleAlarm(context)
    }

    override fun onDisabled(context: Context) {
        context.getSystemService(AlarmManager::class.java).cancel(alarmPendingIntent(context))
    }

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == Intent.ACTION_BOOT_COMPLETED ||
            intent.action == Intent.ACTION_MY_PACKAGE_REPLACED
        ) {
            val manager = AppWidgetManager.getInstance(context)
            val ids = manager.getAppWidgetIds(ComponentName(context, MyWidget::class.java))
            if (ids.isNotEmpty()) {
                scheduleAlarm(context)
                onUpdate(context, manager, ids)
            }
            return
        }
        when (intent.action) {
            MANUAL_REFRESH -> {
                val now = SystemClock.elapsedRealtime()
                if (now - lastManualRefresh in 0 until MANUAL_REFRESH_DEBOUNCE_MS) return
                lastManualRefresh = now
            }
            REFRESH -> Unit
            else -> {
                super.onReceive(context, intent)
                return
            }
        }
        val manager = AppWidgetManager.getInstance(context)
        onUpdate(context, manager, manager.getAppWidgetIds(ComponentName(context, MyWidget::class.java)))
    }

    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        if (ids.isEmpty()) return
        // 无论是首次添加、系统更新还是手动刷新，都保证下一次周期刷新已安排。
        scheduleAlarm(context)
        val result = goAsync()
        val appContext = context.applicationContext
        refreshExecutor.execute {
            try {
                updateWidgets(appContext, manager, ids)
            } finally {
                result.finish()
            }
        }
    }

    private fun updateWidgets(context: Context, manager: AppWidgetManager, ids: IntArray) {
        val prefs = StockPreferences(context)
        val symbols = prefs.symbols
        val dark = prefs.effectiveDarkMode(context)
        if (symbols.isEmpty()) {
            manager.updateAppWidget(
                ids,
                buildViews(context, emptyList(), context.getString(R.string.app_name), dark)
            )
            return
        }

        val cache = prefs.cache()
        val cachedStocks = symbols.map { cache[it] ?: placeholder(it) }
        // 立即给出刷新反馈；最终结果在同一串行线程中随后覆盖。
        manager.updateAppWidget(
            ids,
            buildViews(context, cachedStocks, context.getString(R.string.widget_updating), dark)
        )

        val fresh = SinaFinanceApi.fetchStocks(symbols)
        if (prefs.symbols != symbols) return

        val now = LocalDateTime.now()
        val displayTimeFormat = StockFormatting.systemTimeFormatter(DateFormat.is24HourFormat(context))
        val stocks = symbols.map { fresh[it] ?: cache[it] ?: placeholder(it) }
        val status = when {
            fresh.size == symbols.size -> {
                val stamp = now.format(cacheTimeFormat)
                prefs.saveCache(stocks, stamp)
                context.getString(
                    R.string.widget_updated,
                    StockFormatting.updatedLabel(now, displayTimeFormat)
                )
            }
            fresh.isEmpty() && cache.isEmpty() -> context.getString(R.string.widget_update_failed)
            fresh.isEmpty() -> context.getString(
                R.string.widget_cache,
                StockFormatting.cacheTimeLabel(prefs.cacheTime, now, displayTimeFormat)
            )
            else -> context.getString(R.string.widget_partial)
        }
        manager.updateAppWidget(ids, buildViews(context, stocks, status, dark))
    }

    private fun placeholder(symbol: String) = StockItem(
        name = symbol,
        symbol = symbol,
        price = "--",
        change = "--",
        trend = QuoteTrend.FLAT
    )

    private fun palette(context: Context, dark: Boolean): WidgetPalette = if (dark) {
        WidgetPalette(
            primary = ContextCompat.getColor(context, R.color.widget_text_primary_dark),
            secondary = ContextCompat.getColor(context, R.color.widget_text_secondary_dark),
            divider = ContextCompat.getColor(context, R.color.widget_divider_dark),
            quoteUp = ContextCompat.getColor(context, R.color.quote_up_dark),
            quoteDown = ContextCompat.getColor(context, R.color.quote_down_dark),
            quoteFlat = ContextCompat.getColor(context, R.color.quote_flat_dark),
            backgroundRes = R.drawable.widget_bg,
            refreshIconRes = R.drawable.ic_refresh_dark
        )
    } else {
        WidgetPalette(
            primary = ContextCompat.getColor(context, R.color.widget_text_primary_light),
            secondary = ContextCompat.getColor(context, R.color.widget_text_secondary_light),
            divider = ContextCompat.getColor(context, R.color.widget_divider_light),
            quoteUp = ContextCompat.getColor(context, R.color.quote_up_light),
            quoteDown = ContextCompat.getColor(context, R.color.quote_down_light),
            quoteFlat = ContextCompat.getColor(context, R.color.quote_flat_light),
            backgroundRes = R.drawable.widget_bg_light,
            refreshIconRes = R.drawable.ic_refresh_light
        )
    }

    private fun buildViews(
        context: Context,
        stocks: List<StockItem>,
        status: String,
        dark: Boolean
    ) = RemoteViews(context.packageName, R.layout.widget_layout).apply {
        val colors = palette(context, dark)
        val count = stocks.size.coerceAtMost(3)

        setInt(R.id.widget_root, "setBackgroundResource", colors.backgroundRes)
        setTextViewText(R.id.tv_refresh_time, status)
        setTextColor(R.id.tv_refresh_time, colors.secondary)
        setOnClickPendingIntent(R.id.widget_root, openAppPendingIntent(context))
        for (divider in dividers) {
            setInt(divider, "setBackgroundColor", colors.divider)
        }

        if (count == 0) {
            setViewVisibility(R.id.btn_refresh, View.GONE)
            setViewVisibility(R.id.tv_widget_empty, View.VISIBLE)
            setTextViewText(R.id.tv_widget_empty, context.getString(R.string.widget_empty))
            setTextColor(R.id.tv_widget_empty, colors.secondary)
            rows.forEach { setViewVisibility(it, View.GONE) }
            dividers.forEach { setViewVisibility(it, View.GONE) }
            return@apply
        }

        setViewVisibility(R.id.btn_refresh, View.VISIBLE)
        setImageViewResource(R.id.btn_refresh, colors.refreshIconRes)
        setOnClickPendingIntent(R.id.btn_refresh, pending(context, 1, MANUAL_REFRESH))
        setViewVisibility(R.id.tv_widget_empty, View.GONE)

        for (i in 0 until 3) {
            val item = stocks.getOrNull(i)
            if (item == null) {
                setViewVisibility(rows[i], View.GONE)
                continue
            }
            setViewVisibility(rows[i], View.VISIBLE)
            val displayName = StockFormatting.normalizeName(item.name, item.symbol)
            val secondary = if (StockFormatting.isCurrencyPair(item)) {
                context.getString(R.string.exchange_label)
            } else {
                item.symbol
            }
            val price = item.price.ifBlank { "--" }
            val change = item.change.ifBlank { "--" }

            setTextViewText(names[i], displayName)
            setTextViewText(codes[i], secondary)
            setTextViewText(prices[i], price)
            setTextViewText(changes[i], change)
            setTextViewTextSize(
                names[i],
                TypedValue.COMPLEX_UNIT_SP,
                StockFormatting.nameTextSizeSp(displayName)
            )
            setTextViewTextSize(
                prices[i],
                TypedValue.COMPLEX_UNIT_SP,
                StockFormatting.priceTextSizeSp(price)
            )
            setTextColor(names[i], colors.primary)
            setTextColor(codes[i], colors.secondary)
            setTextColor(prices[i], colors.primary)
            setTextColor(
                changes[i],
                when (item.trend) {
                    QuoteTrend.UP -> colors.quoteUp
                    QuoteTrend.DOWN -> colors.quoteDown
                    QuoteTrend.FLAT -> colors.quoteFlat
                }
            )
        }
        for (i in dividers.indices) {
            setViewVisibility(dividers[i], if (count > i + 1) View.VISIBLE else View.GONE)
        }
    }
}
