/*
 * Reader Dict, based on Book's Story.
 * SPDX-License-Identifier: GPL-3.0-only
 */

package ua.acclorite.book_story.ui.reader.paged

import android.view.KeyEvent

/**
 * Bridges hardware volume keys from the Activity to the paged reader.
 * The reader registers a handler while "Page turns only" is on; the Activity
 * forwards volume key presses to it and swallows them so the volume doesn't change.
 */
object PageTurnKeys {
    @Volatile
    var handler: ((delta: Int) -> Unit)? = null

    /** @return true when the event was consumed as a page turn. */
    fun dispatch(event: KeyEvent): Boolean {
        val current = handler ?: return false
        val delta = when (event.keyCode) {
            KeyEvent.KEYCODE_VOLUME_DOWN -> 1
            KeyEvent.KEYCODE_VOLUME_UP -> -1
            else -> return false
        }
        if (event.action == KeyEvent.ACTION_DOWN) current(delta)
        return true
    }
}
