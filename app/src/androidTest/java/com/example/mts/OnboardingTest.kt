package com.example.mts

import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.mts.ui.auth.OnboardingScreen
import com.example.mts.ui.theme.SmartPantryTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class OnboardingTest {
    @get:Rule
    val compose = createComposeRule()

    private val string = { id: Int -> InstrumentationRegistry.getInstrumentation().targetContext.getString(id) }

    @Test
    fun nextWalksThroughEveryPageThenFinishes() {
        var done = 0
        compose.setContent { SmartPantryTheme(dark = false) { OnboardingScreen(onDone = { done++ }) } }

        compose.onNodeWithText(string(R.string.intro_pantry_title)).assertExists()
        compose.onNodeWithTag("intro-next").performClick()
        compose.onNodeWithText(string(R.string.intro_recipes_title)).assertExists()
        compose.onNodeWithTag("intro-next").performClick()
        compose.onNodeWithText(string(R.string.intro_expiry_title)).assertExists()
        // The last page has no skip, and its button finishes the intro.
        compose.onNodeWithText(string(R.string.intro_skip)).assertDoesNotExist()
        compose.onNodeWithText(string(R.string.intro_start)).performClick()

        compose.runOnIdle { assertEquals(1, done) }
    }

    @Test
    fun skipFinishesRightAway() {
        var done = 0
        compose.setContent { SmartPantryTheme(dark = true) { OnboardingScreen(onDone = { done++ }) } }
        compose.onNodeWithText(string(R.string.intro_skip)).performClick()
        compose.runOnIdle { assertEquals(1, done) }
    }
}
