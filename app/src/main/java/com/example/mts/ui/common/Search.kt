package com.example.mts.ui.common

import kotlin.math.abs
import kotlin.math.min

/*
 * Typo-tolerant search, the same rules as the backend's lib/fuzzy.ts, so that
 * "telor" still finds "Telur" in lists filtered on the phone.
 */

/** Typos allowed for a word of this length: none for very short words. */
internal fun typoAllowance(length: Int): Int = when {
    length < 4 -> 0
    length < 8 -> 1
    else -> 2
}

/** Edit distance counting a swap of two neighbouring letters as one edit; stops early once past [max]. */
internal fun editDistance(a: String, b: String, max: Int = Int.MAX_VALUE): Int {
    if (a == b) return 0
    if (abs(a.length - b.length) > max) return max + 1
    var prevPrev = IntArray(0)
    var prev = IntArray(b.length + 1) { it }
    for (i in 1..a.length) {
        val row = IntArray(b.length + 1)
        row[0] = i
        var rowMin = i
        for (j in 1..b.length) {
            val cost = if (a[i - 1] == b[j - 1]) 0 else 1
            var value = min(min(prev[j] + 1, row[j - 1] + 1), prev[j - 1] + cost)
            if (i > 1 && j > 1 && a[i - 1] == b[j - 2] && a[i - 2] == b[j - 1]) {
                value = min(value, prevPrev[j - 2] + 1)
            }
            row[j] = value
            rowMin = min(rowMin, value)
        }
        if (rowMin > max) return max + 1
        prevPrev = prev
        prev = row
    }
    return prev[b.length]
}

/** Whether a typed word matches a word of the text, allowing typos and unfinished words. */
internal fun wordMatches(word: String, typed: String): Boolean {
    if (word.startsWith(typed)) return true
    val allowed = typoAllowance(typed.length)
    if (allowed == 0) return false
    if (editDistance(word, typed, allowed) <= allowed) return true
    if (word.length <= typed.length) return false
    return (typed.length - 1..typed.length + 1).any { length ->
        length in 1 until word.length && editDistance(word.take(length), typed, allowed) <= allowed
    }
}

private val separators = Regex("[^\\p{L}\\p{N}]+")

private fun words(text: String) = text.lowercase().split(separators).filter { it.isNotEmpty() }

/** Every typed word appears in [text], exactly or with a small typo. An empty query matches everything. */
fun matchesSearch(text: String, query: String): Boolean {
    val haystack = text.lowercase()
    val textWords = words(haystack)
    return words(query).all { typed -> typed in haystack || textWords.any { wordMatches(it, typed) } }
}
