/*
 * Reader Dict, based on Book's Story.
 * SPDX-License-Identifier: GPL-3.0-only
 */

package ua.acclorite.book_story.ui.reader.lookup

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import ua.acclorite.book_story.R
import ua.acclorite.book_story.data.dictionary.DictEntry
import ua.acclorite.book_story.data.dictionary.DictionaryRepository
import ua.acclorite.book_story.data.dictionary.LookupRequest
import ua.acclorite.book_story.presentation.reader.lookup.LookupModel
import ua.acclorite.book_story.presentation.reader.lookup.LookupState
import ua.acclorite.book_story.presentation.reader.lookup.SelectedSense
import ua.acclorite.book_story.ui.common.components.modal_bottom_sheet.ModalBottomSheet

@Composable
fun LookupBottomSheet(
    request: LookupRequest,
    onDismiss: () -> Unit
) {
    val model = hiltViewModel<LookupModel>()
    val state by model.state.collectAsStateWithLifecycle()
    LaunchedEffect(request.requestId) { model.start(request) }

    ModalBottomSheet(
        modifier = Modifier
            .fillMaxWidth()
            .fillMaxHeight(0.65f),
        hasFixedHeight = true,
        onDismissRequest = onDismiss,
        sheetGesturesEnabled = true
    ) {
        LookupContent(
            state = state,
            onSearch = model::search,
            onSelect = model::select,
            onDownload = model::download
        )
    }
}

@Composable
private fun LookupContent(
    state: LookupState,
    onSearch: (String) -> Unit,
    onSelect: (SelectedSense) -> Unit,
    onDownload: () -> Unit
) {
    var query by remember(state.request?.requestId) { mutableStateOf(state.query) }
    LaunchedEffect(state.query) { query = state.query }

    Column(Modifier.fillMaxWidth().padding(horizontal = 18.dp)) {
        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
            label = { Text(stringResource(R.string.lookup_search_hint)) },
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { onSearch(query) }),
            trailingIcon = {
                IconButton(onClick = { onSearch(query) }) {
                    Icon(Icons.Default.Search, contentDescription = stringResource(R.string.lookup_search))
                }
            }
        )

        val request = state.request
        if (request != null && request.sentence.isNotBlank() && request.sentence != request.text.trim()) {
            Spacer(Modifier.height(10.dp))
            ContextSentenceText(request.sentence, request.text.trim())
        }

        Spacer(Modifier.height(12.dp))

        when {
            !state.installed -> DownloadPrompt(state, onDownload)

            state.searching -> Box(Modifier.fillMaxWidth().padding(24.dp), Alignment.Center) {
                CircularProgressIndicator()
            }

            state.entries.isEmpty() -> Text(
                text = stringResource(R.string.lookup_not_found, state.query.trim()),
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(vertical = 12.dp)
            )

            else -> LazyColumn(Modifier.fillMaxWidth()) {
                itemsIndexed(state.entries) { entryIndex, entry ->
                    EntryItem(entry, entryIndex, state.selected, onSelect)
                }
                item { Spacer(Modifier.height(24.dp)) }
            }
        }
    }
}

@Composable
private fun ContextSentenceText(sentence: String, selection: String) {
    val start = sentence.indexOf(selection, ignoreCase = true)
    Text(
        text = buildAnnotatedString {
            if (start < 0) append(sentence) else {
                append(sentence.substring(0, start))
                withStyle(SpanStyle(fontWeight = FontWeight.Bold, fontStyle = FontStyle.Normal)) {
                    append(sentence.substring(start, start + selection.length))
                }
                append(sentence.substring(start + selection.length))
            }
        },
        style = MaterialTheme.typography.bodyMedium.copy(fontStyle = FontStyle.Italic),
        color = MaterialTheme.colorScheme.onSurfaceVariant
    )
}

@Composable
private fun DownloadPrompt(state: LookupState, onDownload: () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(
            text = stringResource(R.string.lookup_download_desc, DictionaryRepository.DOWNLOAD_SIZE_MB),
            style = MaterialTheme.typography.bodyMedium
        )
        if (state.downloading) {
            LinearProgressIndicator(
                progress = { state.downloadProgress },
                modifier = Modifier.fillMaxWidth()
            )
            Text(
                text = stringResource(R.string.lookup_downloading, (state.downloadProgress * 100).toInt()),
                style = MaterialTheme.typography.bodySmall
            )
        } else {
            Button(onClick = onDownload) {
                Text(stringResource(R.string.lookup_download, DictionaryRepository.DOWNLOAD_SIZE_MB))
            }
        }
        state.downloadError?.let {
            Text(
                text = stringResource(R.string.lookup_download_failed, it),
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodySmall
            )
        }
    }
}

@Composable
private fun EntryItem(
    entry: DictEntry,
    entryIndex: Int,
    selected: SelectedSense?,
    onSelect: (SelectedSense) -> Unit
) {
    Column(Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
        Row(verticalAlignment = Alignment.Bottom) {
            Text(entry.word, style = MaterialTheme.typography.titleLarge)
            entry.partOfSpeech?.let {
                Spacer(Modifier.width(8.dp))
                Text(
                    it, style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary
                )
            }
            entry.ipa?.let {
                Spacer(Modifier.width(8.dp))
                Text(
                    it, style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        Spacer(Modifier.height(4.dp))
        entry.senses.forEachIndexed { senseIndex, sense ->
            val isSelected = selected == SelectedSense(entryIndex, senseIndex)
            Column(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(
                        if (isSelected) MaterialTheme.colorScheme.secondaryContainer
                        else MaterialTheme.colorScheme.surfaceContainerLow
                    )
                    .clickable { onSelect(SelectedSense(entryIndex, senseIndex)) }
                    .padding(horizontal = 10.dp, vertical = 6.dp)
            ) {
                Text(
                    text = buildAnnotatedString {
                        append("${senseIndex + 1}. ")
                        if (sense.labels.isNotEmpty()) {
                            withStyle(SpanStyle(color = MaterialTheme.colorScheme.tertiary, fontStyle = FontStyle.Italic)) {
                                append("(${sense.labels.joinToString(", ")}) ")
                            }
                        }
                        append(sense.gloss)
                    },
                    style = MaterialTheme.typography.bodyLarge
                )
                sense.example?.let {
                    Text(
                        text = it,
                        style = MaterialTheme.typography.bodySmall.copy(fontStyle = FontStyle.Italic),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(start = 16.dp, top = 2.dp)
                    )
                }
            }
        }
    }
}
