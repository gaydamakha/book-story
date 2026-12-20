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
import ua.acclorite.book_story.data.ai.AiExplanation
import ua.acclorite.book_story.data.dictionary.DictEntry
import ua.acclorite.book_story.data.dictionary.DictionaryRepository
import ua.acclorite.book_story.data.dictionary.LookupRequest
import javax.inject.Inject

@Immutable
data class SelectedSense(val entryIndex: Int, val senseIndex: Int)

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
    val aiError: String? = null
)

@HiltViewModel
class LookupModel @Inject constructor(
    private val dictionary: DictionaryRepository,
    private val aiExplainer: AiExplainer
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
                    aiError = result.exceptionOrNull()?.let { e -> e.message ?: e.toString() }
                )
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
