package com.linleon.reader.baselineprofile

import androidx.benchmark.macro.junit4.BaselineProfileRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.uiautomator.By
import androidx.test.uiautomator.Direction
import androidx.test.uiautomator.Until
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Generates an app-specific ART Baseline Profile covering cold launch, Library navigation,
 * Settings scrolling, and warm relaunches. Run manually via `:app:generateBaselineProfile`.
 */
@RunWith(AndroidJUnit4::class)
class BaselineProfileGenerator {
    @get:Rule
    val rule = BaselineProfileRule()

    @Test
    fun generate() {
        rule.collect(
            packageName = PACKAGE_NAME,
            includeInStartupProfile = true,
            maxIterations = 3,
        ) {
            pressHome()
            startActivityAndWait()
            device.waitForIdle()

            // Exercise the bottom navigation tabs and Settings scrolling so Compose UI,
            // navigation transitions, and Room/DataStore paths are included in the profile.
            val settingsTab =
                device.wait(Until.findObject(By.descContains("Settings")), UI_TIMEOUT_MS)
                    ?: device.findObject(By.text("Settings"))
                    ?: device.findObject(By.text("设置"))
            settingsTab?.click()
            device.waitForIdle()
            val width = device.displayWidth
            val height = device.displayHeight
            device.swipe(width / 2, (height * 0.78f).toInt(), width / 2, (height * 0.25f).toInt(), 12)
            device.waitForIdle()

            // Open Library tab and scroll if scrollable content is present.
            val libraryTab =
                device.findObject(By.descContains("Library"))
                    ?: device.findObject(By.text("Library"))
                    ?: device.findObject(By.text("书库"))
            libraryTab?.click()
            device.waitForIdle()
            val scrollable = device.findObject(By.scrollable(true))
            scrollable?.fling(Direction.DOWN)
            device.waitForIdle()
        }
    }

    private companion object {
        const val PACKAGE_NAME = "com.linleon.reader"
        const val UI_TIMEOUT_MS = 5_000L
    }
}
