package com.example.stockwidget

import android.content.Context
import android.content.res.Configuration
import androidx.core.content.edit
import org.json.JSONArray
import org.json.JSONException

internal class StockPreferences(context: Context) {
    private val prefs = context.getSharedPreferences("stock_prefs", Context.MODE_PRIVATE)

    /**
     * null 表示从未手动切换，继续跟随系统深浅色；true/false 表示用户最近一次手动选择。
     */
    var darkMode: Boolean?
        get() = if (prefs.contains(KEY_DARK_MODE)) prefs.getBoolean(KEY_DARK_MODE, false) else null
        set(value) = prefs.edit {
            if (value == null) remove(KEY_DARK_MODE) else putBoolean(KEY_DARK_MODE, value)
        }

    fun effectiveDarkMode(context: Context): Boolean =
        resolveDarkMode(darkMode, isSystemDark(context))

    var symbols: List<String>
        get() {
            val defaults = listOf("AAPL", "NVDA", "0700.HK")
            val json = prefs.getString("stock_symbols", null) ?: return defaults
            return try {
                val array = JSONArray(json)
                List(array.length().coerceAtMost(3)) { array.getString(it) }
            } catch (_: JSONException) {
                defaults
            }
        }
        set(value) = prefs.edit { putString("stock_symbols", JSONArray(value).toString()) }

    val cacheTime: String get() = prefs.getString("cache_time", null) ?: "--"

    fun cache(): Map<String, StockItem> = with(prefs) {
        List(getInt("cache_count", 0)) { index ->
            val prefix = "cache_${index}_"
            val direction = getString(prefix + "direction", null)
                ?.let { value -> QuoteTrend.entries.firstOrNull { it.name == value } }
                ?: if (getBoolean(prefix + "isUp", true)) QuoteTrend.UP else QuoteTrend.DOWN
            StockItem(
                getString(prefix + "name", null).orEmpty(),
                getString(prefix + "symbol", null).orEmpty(),
                getString(prefix + "price", null) ?: "--",
                getString(prefix + "change", null) ?: "--",
                direction
            )
        }.associateBy { it.symbol }
    }

    fun saveCache(stocks: List<StockItem>, time: String) = prefs.edit {
        putInt("cache_count", stocks.size)
        putString("cache_time", time)
        stocks.forEachIndexed { index, stock ->
            val prefix = "cache_${index}_"
            putString(prefix + "name", stock.name)
            putString(prefix + "symbol", stock.symbol)
            putString(prefix + "price", stock.price)
            putString(prefix + "change", stock.change)
            putString(prefix + "direction", stock.trend.name)
            putBoolean(prefix + "isUp", stock.trend != QuoteTrend.DOWN)
        }
    }

    companion object {
        private const val KEY_DARK_MODE = "dark_mode"

        fun resolveDarkMode(preference: Boolean?, systemDark: Boolean): Boolean = preference ?: systemDark

        fun isSystemDark(context: Context): Boolean =
            context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK ==
                Configuration.UI_MODE_NIGHT_YES
    }
}
