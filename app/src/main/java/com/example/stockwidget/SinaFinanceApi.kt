package com.example.stockwidget

import okhttp3.Call
import okhttp3.Callback
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.IOException
import java.math.BigDecimal
import java.math.MathContext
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
    data class Success(val results: List<SearchResult>, val partial: Boolean = false) : SearchOutcome
    data object NetworkError : SearchOutcome
}

internal object SinaFinanceApi {
    private val client = OkHttpClient.Builder().callTimeout(2500, TimeUnit.MILLISECONDS).build()
    private val charset = charset("GB18030")

    private val mainlandDigits = Regex("[0-9]{6}")
    private val mainlandCode = Regex("(?:sh|sz)[0-9]{6}", RegexOption.IGNORE_CASE)
    private val hongKongCode = Regex("[0-9]{1,5}\\.hk", RegexOption.IGNORE_CASE)
    private val usTicker = Regex("[a-z][a-z0-9]*(?:[.-][a-z0-9]+)?")

    private fun newCall(url: String): Call {
        val request = Request.Builder().url(url)
            .header("Referer", "https://finance.sina.com.cn")
            .header("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36")
            .build()
        return client.newCall(request)
    }

    private fun Response.readTextOrNull(): String? = try {
        use { if (isSuccessful) body?.bytes()?.toString(charset) else null }
    } catch (_: IOException) {
        null
    }

    fun toSinaCode(symbol: String): String = when {
        hongKongCode.matches(symbol) -> "hk" + symbol.dropLast(3).padStart(5, '0')
        '/' in symbol -> "fx_s" + symbol.replace("/", "").lowercase()
        mainlandCode.matches(symbol) -> symbol.lowercase()
        // 新浪搜索返回 brk.b，行情接口和响应变量名则使用 gb_brk$b。
        symbol.firstOrNull()?.isLetter() == true -> "gb_" + symbol.lowercase().replace('.', '$')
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
            val body = try {
                newCall("https://hq.sinajs.cn/list=$codes").execute().readTextOrNull()
            } catch (_: IOException) {
                null
            } ?: return@repeat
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
                price = if (code.startsWith("fx_s") && price < 0.01) {
                    // VND/USD 等反向报价按固定四位小数显示会变成 0.0000。
                    BigDecimal.valueOf(price).round(MathContext(4)).toPlainString()
                } else {
                    String.format(Locale.ROOT, "%.4f", price)
                },
                change = StockFormatting.changeText(percent),
                trend = StockFormatting.trendFor(percent)
            )
        }.toMap()
    }

    fun search(query: SearchQuery.Remote, onResult: (Call, SearchOutcome) -> Unit): Call {
        val call = newCall(searchUrl(query))
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                if (!call.isCanceled()) onResult(call, searchOutcome(query, null))
            }

            override fun onResponse(call: Call, response: Response) {
                val body = response.readTextOrNull()
                if (!call.isCanceled()) onResult(call, searchOutcome(query, body))
            }
        })
        return call
    }

    fun searchUrl(query: SearchQuery.Remote): String = when (query) {
        is SearchQuery.Quote -> "https://hq.sinajs.cn/list=${toSinaCode(query.pair.symbol)}"
        is SearchQuery.Suggestions -> {
            val hk = hongKongCode.matches(query.keyword)
            val types = when {
                hk -> "31"
                query.currency != null -> "11,12,31,41,71"
                else -> "11,12,31,41"
            }
            // 新浪不识别小组件中显示的 700.HK，需按五位港股代码查询。
            val key = if (hk) query.keyword.dropLast(3).padStart(5, '0') else query.keyword
            "https://suggest3.sinajs.cn/suggest/type=$types&key=${URLEncoder.encode(key, "UTF-8")}"
        }
    }

    fun searchOutcome(query: SearchQuery.Remote, body: String?): SearchOutcome = when (query) {
        is SearchQuery.Quote -> {
            // 未收录的组合直接验证指定方向的行情，不把任意两种货币拼成可添加的结果。
            val symbol = query.pair.symbol
            when {
                body == null -> SearchOutcome.NetworkError
                symbol in parseQuotes(listOf(symbol), body) -> SearchOutcome.Success(listOf(query.pair))
                else -> SearchOutcome.Success(emptyList())
            }
        }
        is SearchQuery.Suggestions -> MarketSearch.merge(query, body?.let(::parseSuggestions))
    }

    fun parseSuggestions(body: String): List<SearchResult> =
        body.substringAfter('"', "").substringBefore('"').split(';').mapNotNull { row ->
            val fields = row.split(',')
            if (fields.size < 4) return@mapNotNull null
            val raw = fields[3].trim().lowercase()
            val name = fields.getOrNull(4).orEmpty().trim().ifBlank { fields[0].trim() }
            when (fields[1]) {
                "11", "12" -> {
                    val code = if (mainlandDigits.matches(raw)) toSinaCode(raw) else raw
                    if (!mainlandCode.matches(code)) return@mapNotNull null
                    val digits = code.drop(2)
                    // 保留无法从数字还原的市场前缀，例如上证指数 sh000001 和平安银行 sz000001。
                    val symbol = if (toSinaCode(digits) == code) digits else code
                    val market = when {
                        code.startsWith("sh6") -> "沪A"
                        code.startsWith("sz0") || code.startsWith("sz30") -> "深A"
                        code.startsWith("sh") -> "沪市"
                        else -> "深市"
                    }
                    SearchResult(symbol, name, market)
                }
                "31" -> {
                    val digits = raw.removePrefix("hk")
                    if (!hongKongCode.matches("$digits.HK")) return@mapNotNull null
                    SearchResult(digits.trimStart('0').ifEmpty { "0" } + ".HK", name, "港股")
                }
                "41" -> {
                    val ticker = raw.removePrefix("gb_").replace('$', '.')
                    if (!usTicker.matches(ticker)) return@mapNotNull null
                    SearchResult(ticker.uppercase(), name, "美股")
                }
                "71" -> MarketSearch.currencyPair(raw)
                else -> null
            }
        }.distinctBy { toSinaCode(it.symbol) }
}
