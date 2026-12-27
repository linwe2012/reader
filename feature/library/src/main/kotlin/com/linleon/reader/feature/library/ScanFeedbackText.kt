package com.linleon.reader.feature.library

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.linleon.reader.core.ui.R as UiR

@Composable
fun scanFeedbackText(feedback: ScanFeedback?): String? {
    if (feedback == null) return null
    val result = feedback.result
    val counts =
        stringResource(
            UiR.string.scan_progress_counts,
            result.importedCount,
            result.updatedCount,
            result.skippedCount,
        )
    return when (feedback.outcome) {
        ScanOutcome.COMPLETE -> counts
        ScanOutcome.PARTIAL -> stringResource(UiR.string.scan_partial_feedback, counts)
        ScanOutcome.FAILED -> stringResource(UiR.string.scan_failed_feedback)
        ScanOutcome.CANCELLED -> stringResource(UiR.string.scan_cancelled_feedback)
    }
}
