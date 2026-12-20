package com.example.stockwidget

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.text.SimpleDateFormat
import java.time.LocalDateTime
import java.util.Locale

class StockFormattingTest {
    @Test fun fullWidthNameIsNormalizedForCompactWidget() {
        assertEquals("美团-WR", StockFormatting.normalizeName("美团－ＷＲ", "83690.HK"))
        assertEquals("美团-WR", StockFormatting.normalizeName("　美团－ＷＲ　", "83690.HK"))
        assertEquals("AAPL", StockFormatting.normalizeName("", "AAPL"))
    }

    @Test fun longNamesUseSmallerFontWithoutShrinkingShortNames() {
        assertEquals(12f, StockFormatting.nameTextSizeSp("美团-WR"))
        assertEquals(11f, StockFormatting.nameTextSizeSp("招商银行股份"))
        assertTrue(StockFormatting.nameTextSizeSp("Berkshire Hathaway") <= 10.5f)
        assertEquals(12f, StockFormatting.priceTextSizeSp("57.3500"))
        assertEquals(11f, StockFormatting.priceTextSizeSp("213.4900"))
    }

    @Test fun tinyChangesRoundToNeutralFlat() {
        assertEquals(QuoteTrend.FLAT, StockFormatting.trendFor(0.0049))
        assertEquals("0.00%", StockFormatting.changeText(0.0049))
        assertEquals("0.00%", StockFormatting.changeText(-0.0049))
        assertEquals(QuoteTrend.UP, StockFormatting.trendFor(0.005))
        assertEquals("+0.01%", StockFormatting.changeText(0.005))
        assertEquals(QuoteTrend.DOWN, StockFormatting.trendFor(-0.01))
    }

    @Test fun widgetTimeFollowsSystemFormatterAndKeepsDateForOldCache() {
        val now = LocalDateTime.of(2026, 12, 20, 13, 57, 5)
        val twentyFourHour = SimpleDateFormat("HH:mm", Locale.ROOT)
        val twelveHour = SimpleDateFormat("h:mm a", Locale.US)

        assertEquals("13:57", StockFormatting.updatedLabel(now, StockFormatting.systemTimeFormatter(true)))
        assertEquals("1:57 PM", StockFormatting.updatedLabel(now, StockFormatting.systemTimeFormatter(false)))
        assertEquals("13:57", StockFormatting.updatedLabel(now, twentyFourHour))
        assertEquals("1:57 PM", StockFormatting.updatedLabel(now, twelveHour))
        assertEquals(
            "13:50",
            StockFormatting.cacheTimeLabel("2026/12/20 13:50:05", now, twentyFourHour)
        )
        assertEquals(
            "1:50 PM",
            StockFormatting.cacheTimeLabel("2026/12/20 13:50:05", now, twelveHour)
        )
        assertEquals(
            "12/19 4:00 PM",
            StockFormatting.cacheTimeLabel("2026/12/19 16:00:00", now, twelveHour)
        )
        assertEquals("--", StockFormatting.cacheTimeLabel("--", now, twentyFourHour))
    }

    @Test fun unsetThemeFollowsSystemAndManualChoiceWins() {
        assertEquals(true, StockPreferences.resolveDarkMode(null, true))
        assertEquals(false, StockPreferences.resolveDarkMode(null, false))
        assertEquals(true, StockPreferences.resolveDarkMode(true, false))
        assertEquals(false, StockPreferences.resolveDarkMode(false, true))
    }
}
