package com.example.mts

import com.example.mts.ui.common.editDistance
import com.example.mts.ui.common.matchesSearch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SearchTest {
    @Test
    fun `counts substitutions, insertions and swapped letters as one edit`() {
        assertEquals(1, editDistance("telor", "telur"))
        assertEquals(1, editDistance("bawang", "bwang"))
        assertEquals(1, editDistance("tomat", "tomta"))
    }

    @Test
    fun `finds names despite small typos and unfinished words`() {
        assertTrue(matchesSearch("Telur egg", "telor"))
        assertTrue(matchesSearch("Telur egg", "telo"))
        assertTrue(matchesSearch("Bawang Merah shallot", "bawnag"))
        assertTrue(matchesSearch("Telur egg", ""))
        assertFalse(matchesSearch("Telur egg", "tahu"))
    }

    @Test
    fun `short words must match exactly`() {
        assertTrue(matchesSearch("Garam salt", "gar"))
        assertFalse(matchesSearch("Nasi rice", "kol"))
    }
}
