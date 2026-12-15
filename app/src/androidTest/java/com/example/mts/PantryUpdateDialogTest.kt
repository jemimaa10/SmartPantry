package com.example.mts

import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.mts.data.Category
import com.example.mts.data.ConsumeItem
import com.example.mts.data.PantryItem
import com.example.mts.data.PantryUsage
import com.example.mts.ui.recipe.PantryUpdateDialog
import com.example.mts.ui.theme.SmartPantryTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class PantryUpdateDialogTest {
    @get:Rule
    val compose = createComposeRule()

    private val string = { id: Int -> InstrumentationRegistry.getInstrumentation().targetContext.getString(id) }
    private val dairy = Category("dairy-eggs", "Susu & Telur", "Dairy & Eggs")

    private fun item(id: String, name: String, quantity: Double?, unit: String) =
        PantryItem(id = id, ingredientId = "i-$id", nameId = name, nameEn = name, category = dairy, quantity = quantity, unit = unit)

    private val usage = listOf(
        // A known amount: ticked, and only that amount is subtracted.
        PantryUsage(item("eggs", "Telur", 5.0, "butir"), "egg", amount = 2.0),
        // Uses up the rest: ticked, removed entirely.
        PantryUsage(item("milk", "Susu", 200.0, "ml"), "milk", amount = 250.0, usesAll = true),
        // No comparable amount: the cook decides, so it starts unticked.
        PantryUsage(item("salt", "Garam", null, "pcs"), "salt"),
    )

    @Test
    fun defaultsTickOnlyItemsWithAKnownAmount() {
        compose.setContent { SmartPantryTheme(dark = false) { PantryUpdateDialog(usage, onConfirm = {}, onSkip = {}) } }
        compose.onNodeWithTag("use-eggs").assertIsOn()
        compose.onNodeWithTag("use-milk").assertIsOn()
        compose.onNodeWithTag("use-salt").assertIsOff()
    }

    @Test
    fun confirmingReportsAmountsAndRemovals() {
        var confirmed: List<ConsumeItem>? = null
        compose.setContent {
            SmartPantryTheme(dark = true) { PantryUpdateDialog(usage, onConfirm = { confirmed = it }, onSkip = {}) }
        }
        compose.onNodeWithTag("use-salt").performClick()
        compose.onNodeWithText(string(R.string.update_pantry)).performClick()

        assertEquals(
            listOf(ConsumeItem("eggs", 2.0), ConsumeItem("milk", null), ConsumeItem("salt", null)),
            confirmed,
        )
    }

    @Test
    fun skippingChangesNothing() {
        var skipped = false
        var confirmed = false
        compose.setContent {
            SmartPantryTheme { PantryUpdateDialog(usage, onConfirm = { confirmed = true }, onSkip = { skipped = true }) }
        }
        compose.onNodeWithText(string(R.string.skip)).performClick()
        assertTrue(skipped)
        assertEquals(false, confirmed)
    }
}
