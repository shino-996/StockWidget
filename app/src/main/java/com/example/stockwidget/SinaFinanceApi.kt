package com.example.stockwidget

import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.net.URLEncoder
import java.util.Locale
import java.util.concurrent.TimeUnit

internal data class SearchResult(val symbol: String, val name: String, val exchange: String = "")
internal data class StockItem(
    val name: String,
    val symbol: String,
    val price: String,
    val change: String,
    val trend: QuoteTrend
)

internal sealed interface SearchOutcome {
    data class Success(val results: List<SearchResult>) : SearchOutcome
    data object NetworkError : SearchOutcome
}

internal object SinaFinanceApi {
    private val client = OkHttpClient.Builder().callTimeout(2500, TimeUnit.MILLISECONDS).build()
    private val charset = charset("GB18030")

    private fun request(url: String): String? {
        val request = Request.Builder().url(url)
            .header("Referer", "https://finance.sina.com.cn")
            .header("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36")
            .build()
        return try {
            client.newCall(request).execute().use { response ->
                if (response.isSuccessful) response.body?.bytes()?.toString(charset) else null
            }
        } catch (_: IOException) {
            null
        }
    }

    fun toSinaCode(symbol: String): String = when {
        symbol.endsWith(".HK", true) -> "hk" + symbol.dropLast(3).padStart(5, '0')
        '/' in symbol -> "fx_s" + symbol.replace("/", "").lowercase()
        symbol.startsWith("sh", true) || symbol.startsWith("sz", true) -> symbol.lowercase()
        symbol.firstOrNull()?.isLetter() == true -> "gb_" + symbol.lowercase()
        symbol.startsWith('6') -> "sh$symbol"
        else -> "sz$symbol"
    }

    // Query all three rows together to keep the receiver's work within its time budget.
    fun fetchStocks(symbols: List<String>): Map<String, StockItem> {
        val result = mutableMapOf<String, StockItem>()
        repeat(3) { attempt ->
            val pending = symbols.filterNot(result::containsKey)
            if (pending.isEmpty() || Thread.currentThread().isInterrupted) return result
            if (attempt > 0) Thread.sleep(500)
            val codes = pending.joinToString(",", transform = ::toSinaCode)
            val body = request("https://hq.sinajs.cn/list=$codes") ?: return@repeat
            result.putAll(parseQuotes(pending, body))
        }
        return result
    }

    fun parseQuotes(symbols: List<String>, body: String): Map<String, StockItem> {
        val quotes = body.split(';').associate { line ->
            line.substringAfter("hq_str_").substringBefore('=').trim() to
                line.substringAfter('"', "").substringBefore('"').split(',')
        }
        return symbols.mapNotNull { symbol ->
            val code = toSinaCode(symbol)
            val fields = quotes[code] ?: return@mapNotNull null
            val (name, priceIndex, closeIndex) = when {
                code.startsWith("hk") -> Triple(fields.getOrNull(1).orEmpty().ifBlank { fields[0] }, 6, 3)
                code.startsWith("fx_s") -> Triple(symbol.uppercase(), 1, 3)
                code.startsWith("gb_") -> Triple(fields[0], 1, 26)
                else -> Triple(fields[0], 3, 2)
            }
            val price = fields.getOrNull(priceIndex)?.toDoubleOrNull() ?: return@mapNotNull null
            val close = fields.getOrNull(closeIndex)?.toDoubleOrNull() ?: return@mapNotNull null
            if (!price.isFinite() || !close.isFinite() || close <= 0 || price <= 0) return@mapNotNull null
            val percent = (price - close) / close * 100
            symbol to StockItem(
                name = name.ifBlank { symbol },
                symbol = symbol,
                price = String.format(Locale.ROOT, "%.4f", price),
                change = StockFormatting.changeText(percent),
                trend = StockFormatting.trendFor(percent)
            )
        }.toMap()
    }

    fun searchStocks(query: String): SearchOutcome {
        val key = URLEncoder.encode(query, "UTF-8")
        val body = request("https://suggest3.sinajs.cn/suggest/type=11,12,31&key=$key")
            ?: return SearchOutcome.NetworkError
        return SearchOutcome.Success(parseSuggestions(body) + exchangeRates(query))
    }

    fun parseSuggestions(body: String): List<SearchResult> =
        body.substringAfter('"', "").substringBefore('"').split(';').mapNotNull { row ->
            val fields = row.split(',')
            if (fields.size < 4) return@mapNotNull null
            val raw = fields[3].lowercase()
            val code = raw.removePrefix("sh").removePrefix("sz").removePrefix("hk")
            if (code.isBlank() || !code.all(Char::isDigit)) return@mapNotNull null
            val name = fields.getOrNull(4).orEmpty().ifBlank { fields[0] }
            when (fields[1]) {
                "11", "12" -> SearchResult(code, name, if (toSinaCode(code).startsWith("sh")) "沪A" else "深A")
                "31" -> SearchResult(code.trimStart('0').ifEmpty { "0" } + ".HK", name, "港股")
                else -> null
            }
        }.distinctBy { it.symbol }

    private val currencies = mapOf(
        "HKD" to listOf("港币", "港元"), "JPY" to listOf("日元", "日圆"),
        "USD" to listOf("美元", "美金"), "EUR" to listOf("欧元"), "GBP" to listOf("英镑")
    )

    fun exchangeRates(query: String): List<SearchResult> {
        val all = listOf("汇率", "外汇", "cny", "人民币").any { query.contains(it, true) }
        return currencies.mapNotNull { (code, names) ->
            if (all || query.contains(code, true) || names.any(query::contains)) {
                SearchResult("$code/CNY", "${names.first()}/人民币", "外汇")
            } else null
        }
    }
}
