package com.example.stockwidget

import java.text.DateFormat
import java.text.SimpleDateFormat
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException
import java.util.Date
import java.util.Locale
import kotlin.math.abs

enum class QuoteTrend { UP, DOWN, FLAT }

internal object StockFormatting {
    private const val FLAT_THRESHOLD = 0.005
    private val cacheFormatter = DateTimeFormatter.ofPattern("yyyy/MM/dd HH:mm:ss")
    private val dateFormatter = DateTimeFormatter.ofPattern("MM/dd")

    fun trendFor(percent: Double): QuoteTrend = when {
        abs(percent) < FLAT_THRESHOLD -> QuoteTrend.FLAT
        percent > 0 -> QuoteTrend.UP
        else -> QuoteTrend.DOWN
    }

    fun changeText(percent: Double): String = when (trendFor(percent)) {
        QuoteTrend.FLAT -> "0.00%"
        QuoteTrend.UP, QuoteTrend.DOWN -> String.format(Locale.ROOT, "%+.2f%%", percent)
    }

    /**
     * 行情接口会返回全角连字符/字母（例如“美团－ＷＲ”）。统一为半角，
     * 可以在不牺牲价格四位小数的前提下完整显示名称。
     */
    fun normalizeName(raw: String, fallback: String): String {
        val normalized = buildString(raw.length) {
            raw.forEach { c ->
                when {
                    c in '\uFF01'..'\uFF5E' -> append((c.code - 0xFEE0).toChar())
                    c == '\u3000' -> append(' ')
                    c in '\u2010'..'\u2015' || c == '\u2212' -> append('-')
                    else -> append(c)
                }
            }
        }.trim().replace(Regex("\\s+"), " ")
        return normalized.ifBlank { fallback }
    }

    fun nameTextSizeSp(displayName: String): Float = when {
        visualWidth(displayName) <= 5.2 -> 12f
        visualWidth(displayName) <= 6.6 -> 11f
        visualWidth(displayName) <= 8.2 -> 10.5f
        else -> 10f
    }

    fun priceTextSizeSp(price: String): Float = when {
        price.length <= 7 -> 12f
        price.length == 8 -> 11f
        else -> 10f
    }

    fun systemTimeFormatter(is24Hour: Boolean): DateFormat =
        if (is24Hour) {
            SimpleDateFormat("HH:mm", Locale.getDefault())
        } else {
            // 显式使用英文区域，保证 12 小时制显示 AM/PM 而不是本地化的上午/下午。
            SimpleDateFormat("h:mm a", Locale.US)
        }

    fun updatedLabel(now: LocalDateTime, timeFormatter: DateFormat): String =
        timeFormatter.format(Date.from(now.atZone(ZoneId.systemDefault()).toInstant()))

    fun cacheTimeLabel(
        cacheTime: String,
        now: LocalDateTime,
        timeFormatter: DateFormat
    ): String {
        val parsed = try {
            LocalDateTime.parse(cacheTime, cacheFormatter)
        } catch (_: DateTimeParseException) {
            return cacheTime
        }
        val time = updatedLabel(parsed, timeFormatter)
        return if (parsed.toLocalDate() == now.toLocalDate()) {
            time
        } else {
            "${dateFormatter.format(parsed)} $time"
        }
    }

    fun isCurrencyPair(item: StockItem): Boolean = item.symbol.contains('/')
        && normalizeName(item.name, item.symbol).equals(item.symbol, ignoreCase = true)

    private fun visualWidth(text: String): Double = text.sumOf { c ->
        when {
            c.code in 0x2E80..0x9FFF || c.code in 0xF900..0xFAFF || c.code in 0xFF00..0xFFEF -> 1.0
            c == ' ' -> 0.35
            else -> 0.58
        }
    }
}
