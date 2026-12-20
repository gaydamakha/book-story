/*
 * Reader Dict, based on Book's Story.
 * SPDX-License-Identifier: GPL-3.0-only
 */

package ua.acclorite.book_story.ui.reader.lookup

import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Card
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.platform.LocalContext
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
import com.ichi2.anki.api.AddContentApi
import ua.acclorite.book_story.data.ai.AiExplanation
import ua.acclorite.book_story.data.anki.CardDraft
import ua.acclorite.book_story.presentation.reader.lookup.AnkiReadiness
import ua.acclorite.book_story.data.dictionary.DictEntry
import ua.acclorite.book_story.data.dictionary.DictionaryRepository
import ua.acclorite.book_story.data.dictionary.LookupRequest
import ua.acclorite.book_story.presentation.reader.lookup.LookupModel
import ua.acclorite.book_story.presentation.reader.lookup.LookupState
import ua.acclorite.book_story.presentation.reader.lookup.SelectedSense
import ua.acclorite.book_story.ui.common.components.modal_bottom_sheet.ModalBottomSheet
import ua.acclorite.book_story.ui.common.helpers.LocalSettings

@Composable
fun LookupBottomSheet(
    request: LookupRequest,
    onDismiss: () -> Unit
) {
    val model = hiltViewModel<LookupModel>()
    val state by model.state.collectAsStateWithLifecycle()
    val settings = LocalSettings.current
    val apiKey = settings.aiApiKey.value
    val aiLanguage = settings.aiTranslationLanguage.value
    val preset = settings.ankiPreset.value
    val deckPerBook = settings.ankiDeckPerBook.value
    val deckSetting = settings.ankiDeck.value
    LaunchedEffect(request.requestId) { model.start(request) }

    val context = LocalContext.current
    val notInstalled = stringResource(R.string.anki_not_installed)
    val permissionDenied = stringResource(R.string.anki_permission_denied)
    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) model.sendCard(preset) else model.ankiFailed(permissionDenied)
    }
    val addedTo = state.ankiAddedTo
    LaunchedEffect(addedTo) {
        if (addedTo != null) {
            Toast.makeText(context, context.getString(R.string.anki_added, addedTo), Toast.LENGTH_SHORT).show()
        }
    }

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
            onDownload = model::download,
            // No key, no button: the app stays fully offline unless the reader opts in.
            onExplainWithAi = if (apiKey.isBlank()) null else {
                { model.explainWithAi(apiKey, aiLanguage) }
            },
            onAddToAnki = { model.startCard(preset, deckPerBook, deckSetting) },
            onEditDraft = { model.editDraft(it, preset) },
            onCancelCard = model::cancelCard,
            onSendCard = {
                when (model.ankiReadiness()) {
                    AnkiReadiness.READY -> model.sendCard(preset)
                    AnkiReadiness.NO_PERMISSION -> permissionLauncher.launch(AddContentApi.READ_WRITE_PERMISSION)
                    AnkiReadiness.NOT_INSTALLED -> model.ankiFailed(notInstalled)
                }
            },
            presetTitle = stringResource(preset.title)
        )
    }
}

@Composable
private fun LookupContent(
    state: LookupState,
    onSearch: (String) -> Unit,
    onSelect: (SelectedSense) -> Unit,
    onDownload: () -> Unit,
    onExplainWithAi: (() -> Unit)?,
    onAddToAnki: () -> Unit,
    onEditDraft: (CardDraft) -> Unit,
    onCancelCard: () -> Unit,
    onSendCard: () -> Unit,
    presetTitle: String
) {
    val draft = state.draft
    if (draft != null) {
        CardEditor(state, draft, presetTitle, onEditDraft, onCancelCard, onSendCard)
        return
    }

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

        Spacer(Modifier.height(10.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Button(onClick = onAddToAnki) {
                Icon(Icons.Default.Add, contentDescription = null)
                Spacer(Modifier.width(6.dp))
                Text(stringResource(R.string.anki_add))
            }
            if (state.ankiAddedTo != null) {
                Spacer(Modifier.width(10.dp))
                Icon(
                    Icons.Default.CheckCircle, contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary
                )
                Spacer(Modifier.width(4.dp))
                Text(
                    stringResource(R.string.anki_added_short),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.primary
                )
            }
        }

        if (onExplainWithAi != null) {
            Spacer(Modifier.height(10.dp))
            AiSection(state, onExplainWithAi, onSelect)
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
private fun AiSection(state: LookupState, onExplain: () -> Unit, onSelect: (SelectedSense) -> Unit) {
    val result = state.aiResult
    when {
        state.aiLoading -> Row(verticalAlignment = Alignment.CenterVertically) {
            CircularProgressIndicator(Modifier.height(20.dp).width(20.dp), strokeWidth = 2.dp)
            Spacer(Modifier.width(10.dp))
            Text(
                stringResource(R.string.ai_explaining),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        result != null -> AiResultCard(
            result = result,
            selected = state.selected == SelectedSense.AI,
            onClick = { onSelect(SelectedSense.AI) }
        )

        else -> Column {
            FilledTonalButton(onClick = onExplain) {
                Icon(Icons.Default.AutoAwesome, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.ai_explain))
            }
            state.aiError?.let {
                Text(
                    text = it,
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(top = 4.dp)
                )
            }
        }
    }
}

@Composable
private fun AiResultCard(result: AiExplanation, selected: Boolean, onClick: () -> Unit) {
    Card(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
        border = if (selected) BorderStroke(2.dp, MaterialTheme.colorScheme.tertiary) else null,
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.tertiaryContainer
        )
    ) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(verticalAlignment = Alignment.Bottom) {
                Text(result.lemma, style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.width(8.dp))
                Text(
                    result.kind, style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.tertiary
                )
                Spacer(Modifier.weight(1f))
                Icon(
                    Icons.Default.AutoAwesome, contentDescription = stringResource(R.string.ai_explain),
                    tint = MaterialTheme.colorScheme.tertiary,
                    modifier = Modifier.height(16.dp).width(16.dp)
                )
            }
            Text(result.meaning, style = MaterialTheme.typography.bodyLarge)
            Text(
                result.translation,
                style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.SemiBold)
            )
            if (result.note.isNotBlank()) {
                Text(
                    result.note,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onTertiaryContainer
                )
            }
        }
    }
}

@Composable
private fun CardEditor(
    state: LookupState,
    draft: CardDraft,
    presetTitle: String,
    onEdit: (CardDraft) -> Unit,
    onCancel: () -> Unit,
    onSend: () -> Unit
) {
    Column(
        Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 18.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text(stringResource(R.string.anki_new_card), style = MaterialTheme.typography.titleLarge)
        Text(
            stringResource(R.string.anki_card_type, presetTitle),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        OutlinedTextField(
            value = draft.word, onValueChange = { onEdit(draft.copy(word = it)) },
            label = { Text(stringResource(R.string.anki_field_word)) },
            singleLine = true, modifier = Modifier.fillMaxWidth()
        )
        if (state.duplicates > 0) {
            Text(
                stringResource(R.string.anki_duplicate, state.duplicates),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error
            )
        }
        OutlinedTextField(
            value = draft.meaning, onValueChange = { onEdit(draft.copy(meaning = it)) },
            label = { Text(stringResource(R.string.anki_field_meaning)) },
            modifier = Modifier.fillMaxWidth()
        )
        OutlinedTextField(
            value = draft.translation, onValueChange = { onEdit(draft.copy(translation = it)) },
            label = { Text(stringResource(R.string.anki_field_translation)) },
            modifier = Modifier.fillMaxWidth()
        )
        OutlinedTextField(
            value = draft.context, onValueChange = { onEdit(draft.copy(context = it)) },
            label = { Text(stringResource(R.string.anki_field_context)) },
            modifier = Modifier.fillMaxWidth()
        )
        OutlinedTextField(
            value = draft.deck, onValueChange = { onEdit(draft.copy(deck = it)) },
            label = { Text(stringResource(R.string.anki_field_deck)) },
            singleLine = true, modifier = Modifier.fillMaxWidth()
        )

        state.ankiError?.let {
            Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
        }

        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.End,
            verticalAlignment = Alignment.CenterVertically
        ) {
            TextButton(onClick = onCancel) { Text(stringResource(R.string.anki_cancel)) }
            Spacer(Modifier.width(8.dp))
            Button(
                onClick = onSend,
                enabled = !state.ankiSending && draft.word.isNotBlank()
            ) {
                if (state.ankiSending) {
                    CircularProgressIndicator(Modifier.height(18.dp).width(18.dp), strokeWidth = 2.dp)
                } else {
                    Text(stringResource(R.string.anki_send))
                }
            }
        }
        Spacer(Modifier.height(24.dp))
    }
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
