package br.com.jotdown.ui.screens.stats

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import br.com.jotdown.R
import br.com.jotdown.data.dao.DocumentSummary
import br.com.jotdown.data.dao.ReadingSessionDao
import br.com.jotdown.util.ReadingStatsUtil
import br.com.jotdown.util.ReadingStatsUtil.DailyTotal
import br.com.jotdown.util.ReadingStatsUtil.SessionSample

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReadingStatsScreen(
    sessionDao: ReadingSessionDao,
    documents: List<DocumentSummary>,
    onNavigateBack: () -> Unit,
    onOpenDocument: (String) -> Unit
) {
    val sessions by sessionDao.observeAll().collectAsState(initial = emptyList())
    val completedCount by sessionDao.observeCompletedCount().collectAsState(initial = 0)
    val summary = remember(sessions) {
        ReadingStatsUtil.computeSummary(
            sessions.map { SessionSample(it.documentId, it.startedAt, it.durationSec, it.pagesRead) },
            System.currentTimeMillis()
        )
    }
    val docMap = remember(documents) { documents.associateBy { it.id } }
    var show30Days by rememberSaveable { mutableStateOf(false) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.stats_title)) },
                navigationIcon = {
                    IconButton(onClick = onNavigateBack) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.common_back)
                        )
                    }
                }
            )
        }
    ) { paddingValues ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // 1. 2x2 KPI grid
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    KpiCard(
                        label = stringResource(R.string.stats_today),
                        value = ReadingStatsUtil.formatDuration(summary.todayDurationSec),
                        modifier = Modifier.weight(1f)
                    )
                    KpiCard(
                        label = stringResource(R.string.stats_pages_read),
                        value = summary.totalPagesRead.toString(),
                        modifier = Modifier.weight(1f)
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    KpiCard(
                        label = stringResource(R.string.stats_streak),
                        value = stringResource(R.string.stats_streak_days, summary.currentStreakDays),
                        subtitle = stringResource(R.string.stats_best_streak, summary.longestStreakDays),
                        modifier = Modifier.weight(1f)
                    )
                    KpiCard(
                        label = stringResource(R.string.stats_completed),
                        value = completedCount.toString(),
                        modifier = Modifier.weight(1f)
                    )
                }
            }

            // 2. Reading pace card
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainerLow
                )
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text(
                            text = stringResource(R.string.stats_pace),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = stringResource(R.string.stats_pace_value, summary.avgPagesPerHour),
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                    Text(
                        text = ReadingStatsUtil.formatDuration(summary.totalDurationSec),
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.primary,
                        fontWeight = FontWeight.Medium
                    )
                }
            }

            // 3. Daily bar chart card
            val chartData = if (show30Days) summary.last30Days else summary.last7Days
            val rangeTotalSec = if (show30Days) summary.monthDurationSec else summary.weekDurationSec
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainerLow
                )
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = stringResource(R.string.stats_activity_title),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = ReadingStatsUtil.formatDuration(rangeTotalSec),
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(
                            selected = !show30Days,
                            onClick = { show30Days = false },
                            label = { Text(stringResource(R.string.stats_range_7d)) }
                        )
                        FilterChip(
                            selected = show30Days,
                            onClick = { show30Days = true },
                            label = { Text(stringResource(R.string.stats_range_30d)) }
                        )
                    }
                    DailyBarChart(
                        days = chartData,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(140.dp)
                    )
                }
            }

            // 4. 30-day activity heatmap card
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainerLow
                )
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text(
                        text = stringResource(R.string.stats_heatmap_title),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                    ActivityHeatmap(
                        days = summary.last30Days,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }

            // 5. Top books card
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainerLow
                )
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = stringResource(R.string.stats_top_books),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                    // docMap não tem os documentos da lixeira.
                    val topBooks = summary.topDocuments.filter { it.documentId in docMap }.take(10)
                    if (topBooks.isEmpty()) {
                        Text(
                            text = stringResource(R.string.stats_empty),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(vertical = 8.dp)
                        )
                    } else {
                        topBooks.forEachIndexed { index, ds ->
                            val doc = docMap[ds.documentId]
                            val title = doc?.title?.ifBlank { doc.fileName } ?: ds.documentId
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(8.dp))
                                    .clickable { onOpenDocument(ds.documentId) }
                                    .padding(vertical = 8.dp, horizontal = 4.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = title,
                                    style = MaterialTheme.typography.bodyLarge,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier
                                        .weight(1f)
                                        .padding(end = 12.dp)
                                )
                                Text(
                                    text = stringResource(
                                        R.string.stats_book_meta,
                                        ReadingStatsUtil.formatDuration(ds.totalDurationSec),
                                        ds.totalPagesRead
                                    ),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            if (index < topBooks.lastIndex) {
                                HorizontalDivider(
                                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun KpiCard(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null
) {
    Card(
        modifier = modifier,
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow
        )
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = value,
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
                maxLines = 1
            )
            if (subtitle != null) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1
                )
            }
        }
    }
}

@Composable
private fun DailyBarChart(
    days: List<DailyTotal>,
    modifier: Modifier = Modifier
) {
    val activeColor = MaterialTheme.colorScheme.primary
    val inactiveColor = MaterialTheme.colorScheme.surfaceVariant
    val maxSec = days.maxOfOrNull { it.durationSec }?.coerceAtLeast(1L) ?: 1L

    Canvas(modifier = modifier) {
        if (days.isEmpty()) return@Canvas
        val count = days.size
        val gap = if (count <= 7) 10.dp.toPx() else 3.dp.toPx()
        val totalGap = gap * (count - 1)
        val barWidth = ((size.width - totalGap) / count).coerceAtLeast(2f)
        val baselineHeight = 3.dp.toPx()
        val maxBarHeight = (size.height - baselineHeight).coerceAtLeast(1f)
        val cornerPx = (barWidth / 2f).coerceAtMost(6.dp.toPx())
        val path = Path()

        days.forEachIndexed { index, day ->
            val left = index * (barWidth + gap)
            if (day.durationSec <= 0L) {
                drawRoundRect(
                    color = inactiveColor,
                    topLeft = Offset(left, size.height - baselineHeight),
                    size = Size(barWidth, baselineHeight),
                    cornerRadius = CornerRadius(baselineHeight / 2f, baselineHeight / 2f)
                )
            } else {
                val barHeight = ((day.durationSec.toFloat() / maxSec.toFloat()) * maxBarHeight)
                    .coerceAtLeast(baselineHeight * 2f)
                val top = size.height - barHeight
                val radius = CornerRadius(cornerPx, cornerPx)
                path.reset()
                path.addRoundRect(
                    RoundRect(
                        rect = Rect(left, top, left + barWidth, size.height),
                        topLeft = radius,
                        topRight = radius,
                        bottomLeft = CornerRadius.Zero,
                        bottomRight = CornerRadius.Zero
                    )
                )
                drawPath(path = path, color = activeColor)
            }
        }
    }
}

@Composable
private fun ActivityHeatmap(
    days: List<DailyTotal>,
    modifier: Modifier = Modifier
) {
    val primary = MaterialTheme.colorScheme.primary
    val emptyColor = MaterialTheme.colorScheme.surfaceVariant
    val maxSec = days.maxOfOrNull { it.durationSec } ?: 0L
    val columns = 6
    val rows = 5
    val cells = days.takeLast(columns * rows)

    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        for (row in 0 until rows) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                for (col in 0 until columns) {
                    val idx = row * columns + col
                    val durationSec = cells.getOrNull(idx)?.durationSec ?: 0L
                    val cellColor = when {
                        durationSec <= 0L || maxSec <= 0L -> emptyColor
                        else -> {
                            val ratio = durationSec.toFloat() / maxSec.toFloat()
                            val alpha = when {
                                ratio <= 0.25f -> 0.25f
                                ratio <= 0.50f -> 0.50f
                                ratio <= 0.75f -> 0.75f
                                else -> 1.0f
                            }
                            primary.copy(alpha = alpha)
                        }
                    }
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .aspectRatio(1.4f)
                            .clip(RoundedCornerShape(6.dp))
                            .background(cellColor)
                    )
                }
            }
        }
    }
}
