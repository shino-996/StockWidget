package com.example.stockwidget

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MarketSearchTest {
    private fun local(text: String) = (MarketSearch.parse(text) as SearchQuery.Local).results
    private fun remote(text: String, body: String?) =
        SinaFinanceApi.searchOutcome(MarketSearch.parse(text) as SearchQuery.Remote, body)

    @Test fun commonPairsAndAliasesWorkOffline() {
        val common = local("汇率")
        assertEquals(common, local("外汇"))
        assertEquals(common.size, common.distinctBy { it.symbol }.size)
        assertTrue(common.map { it.symbol }.containsAll(listOf("JPY/CNY", "EUR/USD", "USD/JPY")))
        assertEquals(SearchResult("USD/CNY", "美元/人民币", "外汇"), local("usd/cny").single())
        for (input in listOf("USDJPY", " usd / jpy ", "ＵＳＤ／ＪＰＹ", "USD-JPY", "美元兑日元", "美金日圆", "USD兑日元汇率")) {
            assertEquals(input, "USD/JPY", local(input).single().symbol)
        }
        assertEquals("JPY/USD", local("日元兑美元").single().symbol)
        assertEquals("CNY/USD", local("人民币美元").single().symbol)
        assertEquals("USD/CNH", local("美元兑离岸人民币").single().symbol)
    }

    @Test fun singleCurrencyIncludesBothDirectionsAndOfflineFeedback() {
        for (input in listOf("日圆", "JPY", "日元汇率")) {
            val result = remote(input, null) as SearchOutcome.Success
            assertTrue(result.partial)
            val symbols = result.results.map { it.symbol }
            assertTrue(symbols.containsAll(listOf("JPY/CNY", "USD/JPY", "JPY/USD")))
            assertTrue(symbols.all { "JPY" in it })
        }
        assertEquals(SearchOutcome.NetworkError, remote("AAPL", null))
    }

    @Test fun exactStockWinsAndDuplicateOrUnrelatedCurrencyPairsAreRemoved() {
        val body = """var suggestvalue="波司登,31,03998,03998,波司登;USD,41,usd,usd,ProShares;美元日元,71,usdjpy,usdjpy,美元日元;美元泰铢,71,usdthb,usdthb,美元泰铢;欧元日元,71,eurjpy,eurjpy,欧元日元;";"""
        val result = remote("USD", body) as SearchOutcome.Success
        assertFalse(result.partial)
        val symbols = result.results.map { it.symbol }
        assertEquals("USD", symbols.first())
        assertEquals(1, symbols.count { it == "USD/JPY" })
        assertTrue("USD/THB" in symbols && "3998.HK" in symbols)
        assertFalse("EUR/JPY" in symbols)
    }

    @Test fun stockNamesAndCodesAreNotParsedBySubstring() {
        for (text in listOf("美元树", "USDP", "AAPL", "BRK.B", "腾讯控股", "000001", "0700.HK", "美团-W")) {
            assertEquals(SearchQuery.Suggestions(text), MarketSearch.parse(text))
        }
        val body = """var suggestvalue="AMD,41,amd,amd,超威半导体;亚美尼亚德拉姆美元,71,amdusd,amdusd,亚美尼亚德拉姆美元;";"""
        assertEquals("AMD", (remote("AMD", body) as SearchOutcome.Success).results.first().symbol)
    }

    @Test fun ignoreNonCurrencyProductsAndInvalidPairs() {
        val body = """var suggestvalue="美元指数,71,diniw,diniw,美元指数;银美元,71,xagusd,xagusd,银美元;日元暗盘,71,hsusdjpy,hsusdjpy,日元暗盘;X,71,x,usdusd,X;X,71,x,btceth,X;";"""
        assertTrue(SinaFinanceApi.parseSuggestions(body).isEmpty())
        for (text in listOf("", "USD/USD", "人民币兑人民币", "usd/xyz", "USD/JPY/GBP")) {
            assertTrue(local(text).isEmpty())
        }
    }

    @Test fun uncommonPairRequiresAQuoteInTheRequestedDirection() {
        val query = MarketSearch.parse("澳元兑日元") as SearchQuery.Quote
        assertEquals(query, MarketSearch.parse("audjpy"))
        assertTrue(SinaFinanceApi.searchUrl(query).endsWith("list=fx_saudjpy"))
        val body = """var hq_str_fx_saudjpy="12:00:00,104.5,104.7,104.0";"""
        val result = SinaFinanceApi.searchOutcome(query, body) as SearchOutcome.Success
        assertEquals("AUD/JPY", result.results.single().symbol)
        assertEquals(SearchOutcome.Success(emptyList()), remote("JPY/AUD", body))
        assertEquals(SearchOutcome.Success(emptyList()), remote("AUD/JPY", "var hq_str_fx_saudjpy=\"\";"))
        assertEquals(SearchOutcome.NetworkError, remote("AUD/JPY", null))
    }
}
