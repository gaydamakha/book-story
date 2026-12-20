/*
 * Book's Story — free and open-source Material You eBook reader.
 * Copyright (C) 2024-2026 Acclorite
 * SPDX-License-Identifier: GPL-3.0-only
 */

package ua.acclorite.book_story.ui.settings.reader.reading_mode.components

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import ua.acclorite.book_story.R
import ua.acclorite.book_story.presentation.reader.model.ReaderLayout
import ua.acclorite.book_story.ui.common.components.settings.SegmentedButtonWithTitle
import ua.acclorite.book_story.ui.common.helpers.LocalSettings
import ua.acclorite.book_story.ui.common.model.ListItem
import ua.acclorite.book_story.ui.theme.ExpandingTransition

@Composable
fun ReaderLayoutOption() {
    val settings = LocalSettings.current

    // With "Page turns only" on, the reader is always paged, so the layout choice is hidden.
    ExpandingTransition(visible = !settings.pageTurnsOnly.value) {
    SegmentedButtonWithTitle(
        title = stringResource(id = R.string.layout_option),
        buttons = ReaderLayout.entries.map { item ->
            ListItem(
                item = item,
                title = stringResource(id = item.title),
                selected = item == settings.readerLayout.value
            )
        },
        onClick = { item ->
            settings.readerLayout.update(item)
        }
    )
    }
}
