package com.example.stockwidget

import java.util.Currency
import java.util.Locale

internal sealed interface SearchQuery {
    data class Local(val results: List<SearchResult>) : SearchQuery
    sealed interface Remote : SearchQuery
    data class Quote(val pair: SearchResult) : Remote
    data class Suggestions(val keyword: String, val currency: String? = null) : Remote
}

internal object MarketSearch {
    // ISO 货币及离岸人民币。不把新浪 type=71 中的贵金属、指数、暗盘当成货币对。
    private val names by lazy {
        Currency.getAvailableCurrencies().filter { it.defaultFractionDigits >= 0 }
            .associate { it.currencyCode to it.getDisplayName(Locale.SIMPLIFIED_CHINESE) } + mapOf(
                "CNH" to "离岸人民币", "CNY" to "人民币", "HKD" to "港币", "JPY" to "日元",
                "USD" to "美元", "GBP" to "英镑", "EUR" to "欧元"
            )
    }
    private val codes by lazy {
        names.entries.associate { it.value to it.key } + mapOf(
            "美金" to "USD", "港元" to "HKD", "日圆" to "JPY", "RMB" to "CNY",
            "在岸人民币" to "CNY", "澳币" to "AUD", "澳元" to "AUD", "瑞郎" to "CHF",
            "加元" to "CAD", "加币" to "CAD", "新币" to "SGD", "新加坡元" to "SGD",
            "纽元" to "NZD", "台币" to "TWD", "卢布" to "RUB", "韩元" to "KRW"
        )
    }
    private val common = listOf(
        "USDCNY", "HKDCNY", "JPYCNY", "EURCNY", "GBPCNY", "USDCNH", "EURUSD", "USDJPY",
        "GBPUSD", "USDHKD", "EURJPY", "AUDUSD", "USDCAD", "USDCHF", "NZDUSD"
    )
    // 仅为已验证双向报价的常用组合提供离线建议，不用倒数推算价格。
    private val known by lazy {
        (common + common.map { it.takeLast(3) + it.take(3) }).mapNotNull(::currencyPair)
    }
    private val whitespace = Regex("\\s+")
    private val separator = Regex("[/兑对换→-]")

    private fun currency(token: String): String? = if (token in names) token else codes[token]

    fun currencyPair(raw: String): SearchResult? {
        if (raw.length != 6) return null
        val base = raw.take(3).uppercase()
        val quote = raw.takeLast(3).uppercase()
        if (base == quote || base !in names || quote !in names) return null
        return SearchResult("$base/$quote", "${names[base]}/${names[quote]}", "外汇")
    }

    fun parse(text: String): SearchQuery {
        val input = StockFormatting.normalizeName(text, "")
        if (input.isEmpty()) return SearchQuery.Local(emptyList())
        val compact = input.uppercase().replace(whitespace, "")
        if (compact in listOf("外汇", "汇率", "外汇汇率")) {
            return SearchQuery.Local(known.take(common.size))
        }
        val key = compact.removeSuffix("汇率")
        currency(key)?.let { code ->
            // 单个币种可能也是股票代码（如 USD、HKD），仍需混合搜索。
            return SearchQuery.Suggestions(if (key == code) code else names.getValue(code), code)
        }
        val parts = key.split(separator, limit = 2)
        if (parts.size == 2) {
            val base = currency(parts[0])
            val quote = currency(parts[1])
            if (base != null && quote != null) return exactPair(base, quote)
            if ('/' in key || '兑' in key) return SearchQuery.Local(emptyList())
        } else if (key.length in 4..24) {
            // 连写代码及中文名均要求两端完整匹配，避免把“美元树”等股票名拆成外汇。
            for (split in 2..key.length - 2) {
                val base = currency(key.take(split)) ?: continue
                val quote = currency(key.drop(split)) ?: continue
                return exactPair(base, quote)
            }
        }
        return SearchQuery.Suggestions(input)
    }

    private fun exactPair(base: String, quote: String): SearchQuery {
        val pair = currencyPair(base + quote) ?: return SearchQuery.Local(emptyList())
        return if (pair in known) SearchQuery.Local(listOf(pair)) else SearchQuery.Quote(pair)
    }

    fun merge(query: SearchQuery.Suggestions, suggestions: List<SearchResult>?): SearchOutcome {
        val local = query.currency?.let { code ->
            known.filter { it.symbol.startsWith("$code/") || it.symbol.endsWith("/$code") }
        }.orEmpty()
        if (suggestions == null && local.isEmpty()) return SearchOutcome.NetworkError
        val key = SinaFinanceApi.toSinaCode(query.keyword)
        val related = suggestions.orEmpty().filter { item ->
            '/' !in item.symbol || item.symbol.take(3) == query.currency || item.symbol.takeLast(3) == query.currency
        }
        // 同名股票不能被几十条外汇淹没。相同优先级保持常用顺序或服务端相关性。
        val results = (local + related).distinctBy { SinaFinanceApi.toSinaCode(it.symbol) }
        val ranked = results.sortedBy { (symbol, name) ->
            when {
                SinaFinanceApi.toSinaCode(symbol) == key -> 0
                name.equals(query.keyword, ignoreCase = true) -> 1
                else -> 2
            }
        }
        return SearchOutcome.Success(ranked, partial = suggestions == null)
    }
}
