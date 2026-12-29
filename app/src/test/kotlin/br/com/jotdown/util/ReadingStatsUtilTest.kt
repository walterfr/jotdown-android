package br.com.jotdown.util

import br.com.jotdown.util.ReadingStatsUtil.DocumentStats
import br.com.jotdown.util.ReadingStatsUtil.SessionSample
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

class ReadingStatsUtilTest {

    private val utc = ZoneId.of("UTC")
    private val baseDate = LocalDate.of(2026, 6, 15)
    private val baseEpochDay = baseDate.toEpochDay()
    private val nowMs = atUtcDayOffset(0, hour = 12)

    private fun atUtcDayOffset(daysOffset: Long, hour: Int = 9): Long =
        baseDate.plusDays(daysOffset).atTime(hour, 0).atZone(utc).toInstant().toEpochMilli()

    @Test
    fun computeSummary_emptyAndInvalidSessions_returnsZeros() {
        val invalid = listOf(
            SessionSample("doc-1", atUtcDayOffset(0), durationSec = 0L, pagesRead = 5),
            SessionSample("doc-1", atUtcDayOffset(-1), durationSec = -120L, pagesRead = 3)
        )
        for (input in listOf(emptyList(), invalid)) {
            val summary = ReadingStatsUtil.computeSummary(input, nowMs, utc)
            assertEquals(0L, summary.todayDurationSec)
            assertEquals(0L, summary.weekDurationSec)
            assertEquals(0L, summary.monthDurationSec)
            assertEquals(0L, summary.totalDurationSec)
            assertEquals(0, summary.totalPagesRead)
            assertEquals(0f, summary.avgPagesPerHour, 0.0001f)
            assertEquals(0, summary.currentStreakDays)
            assertEquals(0, summary.longestStreakDays)
            assertEquals(7, summary.last7Days.size)
            assertEquals(30, summary.last30Days.size)
            assertEquals(baseEpochDay - 6L, summary.last7Days.first().dayEpoch)
            assertEquals(baseEpochDay, summary.last7Days.last().dayEpoch)
            assertEquals(baseEpochDay - 29L, summary.last30Days.first().dayEpoch)
            assertEquals(baseEpochDay, summary.last30Days.last().dayEpoch)
            assertEquals(emptyList<DocumentStats>(), summary.topDocuments)
        }
    }

    @Test
    fun computeSummary_totalsAndBucketOrdering() {
        val sessions = listOf(
            SessionSample("a", atUtcDayOffset(0, 8), durationSec = 600L, pagesRead = 5),
            SessionSample("a", atUtcDayOffset(0, 10), durationSec = 1200L, pagesRead = 10),
            SessionSample("b", atUtcDayOffset(-6), durationSec = 900L, pagesRead = 7),
            SessionSample("b", atUtcDayOffset(-15), durationSec = 1800L, pagesRead = 12),
            SessionSample("c", atUtcDayOffset(-29), durationSec = 300L, pagesRead = 2),
            SessionSample("c", atUtcDayOffset(-30), durationSec = 2400L, pagesRead = 20)
        )

        val summary = ReadingStatsUtil.computeSummary(sessions, nowMs, utc)

        assertEquals(1800L, summary.todayDurationSec)
        assertEquals(2700L, summary.weekDurationSec)
        assertEquals(4800L, summary.monthDurationSec)
        assertEquals(7200L, summary.totalDurationSec)
        assertEquals(56, summary.totalPagesRead)

        assertEquals(baseEpochDay - 6L, summary.last7Days.first().dayEpoch)
        assertEquals(900L, summary.last7Days.first().durationSec)
        assertEquals(7, summary.last7Days.first().pagesRead)
        assertEquals(baseEpochDay, summary.last7Days.last().dayEpoch)
        assertEquals(1800L, summary.last7Days.last().durationSec)
        assertEquals(15, summary.last7Days.last().pagesRead)

        assertEquals(baseEpochDay - 29L, summary.last30Days.first().dayEpoch)
        assertEquals(300L, summary.last30Days.first().durationSec)
        assertEquals(baseEpochDay, summary.last30Days.last().dayEpoch)
        assertEquals(1800L, summary.last30Days.last().durationSec)
    }

    @Test
    fun computeSummary_currentStreak_todayActive() {
        val sessions = listOf(
            SessionSample("a", atUtcDayOffset(0), 600L, 4),
            SessionSample("a", atUtcDayOffset(-1), 600L, 4),
            SessionSample("a", atUtcDayOffset(-2), 600L, 4),
            SessionSample("a", atUtcDayOffset(-4), 600L, 4)
        )
        val summary = ReadingStatsUtil.computeSummary(sessions, nowMs, utc)
        assertEquals(3, summary.currentStreakDays)
        assertEquals(3, summary.longestStreakDays)
    }

    @Test
    fun computeSummary_currentStreak_onlyYesterdayActive() {
        val sessions = listOf(
            SessionSample("a", atUtcDayOffset(-1), 600L, 4),
            SessionSample("a", atUtcDayOffset(-2), 600L, 4)
        )
        val summary = ReadingStatsUtil.computeSummary(sessions, nowMs, utc)
        assertEquals(2, summary.currentStreakDays)
        assertEquals(2, summary.longestStreakDays)
    }

    @Test
    fun computeSummary_currentStreak_brokenByTwoDayGap() {
        val sessions = listOf(
            SessionSample("a", atUtcDayOffset(-2), 600L, 4),
            SessionSample("a", atUtcDayOffset(-3), 600L, 4)
        )
        val summary = ReadingStatsUtil.computeSummary(sessions, nowMs, utc)
        assertEquals(0, summary.currentStreakDays)
        assertEquals(2, summary.longestStreakDays)
    }

    @Test
    fun computeSummary_longestStreak_acrossMultipleRuns() {
        val days = listOf(0L, -1L, -5L, -6L, -7L, -8L, -12L, -13L)
        val sessions = days.map { SessionSample("a", atUtcDayOffset(it), 300L, 2) }
        val summary = ReadingStatsUtil.computeSummary(sessions, nowMs, utc)
        assertEquals(2, summary.currentStreakDays)
        assertEquals(4, summary.longestStreakDays)
    }

    @Test
    fun computeSummary_avgPagesPerHourAndTopDocumentsSorting() {
        val sessions = listOf(
            SessionSample("doc-mid", atUtcDayOffset(0), durationSec = 1800L, pagesRead = 10),
            SessionSample("doc-top", atUtcDayOffset(0), durationSec = 1200L, pagesRead = 8),
            SessionSample("doc-top", atUtcDayOffset(-1), durationSec = 2400L, pagesRead = 12),
            SessionSample("doc-low", atUtcDayOffset(-2), durationSec = 1800L, pagesRead = 30)
        )
        val summary = ReadingStatsUtil.computeSummary(sessions, nowMs, utc)

        // totalDurationSec = 7200 (2h), totalPagesRead = 60 -> 30 pages/hour
        assertEquals(30f, summary.avgPagesPerHour, 0.001f)
        assertEquals(
            listOf(
                DocumentStats("doc-top", totalDurationSec = 3600L, totalPagesRead = 20, sessionCount = 2),
                DocumentStats("doc-mid", totalDurationSec = 1800L, totalPagesRead = 10, sessionCount = 1),
                DocumentStats("doc-low", totalDurationSec = 1800L, totalPagesRead = 30, sessionCount = 1)
            ),
            summary.topDocuments
        )
    }

    @Test
    fun estimateMinutesRemaining_cases() {
        assertNull(ReadingStatsUtil.estimateMinutesRemaining(0, 30f))
        assertNull(ReadingStatsUtil.estimateMinutesRemaining(-5, 30f))
        assertNull(ReadingStatsUtil.estimateMinutesRemaining(10, 0f))
        assertNull(ReadingStatsUtil.estimateMinutesRemaining(10, -10f))
        assertEquals(120, ReadingStatsUtil.estimateMinutesRemaining(60, 30f))
        assertEquals(1, ReadingStatsUtil.estimateMinutesRemaining(1, 120f))
    }

    @Test
    fun formatDuration_cases() {
        assertEquals("0m", ReadingStatsUtil.formatDuration(-10L))
        assertEquals("0m", ReadingStatsUtil.formatDuration(0L))
        assertEquals("<1m", ReadingStatsUtil.formatDuration(1L))
        assertEquals("<1m", ReadingStatsUtil.formatDuration(59L))
        assertEquals("1m", ReadingStatsUtil.formatDuration(60L))
        assertEquals("45m", ReadingStatsUtil.formatDuration(2700L))
        assertEquals("1h", ReadingStatsUtil.formatDuration(3600L))
        assertEquals("2h 15m", ReadingStatsUtil.formatDuration(8100L))
        assertEquals("3h", ReadingStatsUtil.formatDuration(10800L))
    }
}
