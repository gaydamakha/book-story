/*
 * Reader Dict, based on Book's Story.
 * SPDX-License-Identifier: GPL-3.0-only
 */

package ua.acclorite.book_story.data.anki

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Handler
import android.os.Looper
import com.ichi2.anki.FlashCardsContract
import com.ichi2.anki.api.AddContentApi
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class AnkiException(message: String) : Exception(message)

/**
 * Sends notes to AnkiDroid through its own content provider API (no helper app, no server).
 * Needs AnkiDroid installed and its READ_WRITE_DATABASE permission granted at runtime.
 */
@Singleton
class AnkiRepository @Inject constructor(
    @ApplicationContext private val context: Context
) {

    fun isAnkiDroidInstalled(): Boolean = AddContentApi.getAnkiDroidPackageName(context) != null

    fun hasPermission(): Boolean =
        context.checkSelfPermission(AddContentApi.READ_WRITE_PERMISSION) == PackageManager.PERMISSION_GRANTED

    /** How many notes of this preset's note type already have this word. 0 if the note type doesn't exist yet. */
    suspend fun countDuplicates(preset: CardPreset, word: String): Int = withContext(Dispatchers.IO) {
        if (word.isBlank() || !isAnkiDroidInstalled() || !hasPermission()) return@withContext 0
        runCatching {
            val api = AddContentApi(context)
            val modelId = findNoteType(api, preset) ?: return@runCatching 0
            api.findDuplicateNotes(modelId, preset.values(draftOf(word)).values.first()).size
        }.getOrDefault(0)
    }

    /** Adds the note, creating the note type and the deck on first use. Returns the note id. */
    suspend fun addNote(preset: CardPreset, draft: CardDraft): Long = withContext(Dispatchers.IO) {
        if (!isAnkiDroidInstalled()) throw AnkiException("AnkiDroid isn't installed.")
        if (!hasPermission()) throw AnkiException("Reader Dict needs permission to add cards to AnkiDroid.")
        val api = AddContentApi(context)

        val modelId = findNoteType(api, preset) ?: createNoteType(api, preset)
        val fieldNames = api.getFieldList(modelId)?.toList()
            ?: throw AnkiException("Couldn't read the \"${preset.noteTypeName}\" note type.")
        val fields = fieldValues(preset, fieldNames, preset.values(draft))

        val deckName = draft.deck.trim().ifEmpty { DEFAULT_DECK }
        val deckId = findDeck(api, deckName)
            ?: api.addNewDeck(deckName)
            ?: throw AnkiException("Couldn't create the deck \"$deckName\".")

        api.addNote(modelId, deckId, fields.toTypedArray(), setOf(TAG))
            ?: throw AnkiException("AnkiDroid didn't accept the note.")
    }

    private fun findNoteType(api: AddContentApi, preset: CardPreset): Long? =
        api.getModelList(1)?.entries?.firstOrNull { it.value == preset.noteTypeName }?.key

    private fun createNoteType(api: AddContentApi, preset: CardPreset): Long = api.addNewCustomModel(
        name = preset.noteTypeName,
        fields = preset.fields.toTypedArray(),
        cards = preset.templates.map { it.name }.toTypedArray(),
        qfmt = preset.templates.map { it.front }.toTypedArray(),
        afmt = preset.templates.map { it.back }.toTypedArray(),
        css = CardPreset.CSS,
        did = null,
        sortf = null
    ) ?: throw AnkiException("Couldn't create the \"${preset.noteTypeName}\" note type in AnkiDroid.")

    private fun findDeck(api: AddContentApi, name: String): Long? =
        api.deckList?.entries?.firstOrNull { it.value.equals(name, ignoreCase = true) }?.key

    /**
     * Puts each value into the field with the same name. A note type the reader made by hand
     * may name its fields differently; then the preset's fields are used in order.
     */
    private fun fieldValues(
        preset: CardPreset,
        fieldNames: List<String>,
        values: Map<String, String>
    ): List<String> {
        val byName = fieldNames.map { name ->
            values.entries.firstOrNull { it.key.equals(name.trim(), ignoreCase = true) }?.value
        }
        if (byName.any { it != null }) return byName.map { it.orEmpty() }
        if (fieldNames.size < preset.fields.size) {
            throw AnkiException(
                "The note type \"${preset.noteTypeName}\" in AnkiDroid has ${fieldNames.size} fields, " +
                        "expected ${preset.fields.joinToString()}."
            )
        }
        return fieldNames.indices.map { i -> preset.fields.getOrNull(i)?.let { values[it] }.orEmpty() }
    }

    private fun draftOf(word: String) = CardDraft(
        word = word, meaning = "", translation = "", context = "", selection = "",
        note = "", bookTitle = "", deck = ""
    )

    companion object {
        /**
         * Opens AnkiDroid's card browser filtered to this note, one tap away from its editor.
         * AnkiDroid offers its browser as a "process text" target, which is the only public entry
         * point that accepts a search. Falls back to opening AnkiDroid.
         */
        /**
         * Opens AnkiDroid's card browser on the note. The browser searches only its current deck,
         * which (until the user picks another deck there) is AnkiDroid's selected deck, so the
         * note's deck is selected first.
         */
        fun openNote(context: Context, noteId: Long, deckName: String) {
            val app = context.applicationContext
            Thread {
                runCatching { selectDeck(app, deckName) }
                Handler(Looper.getMainLooper()).post { startBrowser(context, noteId) }
            }.start()
        }

        private fun selectDeck(context: Context, deckName: String) {
            val deckId = AddContentApi(context).deckList?.entries
                ?.firstOrNull { it.value.equals(deckName, ignoreCase = true) }?.key ?: return
            val values = ContentValues().apply { put(FlashCardsContract.Deck.DECK_ID, deckId) }
            context.contentResolver.update(FlashCardsContract.Deck.CONTENT_SELECTED_URI, values, null, null)
        }

        private fun startBrowser(context: Context, noteId: Long) {
            val pkg = AddContentApi.getAnkiDroidPackageName(context) ?: return
            val pm = context.packageManager
            // Newer AnkiDroid: the card browser deep link, always available.
            val deepLink = Intent(
                Intent.ACTION_VIEW,
                Uri.parse("anki://x-callback-url/browser?search=" + Uri.encode("nid:$noteId"))
            ).setPackage(pkg)
            // Older AnkiDroid: the "Card Browser" text menu entry, if the user turned it on.
            val query = Intent(Intent.ACTION_PROCESS_TEXT).setType("text/plain").setPackage(pkg)
            @Suppress("DEPRECATION")
            val browser = pm.queryIntentActivities(query, 0)
                .firstOrNull { it.activityInfo.name.contains("CardBrowser", ignoreCase = true) }
            val processText = browser?.let {
                Intent(Intent.ACTION_PROCESS_TEXT)
                    .setType("text/plain")
                    .setClassName(it.activityInfo.packageName, it.activityInfo.name)
                    .putExtra(Intent.EXTRA_PROCESS_TEXT, "nid:$noteId")
                    .putExtra(Intent.EXTRA_PROCESS_TEXT_READONLY, true)
            }
            @Suppress("DEPRECATION")
            val intent = when {
                pm.resolveActivity(deepLink, 0) != null -> deepLink
                processText != null -> processText
                else -> pm.getLaunchIntentForPackage(pkg) ?: return
            }
            runCatching { context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
        }

        const val DEFAULT_DECK = "Reader Dict"
        const val TAG = "reader_dict"

        /** Deck for a book: "Parent::Book title", or just the book title when there is no parent. */
        fun deckFor(bookTitle: String, perBook: Boolean, deckSetting: String): String {
            val base = deckSetting.trim()
            if (!perBook) return base.ifEmpty { DEFAULT_DECK }
            // "::" separates subdecks in Anki, so it can't appear inside a book title.
            val title = bookTitle.replace("::", ":").trim().ifEmpty { DEFAULT_DECK }
            return if (base.isEmpty()) title else "$base::$title"
        }
    }
}
