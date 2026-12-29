package br.com.jotdown.util

import java.time.Instant
import java.time.ZoneId

object ReadingStatsUtil {

    data class SessionSample(
        val documentId: String,
        val startedAtMs: Long,
        val durationSec: Long,
        val pagesRead: Int
    )

    data class DailyTotal(
        val dayEpoch: Long,
        val durationSec: Long,
        val pagesRead: Int
    )

    data class DocumentStats(
        val documentId: String,
        val totalDurationSec: Long,
        val totalPagesRead: Int,
        val sessionCount: Int
    )

    data class ReadingStatsSummary(
        val todayDurationSec: Long,
        val weekDurationSec: Long,
        val monthDurationSec: Long,
        val totalDurationSec: Long,
        val totalPagesRead: Int,
        val avgPagesPerHour: Float,
        val currentStreakDays: Int,
        val longestStreakDays: Int,
        val last7Days: List<DailyTotal>,
        val last30Days: List<DailyTotal>,
        val topDocuments: List<DocumentStats>
    )

    fun computeSummary(
        sessions: List<SessionSample>,
        nowMs: Long,
        zoneId: ZoneId = ZoneId.systemDefault()
    ): ReadingStatsSummary {
        val valid = sessions.filter { it.durationSec > 0L }
        val todayEpoch = epochDay(nowMs, zoneId)

        val dailyTotals = valid
            .groupBy { epochDay(it.startedAtMs, zoneId) }
            .mapValues { (day, list) ->
                DailyTotal(
                    dayEpoch = day,
                    durationSec = list.sumOf { it.durationSec },
                    pagesRead = list.sumOf { it.pagesRead }
                )
            }

        val last7Days = (todayEpoch - 6L..todayEpoch).map { day ->
            dailyTotals[day] ?: DailyTotal(dayEpoch = day, durationSec = 0L, pagesRead = 0)
        }
        val last30Days = (todayEpoch - 29L..todayEpoch).map { day ->
            dailyTotals[day] ?: DailyTotal(dayEpoch = day, durationSec = 0L, pagesRead = 0)
        }

        val totalDurationSec = valid.sumOf { it.durationSec }
        val totalPagesRead = valid.sumOf { it.pagesRead }
        val avgPagesPerHour = if (totalDurationSec > 0L) {
            (totalPagesRead * 3600f) / totalDurationSec
        } else {
            0f
        }

        val activeDays = dailyTotals.keys
        var currentStreakDays = 0
        var cursor = if (todayEpoch in activeDays) todayEpoch else todayEpoch - 1L
        while (cursor in activeDays) {
            currentStreakDays++
            cursor--
        }

        var longestStreakDays = 0
        var run = 0
        var prevDay: Long? = null
        for (day in activeDays.sorted()) {
            run = if (prevDay != null && day == prevDay + 1L) run + 1 else 1
            if (run > longestStreakDays) longestStreakDays = run
            prevDay = day
        }

        val topDocuments = valid
            .groupBy { it.documentId }
            .map { (docId, list) ->
                DocumentStats(
                    documentId = docId,
                    totalDurationSec = list.sumOf { it.durationSec },
                    totalPagesRead = list.sumOf { it.pagesRead },
                    sessionCount = list.size
                )
            }
            .sortedByDescending { it.totalDurationSec }

        return ReadingStatsSummary(
            todayDurationSec = dailyTotals[todayEpoch]?.durationSec ?: 0L,
            weekDurationSec = last7Days.sumOf { it.durationSec },
            monthDurationSec = last30Days.sumOf { it.durationSec },
            totalDurationSec = totalDurationSec,
            totalPagesRead = totalPagesRead,
            avgPagesPerHour = avgPagesPerHour,
            currentStreakDays = currentStreakDays,
            longestStreakDays = longestStreakDays,
            last7Days = last7Days,
            last30Days = last30Days,
            topDocuments = topDocuments
        )
    }

    fun estimateMinutesRemaining(remainingPages: Int, avgPagesPerHour: Float): Int? {
        if (remainingPages <= 0 || avgPagesPerHour <= 0f) return null
        return ((remainingPages / avgPagesPerHour) * 60f).toInt().coerceAtLeast(1)
    }

    fun formatDuration(seconds: Long): String {
        if (seconds <= 0L) return "0m"
        if (seconds < 60L) return "<1m"
        if (seconds < 3600L) return "${seconds / 60L}m"
        val h = seconds / 3600L
        val m = (seconds % 3600L) / 60L
        return if (m == 0L) "${h}h" else "${h}h ${m}m"
    }

    private fun epochDay(epochMs: Long, zoneId: ZoneId): Long =
        Instant.ofEpochMilli(epochMs).atZone(zoneId).toLocalDate().toEpochDay()
}
