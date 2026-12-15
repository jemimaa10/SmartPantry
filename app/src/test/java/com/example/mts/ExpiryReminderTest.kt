package com.example.mts

import com.example.mts.data.Category
import com.example.mts.data.PantryItem
import com.example.mts.work.expiryDigest
import com.example.mts.work.shouldNotify
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ExpiryReminderTest {
    private fun item(id: String, expiresAt: String?) = PantryItem(
        id = id,
        ingredientId = "ing-$id",
        nameId = "bahan $id",
        nameEn = "item $id",
        category = Category("other", "Lainnya", "Other"),
        expiresAt = expiresAt,
    )

    @Test
    fun groupsByDateIncludingAlreadyExpired() {
        val digest = expiryDigest(
            listOf(
                item("old", "2026-12-10"),
                item("now", "2026-12-15"),
                item("edge", "2026-12-18"),
                item("later", "2026-12-19"),
                item("undated", null),
            ),
            todayIso = "2026-12-15",
            soonDays = 3,
        )
        assertEquals(listOf("old"), digest.expired.map { it.id })
        assertEquals(listOf("now"), digest.today.map { it.id })
        assertEquals(listOf("edge"), digest.soon.map { it.id })
    }

    @Test
    fun signatureChangesWhenAnItemBecomesMoreUrgent() {
        val items = listOf(item("a", "2026-12-16"))
        val yesterday = expiryDigest(items, "2026-12-15", 3).signature
        val today = expiryDigest(items, "2026-12-16", 3).signature
        assertTrue(yesterday != today)
        assertEquals(today, expiryDigest(items, "2026-12-16", 3).signature)
    }

    @Test
    fun sameListIsRepeatedOnlyAfterSomeDays() {
        assertTrue(shouldNotify("x", null, null, "2026-12-15"))
        assertTrue(shouldNotify("y", "x", "2026-12-15", "2026-12-15"))
        assertFalse(shouldNotify("x", "x", "2026-12-15", "2026-12-16"))
        assertFalse(shouldNotify("x", "x", "2026-12-15", "2026-12-17"))
        assertTrue(shouldNotify("x", "x", "2026-12-15", "2026-12-18"))
    }
}
