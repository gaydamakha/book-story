/*
 * Reader Dict, based on Book's Story.
 * SPDX-License-Identifier: GPL-3.0-only
 */

package ua.acclorite.book_story.presentation.reader.lookup

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import ua.acclorite.book_story.data.ai.AiExplainer
import ua.acclorite.book_story.data.anki.AnkiNotice
import ua.acclorite.book_story.data.anki.AnkiRepository
import ua.acclorite.book_story.data.anki.CardDraft
import ua.acclorite.book_story.data.anki.CardPreset
import ua.acclorite.book_story.data.ai.AiExplanation
import ua.acclorite.book_story.data.dictionary.DictEntry
import ua.acclorite.book_story.data.dictionary.DictionaryRepository
import ua.acclorite.book_story.data.dictionary.LookupRequest
import javax.inject.Inject

@Immutable
data class SelectedSense(val entryIndex: Int, val senseIndex: Int) {
    companion object {
        /** The AI explanation is selected instead of a dictionary sense. */
        val AI = SelectedSense(-1, 0)
    }
}

enum class AnkiReadiness { NOT_INSTALLED, NO_PERMISSION, READY }

@Immutable
data class LookupState(
    val request: LookupRequest? = null,
    val query: String = "",
    val installed: Boolean = false,
    val downloading: Boolean = false,
    val downloadProgress: Float = 0f,
    val downloadError: String? = null,
    val searching: Boolean = false,
    val entries: List<DictEntry> = emptyList(),
    val selected: SelectedSense? = null,
    val aiLoading: Boolean = false,
    val aiResult: AiExplanation? = null,
    val aiError: String? = null,
    val ankiSending: Boolean = false,
    val ankiError: String? = null,
    /** The note was added; the popup closes and the reader shows a notice. */
    val ankiDone: Boolean = false
)

@HiltViewModel
class LookupModel @Inject constructor(
    private val dictionary: DictionaryRepository,
    private val aiExplainer: AiExplainer,
    private val anki: AnkiRepository
) : ViewModel() {

    private val _state = MutableStateFlow(LookupState())
    val state = _state.asStateFlow()

    private var searchJob: Job? = null
    private var aiJob: Job? = null

    fun start(request: LookupRequest) {
        if (_state.value.request?.requestId == request.requestId) return
        aiJob?.cancel()
        _state.update {
            LookupState(
                request = request,
                query = request.text.trim(),
                installed = dictionary.isInstalled(),
                downloading = it.downloading,
                downloadProgress = it.downloadProgress
            )
        }
        search(request.text)
    }

    /** Re-run the lookup with edited text, e.g. the base form or a whole expression. */
    fun search(text: String) {
        _state.update { it.copy(query = text, selected = null) }
        if (!_state.value.installed) return
        searchJob?.cancel()
        searchJob = viewModelScope.launch {
            _state.update { it.copy(searching = true) }
            val entries = runCatching { dictionary.lookup(text) }.getOrDefault(emptyList())
            _state.update {
                it.copy(
                    searching = false,
                    entries = entries,
                    // Preselect the first sense; the reader can tap another one.
                    selected = if (entries.isNotEmpty()) SelectedSense(0, 0) else null
                )
            }
        }
    }

    fun select(sense: SelectedSense) {
        _state.update { it.copy(selected = sense) }
    }

    /** Ask Claude for the sense used in this sentence. Only reachable when an API key is set. */
    fun explainWithAi(apiKey: String, language: String) {
        val request = _state.value.request ?: return
        if (apiKey.isBlank() || _state.value.aiLoading) return
        val selection = _state.value.query.ifBlank { request.text }.trim()
        aiJob = viewModelScope.launch {
            _state.update { it.copy(aiLoading = true, aiError = null, aiResult = null) }
            val result = runCatching {
                aiExplainer.explain(
                    apiKey = apiKey,
                    selection = selection,
                    sentence = request.sentence,
                    bookTitle = request.bookTitle,
                    language = language
                )
            }
            result.exceptionOrNull()?.let { if (it is CancellationException) throw it }
            _state.update {
                it.copy(
                    aiLoading = false,
                    aiResult = result.getOrNull(),
                    // The AI answer is about this very sentence, so it's the best default for the card.
                    selected = if (result.isSuccess) SelectedSense.AI else it.selected,
                    aiError = result.exceptionOrNull()?.let { e -> e.message ?: e.toString() }
                )
            }
        }
    }

    fun ankiReadiness(): AnkiReadiness = when {
        !anki.isAnkiDroidInstalled() -> AnkiReadiness.NOT_INSTALLED
        !anki.hasPermission() -> AnkiReadiness.NO_PERMISSION
        else -> AnkiReadiness.READY
    }

    private fun buildDraft(deckPerBook: Boolean, deckSetting: String): CardDraft? {
        val state = _state.value
        val request = state.request ?: return null
        val ai = state.aiResult
        val selected = state.selected
        val useAi = selected == SelectedSense.AI && ai != null
        val entry = selected?.let { state.entries.getOrNull(it.entryIndex) }
        val sense = selected?.let { sel -> entry?.senses?.getOrNull(sel.senseIndex) }

        return CardDraft(
            word = when {
                useAi -> ai!!.lemma
                entry != null -> entry.word
                else -> state.query.trim()
            }.trim(),
            meaning = when {
                useAi -> ai!!.meaning
                sense != null -> sense.gloss
                else -> ""
            },
            translation = ai?.translation.orEmpty(),
            context = request.sentence,
            selection = request.text.trim(),
            note = if (useAi) ai!!.note else "",
            bookTitle = request.bookTitle,
            deck = AnkiRepository.deckFor(request.bookTitle, deckPerBook, deckSetting)
        )
    }

    fun ankiFailed(message: String) {
        _state.update { it.copy(ankiSending = false, ankiError = message) }
    }

    /**
     * One tap: push the chosen sense straight to AnkiDroid. A small notice at the bottom of the
     * reader confirms it and opens the note in AnkiDroid when tapped.
     */
    fun addToAnki(preset: CardPreset, deckPerBook: Boolean, deckSetting: String) {
        if (_state.value.ankiSending) return
        val draft = buildDraft(deckPerBook, deckSetting) ?: return
        if (draft.word.isBlank()) return
        viewModelScope.launch {
            _state.update { it.copy(ankiSending = true, ankiError = null) }
            val result = runCatching {
                val duplicates = anki.countDuplicates(preset, draft.word)
                anki.addNote(preset, draft) to duplicates
            }
            result.exceptionOrNull()?.let { if (it is CancellationException) throw it }
            result.onSuccess { (noteId, duplicates) ->
                AnkiNotice.show(word = draft.word, deck = draft.deck, noteId = noteId, duplicates = duplicates)
                _state.update { it.copy(ankiSending = false, ankiDone = true) }
            }.onFailure { e ->
                _state.update { it.copy(ankiSending = false, ankiError = e.message ?: e.toString()) }
            }
        }
    }

    fun download() {
        if (_state.value.downloading) return
        viewModelScope.launch {
            _state.update { it.copy(downloading = true, downloadError = null, downloadProgress = 0f) }
            val result = runCatching {
                dictionary.download { progress ->
                    _state.update { it.copy(downloadProgress = progress) }
                }
            }
            _state.update {
                it.copy(
                    downloading = false,
                    installed = dictionary.isInstalled(),
                    downloadError = result.exceptionOrNull()?.let { e -> e.message ?: e.toString() }
                )
            }
            if (result.isSuccess) search(_state.value.query)
        }
    }
}
