package com.linleon.reader.feature.reader.text

import com.linleon.reader.model.ChineseScriptMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ChineseScriptConverterTest {
    @Test
    fun leavesOriginalUnchangedAndConvertsBothDirectionsWithSokkuri() {
        val simplified = "鼠标里面的硅二极管坏了，围棋软件和网络。"
        assertEquals(simplified, ChineseScriptConverter.convert(simplified, ChineseScriptMode.ORIGINAL))

        val traditional = ChineseScriptConverter.convert(simplified, ChineseScriptMode.TRADITIONAL)
        assertNotEquals(simplified, traditional)

        val twPhrase = ChineseScriptConverter.convert(simplified, ChineseScriptMode.TRADITIONAL_TW)
        assertEquals("滑鼠裡面的矽二極體壞了，圍棋軟體和網路。", twPhrase)

        val backToSimplified = ChineseScriptConverter.convert(traditional, ChineseScriptMode.SIMPLIFIED)
        assertEquals(simplified, backToSimplified)
    }
}
