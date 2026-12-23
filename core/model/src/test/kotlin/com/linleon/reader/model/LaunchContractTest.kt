package com.linleon.reader.model

import org.junit.Assert.assertEquals
import org.junit.Test

class LaunchContractTest {
    @Test
    fun phaseZeroLaunchTitleIsStable() {
        assertEquals("Hello Reader", LaunchContract.TITLE)
    }
}
