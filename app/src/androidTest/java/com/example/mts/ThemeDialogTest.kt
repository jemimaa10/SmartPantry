package com.example.mts

import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.mts.ui.common.AppTheme
import com.example.mts.ui.common.chooseTheme
import com.example.mts.ui.common.chosenTheme
import com.example.mts.ui.profile.ThemeDialog
import com.example.mts.ui.theme.SmartPantryTheme
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ThemeDialogTest {
    @get:Rule
    val compose = createComposeRule()

    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    @Before
    @After
    fun followPhone() {
        InstrumentationRegistry.getInstrumentation().runOnMainSync { chooseTheme(context, AppTheme.SYSTEM) }
    }

    @Test
    fun pickingDarkSavesItAndClosesTheDialog() {
        var dismissed = false
        compose.setContent { SmartPantryTheme(dark = false) { ThemeDialog(onDismiss = { dismissed = true }) } }

        compose.onNodeWithText(context.getString(R.string.theme_system)).assertIsSelected()
        compose.onNodeWithText(context.getString(R.string.theme_dark)).performClick()

        compose.runOnIdle {
            assertTrue(dismissed)
            assertEquals(AppTheme.DARK, chosenTheme(context))
        }
    }
}
