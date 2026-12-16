package com.example.mts

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.mts.ui.scan.ReviewItem
import com.example.mts.ui.scan.ReviewStep
import com.example.mts.ui.theme.SmartPantryTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ScanReviewTest {
    @get:Rule
    val compose = createComposeRule()

    // The chip, not the name field, which also reads "Telur Asin" once it is picked.
    private fun chip(text: String) =
        compose.onNode(hasText(text) and SemanticsMatcher.keyNotDefined(SemanticsActions.SetText))

    private val string = { id: Int -> InstrumentationRegistry.getInstrumentation().targetContext.getString(id) }

    // A scan that saw an egg but was unsure: it may be a salted egg, whose shell looks the same.
    private val scanned = listOf(
        ReviewItem("Telur", confidence = 0.55, quantity = 6.0, unit = "pieces",
            alternatives = listOf("Telur", "Telur Bebek", "Telur Asin", "Telur Puyuh")),
        ReviewItem("Tahu", confidence = 0.95, quantity = null, unit = null),
    )

    @Test
    fun pickingAKindRenamesTheItemAndClearsTheWarning() {
        var latest = scanned
        compose.setContent {
            SmartPantryTheme(dark = false) {
                var items by remember { mutableStateOf(scanned) }
                ReviewStep(
                    notice = null,
                    items = items,
                    onRename = { index, name ->
                        items = items.toMutableList().also { it[index] = it[index].copy(name = name, checked = true) }
                        latest = items
                    },
                    onRemove = {}, onAdd = {}, onRestart = {}, onSave = {},
                )
            }
        }

        // Unsure, so flagged; the scan's guess is the selected kind.
        compose.onNodeWithText(string(R.string.scan_check_again)).assertExists()
        compose.onNodeWithText(string(R.string.scan_which_kind)).assertExists()
        chip("Telur Asin").assertIsNotSelected()

        chip("Telur Asin").performClick()

        chip("Telur Asin").assertIsSelected()
        compose.onNodeWithText(string(R.string.scan_check_again)).assertDoesNotExist()
        compose.runOnIdle { assertEquals(listOf("Telur Asin", "Tahu"), latest.map { it.name }) }
    }
}
