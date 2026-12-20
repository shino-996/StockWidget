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

    @Test fun exchangeRateAliases() {
        assertEquals(5, SinaFinanceApi.exchangeRates("汇率").size)
        assertEquals("JPY/CNY", SinaFinanceApi.exchangeRates("日圆").single().symbol)
    }

    @Test fun currencyPairDetection() {
        val fx = StockItem("JPY/CNY", "JPY/CNY", "0.0414", "0.00%", QuoteTrend.FLAT)
        val stock = StockItem("AAPL", "AAPL", "213.4900", "+1.25%", QuoteTrend.UP)
        assertTrue(StockFormatting.isCurrencyPair(fx))
        assertEquals(false, StockFormatting.isCurrencyPair(stock))
    }
}
