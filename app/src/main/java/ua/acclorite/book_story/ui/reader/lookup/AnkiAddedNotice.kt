/*
 * Reader Dict, based on Book's Story.
 * SPDX-License-Identifier: GPL-3.0-only
 */

package ua.acclorite.book_story.ui.reader.lookup

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties
import kotlinx.coroutines.delay
import ua.acclorite.book_story.R
import ua.acclorite.book_story.data.anki.AnkiNotice
import ua.acclorite.book_story.data.anki.AnkiRepository

/**
 * Small notice at the bottom of the reader after a word was pushed to AnkiDroid.
 * Tapping it opens the new note in AnkiDroid; it hides by itself after a few seconds.
 */
@Composable
fun AnkiAddedNotice() {
    val added = AnkiNotice.current.value ?: return
    val context = LocalContext.current

    LaunchedEffect(added.id) {
        delay(8_000)
        AnkiNotice.dismiss(added.id)
    }

    Popup(
        alignment = Alignment.BottomCenter,
        onDismissRequest = { AnkiNotice.dismiss(added.id) },
        properties = PopupProperties(focusable = false)
    ) {
        Surface(
            shape = RoundedCornerShape(14.dp),
            color = MaterialTheme.colorScheme.inverseSurface,
            contentColor = MaterialTheme.colorScheme.inverseOnSurface,
            shadowElevation = 6.dp,
            modifier = Modifier
                .navigationBarsPadding()
                .padding(horizontal = 16.dp, vertical = 24.dp)
                .fillMaxWidth()
                .clickable {
                    AnkiNotice.dismiss(added.id)
                    AnkiRepository.openNote(context, added.noteId, added.deck)
                }
        ) {
            Row(
                Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    Icons.Default.CheckCircle, contentDescription = null,
                    tint = MaterialTheme.colorScheme.inversePrimary
                )
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        stringResource(R.string.anki_added_word, added.word, added.deck),
                        style = MaterialTheme.typography.bodyMedium,
                        maxLines = 2, overflow = TextOverflow.Ellipsis
                    )
                    if (added.duplicates > 0) {
                        Text(
                            stringResource(R.string.anki_added_duplicate, added.duplicates),
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                }
                Spacer(Modifier.width(12.dp))
                Text(
                    stringResource(R.string.anki_edit),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.inversePrimary
                )
            }
        }
    }
}
