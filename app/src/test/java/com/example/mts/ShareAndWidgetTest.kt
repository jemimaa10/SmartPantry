package com.example.mts

import com.example.mts.data.Category
import com.example.mts.data.ExpiringGroups
import com.example.mts.data.PantryItem
import com.example.mts.data.ShoppingItem
import com.example.mts.ui.shopping.shoppingListText
import com.example.mts.widget.widgetItems
import org.junit.Assert.assertEquals
import org.junit.Test

class ShareAndWidgetTest {
    @Test
    fun `shared shopping list has one line per item with its amount`() {
        val items = listOf(
            ShoppingItem(id = "1", name = "Telur", quantity = 10.0, unit = "butir"),
            ShoppingItem(id = "2", name = "Susu", quantity = 1.5, unit = "l"),
            ShoppingItem(id = "3", name = "Garam"),
            ShoppingItem(id = "4", name = "Bawang", unit = " "),
        )
        assertEquals(
            "Belanja mingguan\n- Telur (10 butir)\n- Susu (1.5 l)\n- Garam\n- Bawang",
            shoppingListText("Belanja mingguan", items),
        )
    }

    private val veg = Category("vegetables", "Sayur", "Vegetables")
    private fun item(id: String, expiresAt: String) =
        PantryItem(id = id, ingredientId = "i-$id", nameId = id, nameEn = id, category = veg, expiresAt = expiresAt)

    @Test
    fun `widget lists expired first, then today, then soon, each by date`() {
        val groups = ExpiringGroups(
            expiringSoon = listOf(item("soon-late", "2026-12-20"), item("soon-early", "2026-12-17")),
            expiringToday = listOf(item("today", "2026-12-15")),
            expired = listOf(item("expired-recent", "2026-12-14"), item("expired-old", "2026-12-10")),
        )
        assertEquals(
            listOf("expired-old", "expired-recent", "today", "soon-early", "soon-late"),
            widgetItems(groups).map { it.id },
        )
    }
}
