package com.linleon.reader

import android.content.Context
import android.view.ContextThemeWrapper
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class MainActivityThemeTest {
    @Test
    fun readerThemeProvidesAppCompatWindowActionBarAttribute() {
        val context: Context = ApplicationProvider.getApplicationContext()
        val themed = ContextThemeWrapper(context, R.style.Theme_Reader)
        val attrs = themed.obtainStyledAttributes(androidx.appcompat.R.styleable.AppCompatTheme)
        try {
            assertTrue(
                "Theme.Reader must inherit from Theme.AppCompat.* so AppCompatActivity launches cleanly",
                attrs.hasValue(androidx.appcompat.R.styleable.AppCompatTheme_windowActionBar),
            )
        } finally {
            attrs.recycle()
        }
    }
}
