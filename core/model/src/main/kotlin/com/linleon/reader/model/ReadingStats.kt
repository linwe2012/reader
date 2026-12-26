package com.linleon.reader.model

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf

/** Time-of-day bucket for reading rhythm analytics. */
enum class ReadingTimeOfDay {
    MORNING, // 05:00 - 11:59
    AFTERNOON, // 12:00 - 16:59
    EVENING, // 17:00 - 21:59
    NIGHT, // 22:00 - 04:59
    ;

    companion object {
        fun fromHour(hourOfDay: Int): ReadingTimeOfDay =
            when (hourOfDay) {
                in 5..11 -> MORNING
                in 12..16 -> AFTERNOON
                in 17..21 -> EVENING
                else -> NIGHT
            }
    }
}

/** Per-day, per-book reading activity aggregate. */
data class ReadingStatsDaily(
    val dateEpochDay: Long,
    val bookId: BookId,
    val readingSeconds: Long = 0L,
    val charactersRead: Long = 0L,
    val linesRead: Long = 0L,
    val chaptersRead: Int = 0,
    val pagesTurned: Int = 0,
    val morningSeconds: Long = 0L,
    val afternoonSeconds: Long = 0L,
    val eveningSeconds: Long = 0L,
    val nightSeconds: Long = 0L,
    val updatedAtEpochMs: Long = 0L,
)

/** Persistence contract for daily reading statistics and reading speed analytics. */
interface ReadingStatsRepository {
    fun observeAllDailyStats(): Flow<List<ReadingStatsDaily>> = flowOf(emptyList())

    suspend fun getAllDailyStats(): List<ReadingStatsDaily> = emptyList()

    suspend fun recordDelta(
        dateEpochDay: Long,
        bookId: BookId,
        deltaSeconds: Long,
        deltaChars: Long = 0L,
        deltaLines: Long = 0L,
        deltaChapters: Int = 0,
        deltaPages: Int = 0,
        timeOfDay: ReadingTimeOfDay = ReadingTimeOfDay.EVENING,
        updatedAtEpochMs: Long = System.currentTimeMillis(),
    ) {}

    object NoOp : ReadingStatsRepository
}
