/*
 * Reader Dict, based on Book's Story.
 * SPDX-License-Identifier: GPL-3.0-only
 */

package ua.acclorite.book_story.data.anki

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.mutableStateOf

@Immutable
data class AnkiAdded(
    val word: String,
    val deck: String,
    val noteId: Long,
    /** Notes with the same word that were already in AnkiDroid. */
    val duplicates: Int,
    val id: Long = System.nanoTime()
)

/** The "Added to Anki" notice shown at the bottom of the reader after a one-tap add. */
object AnkiNotice {
    val current = mutableStateOf<AnkiAdded?>(null)

    fun show(word: String, deck: String, noteId: Long, duplicates: Int) {
        current.value = AnkiAdded(word, deck, noteId, duplicates)
    }

    fun dismiss(id: Long) {
        if (current.value?.id == id) current.value = null
    }
}
