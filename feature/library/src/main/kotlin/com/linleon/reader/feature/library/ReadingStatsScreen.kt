package com.linleon.reader.feature.library

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.ArrowLeft
import com.composables.icons.lucide.BookOpen
import com.composables.icons.lucide.CircleQuestionMark
import com.composables.icons.lucide.Clock
import com.composables.icons.lucide.Flame
import com.composables.icons.lucide.Gauge
import com.composables.icons.lucide.Lucide
import com.linleon.reader.core.ui.components.LocalFloatingBottomBarClearance
import com.linleon.reader.core.ui.components.ReaderBackButton
import com.linleon.reader.core.ui.components.ReaderTopBar
import com.linleon.reader.model.Book
import com.linleon.reader.model.BookCoverStyle
import com.linleon.reader.model.BookFormat
import com.linleon.reader.model.Bookmark
import com.linleon.reader.model.BookmarkNoteCodec
import com.linleon.reader.model.ReaderSettings
import com.linleon.reader.model.ReadingStatsDaily
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt
import com.linleon.reader.core.ui.R as UiR

private enum class StatsPeriod(
    val days: Int?,
) {
    WEEK(7),
    MONTH(30),
    ALL(null),
}

@Composable
fun ReadingStatsScreen(
    books: List<Book>,
    bookmarks: List<Bookmark>,
    bookProgressMap: Map<String, Double>,
    dailyStats: List<ReadingStatsDaily>,
    coverStyleFor: (String) -> BookCoverStyle,
    onBack: () -> Unit,
    onOpenBook: (Book) -> Unit,
    modifier: Modifier = Modifier,
    showBackButton: Boolean = true,
    trackingEnabled: Boolean = true,
    onToggleTracking: (Boolean) -> Unit = {},
    idleTimeoutMinutes: Int = ReaderSettings.DEFAULT_READING_STATS_IDLE_TIMEOUT_MINUTES,
    onSelectIdleTimeoutMinutes: (Int) -> Unit = {},
) {
    val accent = MaterialTheme.colorScheme.primary
    val textSecondary = MaterialTheme.colorScheme.onSurfaceVariant
    val borderColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)

    var showInfoDialog by rememberSaveable { mutableStateOf(false) }
    var selectedPeriodName by rememberSaveable { mutableStateOf(StatsPeriod.WEEK.name) }
    val selectedPeriod =
        remember(selectedPeriodName) {
            runCatching { StatsPeriod.valueOf(selectedPeriodName) }.getOrDefault(StatsPeriod.WEEK)
        }

    val todayEpochDay = remember { currentLocalEpochDay() }

    val secondsByDay =
        remember(dailyStats) {
            dailyStats
                .groupBy { it.dateEpochDay }
                .mapValues { (_, entries) -> entries.sumOf { it.readingSeconds } }
        }

    val periodStats =
        remember(dailyStats, selectedPeriod, todayEpochDay) {
            val days = selectedPeriod.days
            if (days == null) {
                dailyStats
            } else {
                val minDay = todayEpochDay - (days - 1)
                dailyStats.filter { it.dateEpochDay >= minDay }
            }
        }

    val totalBookSecondsFallback = remember(books) { books.sumOf { it.totalReadingTimeSeconds } }
    val periodSeconds =
        remember(periodStats, selectedPeriod, totalBookSecondsFallback) {
            val tracked = periodStats.sumOf { it.readingSeconds }
            if (selectedPeriod == StatsPeriod.ALL) maxOf(tracked, totalBookSecondsFallback) else tracked
        }
    val todaySeconds = secondsByDay[todayEpochDay] ?: 0L
    val activeDaysInPeriod =
        remember(periodStats) {
            periodStats
                .filter { it.readingSeconds > 0L }
                .map { it.dateEpochDay }
                .distinct()
                .size
        }
    val avgDailySeconds =
        remember(periodSeconds, activeDaysInPeriod) {
            if (activeDaysInPeriod > 0) periodSeconds / activeDaysInPeriod else 0L
        }

    val (currentStreak, longestStreak) =
        remember(secondsByDay, todayEpochDay) {
            computeStreaks(secondsByDay, todayEpochDay)
        }

    val totalChars = remember(periodStats) { periodStats.sumOf { it.charactersRead } }
    val totalLines = remember(periodStats) { periodStats.sumOf { it.linesRead } }
    val totalChapters = remember(periodStats) { periodStats.sumOf { it.chaptersRead } }
    val totalPages = remember(periodStats) { periodStats.sumOf { it.pagesTurned } }
    val trackedSpeedSeconds =
        remember(periodStats) {
            periodStats.filter { it.charactersRead > 0L }.sumOf { it.readingSeconds }
        }
    val charsPerMinute =
        remember(totalChars, trackedSpeedSeconds) {
            if (trackedSpeedSeconds >= 30L && totalChars > 0L) {
                ((totalChars * 60.0) / trackedSpeedSeconds).roundToInt()
            } else {
                0
            }
        }

    val finishedCount =
        remember(books, bookProgressMap) {
            books.count { (bookProgressMap[it.id.value] ?: 0.0) >= 0.99 }
        }
    val readingCount =
        remember(books, bookProgressMap) {
            books.count { book ->
                val p = bookProgressMap[book.id.value] ?: 0.0
                (p >= 0.01 || book.lastOpenedAtEpochMs != null) && p < 0.99
            }
        }
    val notesCount = remember(bookmarks) { bookmarks.count { BookmarkNoteCodec.isNoteOrAnnotation(it) } }
    val bookmarksCount = remember(bookmarks) { bookmarks.size - notesCount }

    val morningSec = remember(periodStats) { periodStats.sumOf { it.morningSeconds } }
    val afternoonSec = remember(periodStats) { periodStats.sumOf { it.afternoonSeconds } }
    val eveningSec = remember(periodStats) { periodStats.sumOf { it.eveningSeconds } }
    val nightSec = remember(periodStats) { periodStats.sumOf { it.nightSeconds } }
    val rhythmTotalSec = morningSec + afternoonSec + eveningSec + nightSec

    val chartDays =
        remember(selectedPeriod) {
            when (selectedPeriod) {
                StatsPeriod.WEEK -> 7
                StatsPeriod.MONTH -> 14
                StatsPeriod.ALL -> 14
            }
        }
    val dailyChartPoints =
        remember(secondsByDay, todayEpochDay, chartDays) {
            (0 until chartDays).map { offset ->
                val day = todayEpochDay - (chartDays - 1 - offset)
                day to (secondsByDay[day] ?: 0L)
            }
        }

    val topBooks =
        remember(books, dailyStats) {
            val trackedByBook = dailyStats.groupBy { it.bookId.value }.mapValues { (_, list) -> list.sumOf { it.readingSeconds } }
            books
                .map { book ->
                    val sec = maxOf(book.totalReadingTimeSeconds, trackedByBook[book.id.value] ?: 0L)
                    book to sec
                }.filter { it.second > 0L }
                .sortedByDescending { it.second }
                .take(8)
        }

    val formatBreakdown =
        remember(books) {
            books
                .groupingBy { it.format }
                .eachCount()
                .entries
                .sortedByDescending { it.value }
        }

    val topAuthors =
        remember(books, dailyStats) {
            val trackedByBook = dailyStats.groupBy { it.bookId.value }.mapValues { (_, list) -> list.sumOf { it.readingSeconds } }
            books
                .mapNotNull { book ->
                    val author = book.author.trim().takeIf { it.isNotEmpty() } ?: return@mapNotNull null
                    val sec = maxOf(book.totalReadingTimeSeconds, trackedByBook[book.id.value] ?: 0L)
                    Triple(author, 1, sec)
                }.groupBy { it.first }
                .map { (author, list) ->
                    Triple(author, list.size, list.sumOf { it.third })
                }.sortedWith(compareByDescending<Triple<String, Int, Long>> { it.third }.thenByDescending { it.second })
                .take(5)
        }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            ReaderTopBar(
                title = stringResource(UiR.string.stats_title),
                onTitleClick = if (showBackButton) onBack else null,
                navigationIcon = {
                    if (showBackButton) {
                        ReaderBackButton(onClick = onBack) {
                            Icon(
                                Lucide.ArrowLeft,
                                contentDescription = stringResource(UiR.string.action_back),
                                tint = MaterialTheme.colorScheme.onBackground,
                            )
                        }
                    }
                },
                actions = {
                    IconButton(onClick = { showInfoDialog = true }) {
                        Icon(
                            Lucide.CircleQuestionMark,
                            contentDescription = stringResource(UiR.string.stats_info_cd),
                            tint = MaterialTheme.colorScheme.onBackground,
                        )
                    }
                },
            )
        },
    ) { innerPadding ->
        val floatingBarClearance = LocalFloatingBottomBarClearance.current
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(innerPadding),
            contentPadding =
                PaddingValues(
                    start = 16.dp,
                    top = 12.dp,
                    end = 16.dp,
                    bottom = 12.dp + floatingBarClearance,
                ),
            verticalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            // Tracking Toggle & Idle Timeout
            item(key = "tracking_toggle") {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.28f),
                    border = BorderStroke(0.75.dp, borderColor),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        Row(
                            modifier =
                                Modifier
                                    .fillMaxWidth()
                                    .clickable { onToggleTracking(!trackingEnabled) }
                                    .padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(2.dp),
                            ) {
                                Text(
                                    text = stringResource(UiR.string.stats_tracking_toggle_title),
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                )
                                Text(
                                    text =
                                        stringResource(
                                            if (trackingEnabled) {
                                                UiR.string.stats_tracking_on_sub
                                            } else {
                                                UiR.string.stats_tracking_off_sub
                                            },
                                        ),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = textSecondary,
                                )
                            }
                            Switch(
                                checked = trackingEnabled,
                                onCheckedChange = onToggleTracking,
                            )
                        }
                        if (trackingEnabled) {
                            HorizontalDivider(
                                thickness = 0.5.dp,
                                color = borderColor,
                            )
                            Row(
                                modifier =
                                    Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 14.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                Column(
                                    modifier = Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(2.dp),
                                ) {
                                    Text(
                                        text = stringResource(UiR.string.stats_idle_timeout_title),
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.SemiBold,
                                    )
                                    Text(
                                        text = stringResource(UiR.string.stats_idle_timeout_sub, idleTimeoutMinutes),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = textSecondary,
                                    )
                                }
                                Surface(
                                    shape = RoundedCornerShape(10.dp),
                                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                                ) {
                                    Row(
                                        modifier = Modifier.padding(2.dp),
                                        horizontalArrangement = Arrangement.spacedBy(2.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        ReaderSettings.READING_STATS_IDLE_TIMEOUT_OPTIONS.forEach { minutes ->
                                            val selected = idleTimeoutMinutes == minutes
                                            Surface(
                                                onClick = { onSelectIdleTimeoutMinutes(minutes) },
                                                shape = RoundedCornerShape(8.dp),
                                                color = if (selected) MaterialTheme.colorScheme.surface else Color.Transparent,
                                                shadowElevation = if (selected) 1.dp else 0.dp,
                                            ) {
                                                Box(
                                                    modifier = Modifier.padding(horizontal = 9.dp, vertical = 6.dp),
                                                    contentAlignment = Alignment.Center,
                                                ) {
                                                    Text(
                                                        text = stringResource(UiR.string.stats_idle_minutes_short, minutes),
                                                        style = MaterialTheme.typography.labelMedium,
                                                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                                        color = if (selected) accent else textSecondary,
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Period Selector
            item(key = "period_selector") {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                    border = BorderStroke(0.75.dp, borderColor),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(3.dp),
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        listOf(
                            StatsPeriod.WEEK to stringResource(UiR.string.stats_period_7d),
                            StatsPeriod.MONTH to stringResource(UiR.string.stats_period_30d),
                            StatsPeriod.ALL to stringResource(UiR.string.stats_period_all),
                        ).forEach { (period, label) ->
                            val selected = selectedPeriod == period
                            Surface(
                                onClick = { selectedPeriodName = period.name },
                                shape = RoundedCornerShape(9.dp),
                                color = if (selected) MaterialTheme.colorScheme.surface else Color.Transparent,
                                shadowElevation = if (selected) 1.dp else 0.dp,
                                modifier = Modifier.weight(1f),
                            ) {
                                Box(
                                    modifier = Modifier.padding(vertical = 8.dp),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text(
                                        text = label,
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                        color = if (selected) accent else textSecondary,
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Hero 2x2 KPI Grid
            item(key = "hero_kpis") {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        StatsKpiTile(
                            icon = Lucide.Clock,
                            label = stringResource(UiR.string.stats_reading_time),
                            value = formatDurationCompact(periodSeconds),
                            subtitle =
                                if (avgDailySeconds > 0L) {
                                    stringResource(UiR.string.stats_daily_avg, formatDurationCompact(avgDailySeconds))
                                } else {
                                    stringResource(UiR.string.stats_today_prefix, formatDurationCompact(todaySeconds))
                                },
                            accent = accent,
                            borderColor = borderColor,
                            modifier = Modifier.weight(1f),
                        )
                        StatsKpiTile(
                            icon = Lucide.Flame,
                            label = stringResource(UiR.string.stats_streak),
                            value = stringResource(UiR.string.stats_days_value, currentStreak),
                            subtitle = stringResource(UiR.string.stats_best_streak, longestStreak),
                            accent = accent,
                            borderColor = borderColor,
                            modifier = Modifier.weight(1f),
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        StatsKpiTile(
                            icon = Lucide.Gauge,
                            label = stringResource(UiR.string.stats_reading_speed),
                            value =
                                if (charsPerMinute > 0) {
                                    stringResource(UiR.string.stats_chars_per_min, charsPerMinute)
                                } else {
                                    "—"
                                },
                            subtitle = stringResource(UiR.string.stats_chars_total, formatCompactCount(totalChars)),
                            accent = accent,
                            borderColor = borderColor,
                            modifier = Modifier.weight(1f),
                        )
                        StatsKpiTile(
                            icon = Lucide.BookOpen,
                            label = stringResource(UiR.string.stats_books_finished),
                            value = "$finishedCount / ${books.size}",
                            subtitle = stringResource(UiR.string.stats_reading_now, readingCount),
                            accent = accent,
                            borderColor = borderColor,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }

            // Daily Activity Bar Chart
            item(key = "daily_chart") {
                val peakSeconds = dailyChartPoints.maxOfOrNull { it.second } ?: 0L
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.Bottom,
                    ) {
                        Text(
                            text = stringResource(UiR.string.stats_daily_activity),
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Text(
                            text = stringResource(UiR.string.stats_today_prefix, formatDurationCompact(todaySeconds)),
                            style = MaterialTheme.typography.labelMedium,
                            color = accent,
                        )
                    }
                    DailyBarChart(
                        points = dailyChartPoints,
                        todayEpochDay = todayEpochDay,
                        accent = accent,
                        trackColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
                        peakSeconds = peakSeconds,
                    )
                }
            }

            // 12-Week Consistency Heatmap
            item(key = "heatmap") {
                val activeLast84 =
                    remember(secondsByDay, todayEpochDay) {
                        (0 until 84).count { offset -> (secondsByDay[todayEpochDay - offset] ?: 0L) > 0L }
                    }
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.Bottom,
                    ) {
                        Text(
                            text = stringResource(UiR.string.stats_heatmap_title),
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Text(
                            text = stringResource(UiR.string.stats_active_days, activeLast84),
                            style = MaterialTheme.typography.labelMedium,
                            color = textSecondary,
                        )
                    }
                    ReadingHeatmapGrid(
                        secondsByDay = secondsByDay,
                        todayEpochDay = todayEpochDay,
                        accent = accent,
                        emptyColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                    )
                }
            }

            // Reading Rhythm (Time of Day)
            item(key = "rhythm") {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = stringResource(UiR.string.stats_rhythm_title),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    val buckets =
                        listOf(
                            stringResource(UiR.string.stats_rhythm_morning) to morningSec,
                            stringResource(UiR.string.stats_rhythm_afternoon) to afternoonSec,
                            stringResource(UiR.string.stats_rhythm_evening) to eveningSec,
                            stringResource(UiR.string.stats_rhythm_night) to nightSec,
                        )
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        buckets.forEach { (label, sec) ->
                            val fraction = if (rhythmTotalSec > 0L) (sec.toFloat() / rhythmTotalSec.toFloat()) else 0f
                            ProportionBarRow(
                                label = label,
                                valueText =
                                    if (rhythmTotalSec > 0L) {
                                        "${(fraction * 100).roundToInt()}% · ${formatDurationCompact(sec)}"
                                    } else {
                                        "—"
                                    },
                                fraction = fraction,
                                accent = accent,
                            )
                        }
                    }
                }
            }

            // Reading Volume Metrics
            item(key = "volume") {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = stringResource(UiR.string.stats_volume_title),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                    StatKeyValueRow(stringResource(UiR.string.stats_metric_characters), formatCompactCount(totalChars))
                    StatKeyValueRow(stringResource(UiR.string.stats_metric_lines), formatCompactCount(totalLines))
                    StatKeyValueRow(stringResource(UiR.string.stats_metric_chapters), totalChapters.toString())
                    StatKeyValueRow(stringResource(UiR.string.stats_metric_pages), totalPages.toString())
                    StatKeyValueRow(
                        stringResource(UiR.string.stats_metric_annotations),
                        "$notesCount · $bookmarksCount",
                    )
                }
            }

            // Most-Read Books
            if (topBooks.isNotEmpty()) {
                item(key = "top_books_header") {
                    Text(
                        text = stringResource(UiR.string.stats_most_read_books),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }
                items(topBooks, key = { "top_book_${it.first.id.value}" }) { (book, seconds) ->
                    val progress = (bookProgressMap[book.id.value] ?: 0.0).coerceIn(0.0, 1.0)
                    val estRemainingSec =
                        if (progress in 0.05..0.98 && seconds >= 60L) {
                            ((seconds / progress) * (1.0 - progress)).toLong()
                        } else {
                            null
                        }
                    Row(
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .clickable { onOpenBook(book) }
                                .padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        BookCoverThumbnail(
                            book = book,
                            compact = true,
                            cornerRadius = 6.dp,
                            coverStyle = coverStyleFor(book.id.value),
                            modifier = Modifier.width(42.dp).height(60.dp),
                        )
                        Spacer(modifier = Modifier.width(12.dp))
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(3.dp),
                        ) {
                            Text(
                                text = book.effectiveTitle,
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Medium,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            val meta =
                                buildString {
                                    append(formatDurationCompact(seconds))
                                    append(" · ")
                                    append("${(progress * 100).roundToInt()}%")
                                    if (estRemainingSec != null && estRemainingSec > 60L) {
                                        append(" · ")
                                        append(stringResource(UiR.string.stats_time_left, formatDurationCompact(estRemainingSec)))
                                    }
                                }
                            Text(
                                text = meta,
                                style = MaterialTheme.typography.labelSmall,
                                color = textSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Box(
                                modifier =
                                    Modifier
                                        .fillMaxWidth()
                                        .height(3.dp)
                                        .clip(CircleShape)
                                        .background(MaterialTheme.colorScheme.surfaceVariant),
                            ) {
                                Box(
                                    modifier =
                                        Modifier
                                            .fillMaxWidth(progress.toFloat().coerceAtLeast(0.02f))
                                            .height(3.dp)
                                            .clip(CircleShape)
                                            .background(accent),
                                )
                            }
                        }
                    }
                }
            }

            // Format & Author Breakdown
            if (formatBreakdown.isNotEmpty()) {
                item(key = "formats") {
                    val totalBooks = books.size.coerceAtLeast(1)
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            text = stringResource(UiR.string.stats_formats_title),
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        formatBreakdown.forEach { (format, count) ->
                            ProportionBarRow(
                                label =
                                    when (format) {
                                        BookFormat.EPUB -> "EPUB"
                                        BookFormat.PDF -> "PDF"
                                        BookFormat.TXT -> "TXT"
                                        BookFormat.MARKDOWN -> "Markdown"
                                        BookFormat.MOBI -> "MOBI"
                                        BookFormat.AZW3 -> "AZW3"
                                        BookFormat.CBZ -> "CBZ"
                                    },
                                valueText = "$count",
                                fraction = count.toFloat() / totalBooks.toFloat(),
                                accent = accent,
                            )
                        }
                    }
                }
            }

            if (topAuthors.isNotEmpty()) {
                item(key = "top_authors") {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            text = stringResource(UiR.string.stats_top_authors),
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Spacer(modifier = Modifier.height(2.dp))
                        topAuthors.forEach { (author, count, sec) ->
                            val detail =
                                if (sec > 0L) {
                                    "${formatDurationCompact(sec)} · ${stringResource(UiR.string.search_books_count, count)}"
                                } else {
                                    stringResource(UiR.string.search_books_count, count)
                                }
                            StatKeyValueRow(label = author, value = detail)
                        }
                    }
                }
            }

            item(key = "bottom_spacer") {
                Spacer(modifier = Modifier.height(24.dp))
            }
        }
    }

    if (showInfoDialog) {
        AlertDialog(
            onDismissRequest = { showInfoDialog = false },
            title = {
                Text(
                    text = stringResource(UiR.string.stats_info_title),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            text = stringResource(UiR.string.stats_info_how_title),
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Text(
                            text = stringResource(UiR.string.stats_info_how_body, idleTimeoutMinutes),
                            style = MaterialTheme.typography.bodyMedium,
                            color = textSecondary,
                        )
                    }
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            text = stringResource(UiR.string.stats_info_why_title),
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Text(
                            text = stringResource(UiR.string.stats_info_why_body),
                            style = MaterialTheme.typography.bodyMedium,
                            color = textSecondary,
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showInfoDialog = false }) {
                    Text(text = stringResource(UiR.string.action_close))
                }
            },
        )
    }
}

@Composable
private fun StatsKpiTile(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    value: String,
    subtitle: String,
    accent: Color,
    borderColor: Color,
    modifier: Modifier = Modifier,
) {
    val textSecondary = MaterialTheme.colorScheme.onSurfaceVariant
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.28f),
        border = BorderStroke(0.75.dp, borderColor),
        modifier = modifier,
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = accent,
                    modifier = Modifier.size(15.dp),
                )
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelMedium,
                    color = textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Text(
                text = value,
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.labelSmall,
                color = textSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun DailyBarChart(
    points: List<Pair<Long, Long>>,
    todayEpochDay: Long,
    accent: Color,
    trackColor: Color,
    peakSeconds: Long,
) {
    val textSecondary = MaterialTheme.colorScheme.onSurfaceVariant
    val maxSec = peakSeconds.coerceAtLeast(60L)
    val dayFormatter = remember { SimpleDateFormat("E", Locale.getDefault()) }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Canvas(
            modifier = Modifier.fillMaxWidth().height(110.dp),
        ) {
            val count = points.size.coerceAtLeast(1)
            val gapPx = 6.dp.toPx()
            val barWidth = ((size.width - gapPx * (count - 1)) / count).coerceAtLeast(4f)
            val radius = CornerRadius(4.dp.toPx(), 4.dp.toPx())
            points.forEachIndexed { idx, (day, sec) ->
                val x = idx * (barWidth + gapPx)
                drawRoundRect(
                    color = trackColor,
                    topLeft = Offset(x, 0f),
                    size = Size(barWidth, size.height),
                    cornerRadius = radius,
                )
                if (sec > 0L) {
                    val ratio = (sec.toFloat() / maxSec.toFloat()).coerceIn(0.06f, 1f)
                    val barH = size.height * ratio
                    drawRoundRect(
                        color = if (day == todayEpochDay) accent else accent.copy(alpha = 0.65f),
                        topLeft = Offset(x, size.height - barH),
                        size = Size(barWidth, barH),
                        cornerRadius = radius,
                    )
                }
            }
        }
        if (points.size <= 7) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                points.forEach { (day, _) ->
                    val label = dayFormatter.format(Date(day * MILLIS_PER_DAY + MILLIS_PER_DAY / 2))
                    Text(
                        text = label.take(3),
                        style = MaterialTheme.typography.labelSmall,
                        color = if (day == todayEpochDay) accent else textSecondary,
                    )
                }
            }
        }
    }
}

@Composable
private fun ReadingHeatmapGrid(
    secondsByDay: Map<Long, Long>,
    todayEpochDay: Long,
    accent: Color,
    emptyColor: Color,
) {
    val weeks = 12
    val daysPerWeek = 7
    val totalCells = weeks * daysPerWeek
    val startDay = todayEpochDay - (totalCells - 1)
    val maxDaySec =
        remember(secondsByDay, startDay, todayEpochDay) {
            (startDay..todayEpochDay).maxOfOrNull { secondsByDay[it] ?: 0L }?.coerceAtLeast(600L) ?: 600L
        }
    Canvas(
        modifier = Modifier.fillMaxWidth().height(92.dp),
    ) {
        val gapPx = 4.dp.toPx()
        val cellW = ((size.width - gapPx * (weeks - 1)) / weeks).coerceAtLeast(4f)
        val cellH = ((size.height - gapPx * (daysPerWeek - 1)) / daysPerWeek).coerceAtLeast(4f)
        val radius = CornerRadius(3.dp.toPx(), 3.dp.toPx())
        for (week in 0 until weeks) {
            for (dow in 0 until daysPerWeek) {
                val day = startDay + week * daysPerWeek + dow
                val sec = secondsByDay[day] ?: 0L
                val color =
                    when {
                        sec <= 0L -> emptyColor
                        sec < maxDaySec * 0.25f -> accent.copy(alpha = 0.28f)
                        sec < maxDaySec * 0.55f -> accent.copy(alpha = 0.52f)
                        sec < maxDaySec * 0.85f -> accent.copy(alpha = 0.76f)
                        else -> accent
                    }
                drawRoundRect(
                    color = color,
                    topLeft = Offset(week * (cellW + gapPx), dow * (cellH + gapPx)),
                    size = Size(cellW, cellH),
                    cornerRadius = radius,
                )
            }
        }
    }
}

@Composable
private fun ProportionBarRow(
    label: String,
    valueText: String,
    fraction: Float,
    accent: Color,
) {
    val textSecondary = MaterialTheme.colorScheme.onSurfaceVariant
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
                text = valueText,
                style = MaterialTheme.typography.labelSmall,
                color = textSecondary,
            )
        }
        Box(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .height(6.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f)),
        ) {
            if (fraction > 0f) {
                Box(
                    modifier =
                        Modifier
                            .fillMaxWidth(fraction.coerceIn(0.03f, 1f))
                            .height(6.dp)
                            .clip(CircleShape)
                            .background(accent.copy(alpha = 0.82f)),
                )
            }
        }
    }
}

@Composable
private fun StatKeyValueRow(
    label: String,
    value: String,
) {
    val textSecondary = MaterialTheme.colorScheme.onSurfaceVariant
    Column {
        Row(
            modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f).padding(end = 12.dp),
            )
            Text(
                text = value,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
                color = textSecondary,
            )
        }
        HorizontalDivider(
            thickness = 0.5.dp,
            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f),
        )
    }
}

private fun currentLocalEpochDay(): Long {
    val cal = Calendar.getInstance()
    val offsetMs = cal.timeZone.getOffset(cal.timeInMillis)
    return (cal.timeInMillis + offsetMs) / MILLIS_PER_DAY
}

private fun computeStreaks(
    secondsByDay: Map<Long, Long>,
    todayEpochDay: Long,
): Pair<Int, Int> {
    val activeDays = secondsByDay.filterValues { it > 0L }.keys.sorted()
    if (activeDays.isEmpty()) return 0 to 0

    var longest = 1
    var run = 1
    for (i in 1 until activeDays.size) {
        if (activeDays[i] == activeDays[i - 1] + 1L) {
            run++
            if (run > longest) longest = run
        } else {
            run = 1
        }
    }

    val activeSet = activeDays.toHashSet()
    val startDay =
        when {
            todayEpochDay in activeSet -> todayEpochDay
            (todayEpochDay - 1L) in activeSet -> todayEpochDay - 1L
            else -> return 0 to longest
        }
    var current = 0
    var cursor = startDay
    while (cursor in activeSet) {
        current++
        cursor--
    }
    return current to longest
}

private fun formatDurationCompact(seconds: Long): String {
    if (seconds <= 0L) return "0m"
    if (seconds < 60L) return "<1m"
    val mins = seconds / 60L
    if (mins < 60L) return "${mins}m"
    val hours = mins / 60L
    val remMins = mins % 60L
    return if (remMins == 0L) "${hours}h" else "${hours}h ${remMins}m"
}

private fun formatCompactCount(count: Long): String =
    when {
        count >= 1_000_000L -> String.format(Locale.getDefault(), "%.1fM", count / 1_000_000.0)
        count >= 10_000L -> String.format(Locale.getDefault(), "%.1fK", count / 1_000.0)
        else -> count.toString()
    }

private const val MILLIS_PER_DAY = 86_400_000L
