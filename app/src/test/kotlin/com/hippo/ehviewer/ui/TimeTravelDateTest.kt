package com.hippo.ehviewer.ui

import kotlinx.datetime.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Test

class TimeTravelDateTest {
    @Test
    fun computeSeekDateCoversAllEightPresets() {
        val today = LocalDate(2026, 5, 15)

        assertEquals(LocalDate(2026, 5, 14), computeSeekDate(today, TimeTravelPreset.ONE_DAY))
        assertEquals(LocalDate(2026, 5, 12), computeSeekDate(today, TimeTravelPreset.THREE_DAYS))
        assertEquals(LocalDate(2026, 5, 8), computeSeekDate(today, TimeTravelPreset.ONE_WEEK))
        assertEquals(LocalDate(2026, 5, 1), computeSeekDate(today, TimeTravelPreset.TWO_WEEKS))
        assertEquals(LocalDate(2026, 4, 15), computeSeekDate(today, TimeTravelPreset.ONE_MONTH))
        assertEquals(LocalDate(2025, 11, 15), computeSeekDate(today, TimeTravelPreset.SIX_MONTHS))
        assertEquals(LocalDate(2025, 5, 15), computeSeekDate(today, TimeTravelPreset.ONE_YEAR))
        assertEquals(LocalDate(2024, 5, 15), computeSeekDate(today, TimeTravelPreset.TWO_YEARS))
    }

    @Test
    fun computeSeekDateHandlesLeapDayAndMonthEnd() {
        assertEquals(
            LocalDate(2023, 2, 28),
            computeSeekDate(LocalDate(2024, 2, 29), TimeTravelPreset.ONE_YEAR),
        )
        assertEquals(
            LocalDate(2024, 2, 29),
            computeSeekDate(LocalDate(2024, 3, 31), TimeTravelPreset.ONE_MONTH),
        )
    }

    @Test
    fun computeSeekDateClampsToMinimumSiteDate() {
        val nearStart = LocalDate(2007, 4, 1)

        assertEquals(EH_MIN_SEEK_DATE, computeSeekDate(nearStart, TimeTravelPreset.ONE_MONTH))
        assertEquals(EH_MIN_SEEK_DATE, computeSeekDate(nearStart, TimeTravelPreset.TWO_YEARS))
    }
}
