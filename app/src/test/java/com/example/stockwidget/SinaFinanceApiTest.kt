package com.example.stockwidget

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SinaFinanceApiTest {
    @Test fun codesAreNormalized() {
        assertEquals("hk00700", SinaFinanceApi.toSinaCode("700.HK"))
        assertEquals("hk00700", SinaFinanceApi.toSinaCode("0700.HK"))
        assertEquals("sh600519", SinaFinanceApi.toSinaCode("600519"))
        assertEquals("sz000001", SinaFinanceApi.toSinaCode("000001"))
        assertEquals("fx_susdcny", SinaFinanceApi.toSinaCode("USD/CNY"))
        assertEquals("gb_aapl", SinaFinanceApi.toSinaCode("AAPL"))
    }

    @Test fun batchMatchesSymbolsNotResponseOrder() {
        val body = """
            var hq_str_hk00700="TENCENT,腾讯控股,103,100,106,96,98,-2,-2,97";
            var hq_str_fx_susdcny="12:00:00,7.07,7.08,7.00";
            var hq_str_sh600519="贵州茅台,101,100,102";
        """.trimIndent()
        val quotes = SinaFinanceApi.parseQuotes(listOf("600519", "700.HK", "USD/CNY"), body)
        assertEquals(
            StockItem("腾讯控股", "700.HK", "98.0000", "-2.00%", QuoteTrend.DOWN),
            quotes["700.HK"]
        )
        assertEquals("+2.00%", quotes["600519"]?.change)
        assertEquals(QuoteTrend.UP, quotes["600519"]?.trend)
        assertEquals("+1.00%", quotes["USD/CNY"]?.change)
    }

    @Test fun flatQuoteUsesNeutralTrendAndNoPlusSign() {
        val body = """var hq_str_fx_susdcny="12:00:00,7.0700,7.08,7.0700";"""
        val quote = SinaFinanceApi.parseQuotes(listOf("USD/CNY"), body)["USD/CNY"]!!
        assertEquals("0.00%", quote.change)
        assertEquals(QuoteTrend.FLAT, quote.trend)
    }

    @Test fun rejectsMissingOrInvalidData() {
        val body = """var hq_str_sh600519="贵州茅台,1,0,10";var hq_str_hk00700="";"""
        assertTrue(SinaFinanceApi.parseQuotes(listOf("600519", "700.HK", "USD/CNY"), body).isEmpty())
    }

    @Test fun suggestionsUseNameAndStripExchangePrefixes() {
        val body = """var suggestvalue="00700,31,00700,00700,腾讯控股;sz000700,11,000700,sz000700,模塑科技;";"""
        assertEquals(
            listOf(
                SearchResult("700.HK", "腾讯控股", "港股"),
                SearchResult("000700", "模塑科技", "深A")
            ),
            SinaFinanceApi.parseSuggestions(body)
        )
    }

    @Test fun searchRequestsIncludeUsStocksAndNormalizeHongKongSuffix() {
        fun url(text: String) = SinaFinanceApi.searchUrl(MarketSearch.parse(text) as SearchQuery.Remote)
        assertTrue(url("AAPL").endsWith("type=11,12,31,41&key=AAPL"))
        assertTrue(url("苹果").endsWith("key=%E8%8B%B9%E6%9E%9C"))
        assertTrue(url("700.hk").endsWith("type=31&key=00700"))
        assertEquals(url("700.hk"), url("0700.HK"))
        assertTrue(url("usd").endsWith("type=11,12,31,41,71&key=USD"))
    }

    @Test fun mixedMarketSearchNormalizesAndDeduplicatesUsTickers() {
        val body = """var suggestvalue="苹果,41,aapl,aapl,苹果;AAPL,41,AAPL,gb_AAPL,苹果;英伟达,41,nvda,nvda,英伟达;安培龙,11,301413,sz301413,安培龙;";"""
        assertEquals(
            listOf(
                SearchResult("AAPL", "苹果", "美股"),
                SearchResult("NVDA", "英伟达", "美股"),
                SearchResult("301413", "安培龙", "深A")
            ),
            SinaFinanceApi.parseSuggestions(body)
        )
    }

    @Test fun exactTickerOrNameComesBeforeFuzzyMatches() {
        val body = """var suggestvalue="AAPLU,41,aaplu,aaplu,AAPLU;苹果,41,aapl,aapl,苹果;AAPX,41,aapx,aapx,苹果ETF;";"""
        for (query in listOf("aApL", "苹果")) {
            val result = SinaFinanceApi.searchOutcome(SearchQuery.Suggestions(query), body) as SearchOutcome.Success
            assertEquals(listOf("AAPL", "AAPLU", "AAPX"), result.results.map { it.symbol })
        }
    }

    @Test fun tickerPrefixesAreNotExchangesAndClassSharesRoundTrip() {
        assertEquals("gb_shop", SinaFinanceApi.toSinaCode("SHOP"))
        assertEquals("gb_sz", SinaFinanceApi.toSinaCode("SZ"))
        val body = """var suggestvalue="BRK.B,41,brk.b,brk.b,伯克希尔B;";"""
        val symbol = SinaFinanceApi.parseSuggestions(body).single().symbol
        assertEquals("BRK.B", symbol)
        assertEquals("gb_brk\$b", SinaFinanceApi.toSinaCode(symbol))
        val fields = MutableList(27) { "" }
        fields[0] = "伯克希尔B"
        fields[1] = "505"
        fields[26] = "500"
        val response = "var hq_str_gb_brk\$b=\"${fields.joinToString(",")}\";"
        val quote = SinaFinanceApi.parseQuotes(listOf(symbol), response)[symbol]
        assertEquals("505.0000", quote?.price)
        assertEquals("+1.00%", quote?.change)
    }

    @Test fun sameDigitsOnDifferentExchangesKeepDistinctQuoteCodes() {
        val body = """var suggestvalue="sh000001,11,000001,sh000001,上证指数;sz000001,11,000001,sz000001,平安银行;";"""
        val result = SinaFinanceApi.searchOutcome(SearchQuery.Suggestions("000001"), body) as SearchOutcome.Success
        assertEquals(listOf("平安银行", "上证指数"), result.results.map { it.name })
        assertEquals(listOf("sz000001", "sh000001"), result.results.map { SinaFinanceApi.toSinaCode(it.symbol) })
    }

    @Test fun malformedSuggestionsCannotBecomeQuoteRequests() {
        val body = """var suggestvalue="X,41,x,123,X;X,41,x,x&y,X;X,41,x,x/y,X;X,11,x,shop,X;X,31,x,xx,X;X,99,x,tsla,X;bad;";"""
        assertTrue(SinaFinanceApi.parseSuggestions(body).isEmpty())
    }

    @Test fun smallExchangeRatesDoNotRoundToZero() {
        val body = """var hq_str_fx_svndusd="17:40:50,0.0000383951,0.0000383951,0.0000383951";"""
        val quote = SinaFinanceApi.parseQuotes(listOf("VND/USD"), body).getValue("VND/USD")
        assertEquals("0.00003840", quote.price)
    }

    @Test fun currencyPairDetection() {
        val fx = StockItem("JPY/CNY", "JPY/CNY", "0.0414", "0.00%", QuoteTrend.FLAT)
        val stock = StockItem("AAPL", "AAPL", "213.4900", "+1.25%", QuoteTrend.UP)
        assertTrue(StockFormatting.isCurrencyPair(fx))
        assertEquals(false, StockFormatting.isCurrencyPair(stock))
    }
}
