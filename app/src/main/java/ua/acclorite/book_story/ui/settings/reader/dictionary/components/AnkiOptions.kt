/*
 * Reader Dict, based on Book's Story.
 * SPDX-License-Identifier: GPL-3.0-only
 */

package ua.acclorite.book_story.ui.settings.reader.dictionary.components

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import ua.acclorite.book_story.R
import ua.acclorite.book_story.data.anki.CardPreset
import ua.acclorite.book_story.ui.common.components.settings.ChipsWithTitle
import ua.acclorite.book_story.ui.common.components.settings.SwitchWithTitle
import ua.acclorite.book_story.ui.common.helpers.LocalSettings
import ua.acclorite.book_story.ui.common.model.ListItem

@Composable
fun AnkiPresetOption() {
    val settings = LocalSettings.current
    val selected = settings.ankiPreset.value

    Column {
        ChipsWithTitle(
            title = stringResource(R.string.anki_preset_option),
            chips = CardPreset.entries.map { preset ->
                ListItem(
                    item = preset,
                    title = stringResource(preset.title),
                    selected = preset == selected
                )
            },
            onClick = { settings.ankiPreset.update(it) }
        )
        Text(
            text = stringResource(selected.description) + "\n" +
                    stringResource(R.string.anki_preset_note_type, selected.noteTypeName),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 18.dp)
        )
    }
}

@Composable
fun AnkiDeckPerBookOption() {
    val settings = LocalSettings.current

    SwitchWithTitle(
        selected = settings.ankiDeckPerBook.value,
        title = stringResource(R.string.anki_deck_per_book_option),
        description = stringResource(R.string.anki_deck_per_book_option_desc),
        onClick = { settings.ankiDeckPerBook.update(!settings.ankiDeckPerBook.lastValue) }
    )
}

@Composable
fun AnkiDeckOption() {
    val settings = LocalSettings.current
    val perBook = settings.ankiDeckPerBook.value

    TextSettingField(
        setting = settings.ankiDeck,
        title = stringResource(if (perBook) R.string.anki_parent_deck_option else R.string.anki_deck_option),
        description = stringResource(
            if (perBook) R.string.anki_parent_deck_option_desc else R.string.anki_deck_option_desc
        ),
        secret = false,
        keyboardType = KeyboardType.Text
    )
}
