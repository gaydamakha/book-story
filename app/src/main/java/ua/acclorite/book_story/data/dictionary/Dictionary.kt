/*
 * Reader Dict, based on Book's Story.
 * SPDX-License-Identifier: GPL-3.0-only
 */

package ua.acclorite.book_story.data.dictionary

import androidx.compose.runtime.Immutable

/** One headword from the offline dictionary, e.g. "deathbed (noun)". */
@Immutable
data class DictEntry(
    val word: String,
    val partOfSpeech: String?,
    val ipa: String?,
    val senses: List<DictSense>
)

/** One meaning of a headword, with optional labels ("figuratively") and an example. */
@Immutable
data class DictSense(
    val gloss: String,
    val labels: List<String>,
    val example: String?
)

/** What the reader asked to look up, plus the sentence it came from. */
@Immutable
data class LookupRequest(
    val text: String,
    val sentence: String,
    val bookTitle: String,
    /** Changes on every request so the same word can be looked up twice. */
    val requestId: Long = System.nanoTime()
)
