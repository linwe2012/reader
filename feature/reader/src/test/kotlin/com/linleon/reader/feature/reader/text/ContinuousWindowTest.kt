package com.linleon.reader.feature.reader.text

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import com.linleon.reader.model.AnalyzedTextBook
import com.linleon.reader.model.TextBlock
import com.linleon.reader.model.TextBookWindow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ContinuousWindowTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun overlappingWindowsKeepSplitParagraphAndPixelOffset() {
        val start = mutableIntStateOf(0)
        val state = LazyListState(801, 13)
        compose.setContent {
            val blocks = List(1200) { TextBlock.Paragraph(it, start.intValue + it / 2, 0.0, "part") }
            val offsets = textBlockCharacterOffsets(blocks)
            val window =
                TextBookWindow(
                    startChunk = start.intValue / 300,
                    endChunkInclusive = start.intValue / 300 + 1,
                    totalChunks = 3,
                    startByteOffset = start.intValue * 10L,
                    endByteOffset = (start.intValue + 600) * 10L,
                    fileSizeBytes = 9000L,
                    startLineIndex = start.intValue,
                    endLineIndexExclusive = start.intValue + 600,
                    totalLines = 900,
                    analyzedBook = AnalyzedTextBook(blocks, emptyList(), emptyList(), null),
                )
            val origin = rememberContinuousStart(remember { TextReaderNavigatorController() }, blocks, window, 20)
            val boundary = remember(origin) { ContinuousStartBoundary(state, origin, 20) }
            LazyColumn(state = state, modifier = Modifier.fillMaxSize().nestedScroll(boundary)) {
                reserveContinuousPrefix(origin)
                itemsIndexed(blocks, key = { index, block -> continuousBlockKey(block.lineIndex, offsets[index]) }) { _, _ ->
                    Spacer(Modifier.height(40.dp))
                }
            }
        }
        compose.onRoot().performTouchInput {
            down(center)
            moveBy(Offset(0f, -90f), 16L)
        }
        val index = compose.runOnIdle { state.firstVisibleItemIndex }
        val offset = compose.runOnIdle { state.firstVisibleItemScrollOffset }
        val key =
            compose.runOnIdle {
                state.layoutInfo.visibleItemsInfo
                    .first { it.index == index }
                    .key
            }
        assertEquals(continuousBlockKey(index / 2, (index % 2) * 4), key)
        for (line in listOf(300, 0)) {
            compose.runOnIdle { start.intValue = line }
            compose.runOnIdle {
                assertTrue(state.isScrollInProgress)
                assertEquals(index, state.firstVisibleItemIndex)
                assertEquals(
                    key,
                    state.layoutInfo.visibleItemsInfo
                        .first { it.index == index }
                        .key,
                )
                assertEquals(offset, state.firstVisibleItemScrollOffset)
            }
        }
        compose.mainClock.autoAdvance = false
        compose.onRoot().performTouchInput {
            repeat(4) { moveBy(Offset(0f, -30f), 10L) }
            up()
        }
        compose.mainClock.advanceTimeBy(32)
        val beforeShift = compose.runOnUiThread { state.firstVisibleItemIndex }
        compose.runOnUiThread { start.intValue = 300 }
        compose.mainClock.advanceTimeBy(64)
        compose.runOnUiThread {
            assertTrue(state.isScrollInProgress)
            assertTrue(state.firstVisibleItemIndex in beforeShift..(beforeShift + 30))
            val first = state.firstVisibleItemIndex
            assertEquals(
                continuousBlockKey(first / 2, (first % 2) * 4),
                state.layoutInfo.visibleItemsInfo
                    .first { it.index == first }
                    .key,
            )
        }
        compose.mainClock.autoAdvance = true
    }

    @Test
    fun reverseSwipeStopsAtFirstLoadedRow() {
        val state = LazyListState(501)
        compose.setContent {
            val boundary = remember { ContinuousStartBoundary(state, 500, 20) }
            LazyColumn(state = state, modifier = Modifier.fillMaxSize().nestedScroll(boundary)) {
                reserveContinuousPrefix(500)
                items(80) { Spacer(Modifier.height(40.dp)) }
            }
        }
        compose.onRoot().performTouchInput {
            down(center)
            repeat(4) { moveBy(Offset(0f, 150f), 16L) }
            up()
        }
        compose.runOnIdle {
            assertEquals(500, state.firstVisibleItemIndex)
            assertEquals(0, state.firstVisibleItemScrollOffset)
        }
    }

    @Test
    fun accessibilityIndexesAndScrollActionsStayInsideLoadedRows() {
        val state = LazyListState(510)
        val blocks = List(80) { TextBlock.Paragraph(it, 500 + it, 0.0, "part") }
        compose.setContent {
            val boundary = remember { ContinuousStartBoundary(state, 500, 20) }
            val offsets = remember { textBlockCharacterOffsets(blocks) }
            val scope = rememberCoroutineScope()
            LazyColumn(
                state = state,
                modifier = Modifier.fillMaxSize().testTag("loaded").loadedTextSemantics(state, 500, blocks, offsets, boundary, scope),
            ) {
                reserveContinuousPrefix(500)
                itemsIndexed(blocks, key = { index, block -> continuousBlockKey(block.lineIndex, offsets[index]) }) { _, _ ->
                    Spacer(Modifier.height(40.dp))
                }
            }
        }
        val list = compose.onNodeWithTag("loaded")
        val config = list.fetchSemanticsNode().config
        assertEquals(80, config[SemanticsProperties.CollectionInfo].rowCount)
        assertEquals(10f, config[SemanticsProperties.VerticalScrollAxisRange].value(), 0f)
        assertEquals(10, config[SemanticsProperties.IndexForKey](continuousBlockKey(510, 0)))
        list.performSemanticsAction(SemanticsActions.ScrollToIndex) { action ->
            assertFalse(action(-1))
            assertFalse(action(80))
            assertTrue(action(2))
        }
        compose.runOnIdle { assertEquals(502, state.firstVisibleItemIndex) }
        list.performSemanticsAction(SemanticsActions.ScrollBy) { action -> action(0f, -10000f) }
        compose.runOnIdle {
            assertEquals(500, state.firstVisibleItemIndex)
            assertEquals(0, state.firstVisibleItemScrollOffset)
        }
        list.performSemanticsAction(SemanticsActions.ScrollToIndex) { action -> assertTrue(action(0)) }
        compose.runOnIdle { assertEquals(500, state.firstVisibleItemIndex) }
    }

    @Test
    fun sparseMiddleWindowStartsAtTopWithoutBlankRows() {
        val blocks = List(2) { TextBlock.Paragraph(it, 300 + it, 0.0, "part") }
        val window =
            TextBookWindow(
                startChunk = 1,
                endChunkInclusive = 2,
                totalChunks = 3,
                startByteOffset = 3000L,
                endByteOffset = 9000L,
                fileSizeBytes = 9000L,
                startLineIndex = 300,
                endLineIndexExclusive = 900,
                totalLines = 900,
                analyzedBook = AnalyzedTextBook(blocks, emptyList(), emptyList(), null),
            )
        lateinit var state: LazyListState
        compose.setContent {
            val origin = rememberContinuousStart(remember { TextReaderNavigatorController() }, blocks, window, 20)
            state = remember { LazyListState(origin) }
            LazyColumn(state = state, modifier = Modifier.fillMaxSize()) {
                reserveContinuousPrefix(origin)
                items(blocks.size) { Spacer(Modifier.height(40.dp)) }
            }
        }
        compose.runOnIdle {
            assertEquals(2, state.layoutInfo.totalItemsCount)
            assertEquals(
                0,
                state.layoutInfo.visibleItemsInfo
                    .first()
                    .offset,
            )
        }
    }
}
