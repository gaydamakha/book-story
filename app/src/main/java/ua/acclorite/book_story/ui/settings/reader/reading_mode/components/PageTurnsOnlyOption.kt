/*
 * Reader Dict, based on Book's Story.
 * SPDX-License-Identifier: GPL-3.0-only
 */

package ua.acclorite.book_story.ui.settings.reader.reading_mode.components

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import ua.acclorite.book_story.R
import ua.acclorite.book_story.ui.common.components.settings.SwitchWithTitle
import ua.acclorite.book_story.ui.common.helpers.LocalSettings

@Composable
fun PageTurnsOnlyOption() {
    val settings = LocalSettings.current

    SwitchWithTitle(
        selected = settings.pageTurnsOnly.value,
        title = stringResource(id = R.string.page_turns_only_option),
        description = stringResource(id = R.string.page_turns_only_option_desc),
        onClick = {
            settings.pageTurnsOnly.update(!settings.pageTurnsOnly.lastValue)
        }
    )
}
