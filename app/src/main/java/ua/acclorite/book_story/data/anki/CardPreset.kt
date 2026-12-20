/*
 * Reader Dict, based on Book's Story.
 * SPDX-License-Identifier: GPL-3.0-only
 */

package ua.acclorite.book_story.data.anki

import androidx.annotation.StringRes
import ua.acclorite.book_story.R

/** What the reader confirmed in the popup, before it becomes an AnkiDroid note. */
data class CardDraft(
    /** Base form of the word or expression. */
    val word: String,
    /** The sense that fits the sentence (dictionary or AI). */
    val meaning: String,
    /** Optional translation (from AI, or typed by the reader). */
    val translation: String,
    /** The book sentence. */
    val context: String,
    /** The text that was selected in the book, to highlight it in [context]. */
    val selection: String,
    val note: String,
    val bookTitle: String,
    val deck: String
)

class CardTemplate(val name: String, val front: String, val back: String)

/**
 * Card layouts for learning words in context. Each preset is a note type in AnkiDroid,
 * created on first use if it doesn't exist yet. The first field is the word, which is what
 * AnkiDroid's duplicate check compares.
 */
enum class CardPreset(
    @StringRes val title: Int,
    @StringRes val description: Int,
    val noteTypeName: String,
    val fields: List<String>,
    val templates: List<CardTemplate>
) {
    /** Front = word, Back = meaning (+ translation), Context = sentence. Matches a hand-made "Basic with context". */
    BASIC_WITH_CONTEXT(
        title = R.string.card_preset_basic_context,
        description = R.string.card_preset_basic_context_desc,
        noteTypeName = "Basic with context",
        fields = listOf("Front", "Back", "Context"),
        templates = listOf(
            CardTemplate(
                name = "Card 1",
                front = "<div class=\"word\">{{Front}}</div>\n" +
                        "{{#Context}}<div class=\"context\">{{Context}}</div>{{/Context}}",
                back = "{{FrontSide}}\n<hr id=\"answer\">\n<div class=\"meaning\">{{Back}}</div>"
            )
        )
    ),

    /** Recognition: see the word in its sentence, recall the meaning. */
    WORD_TO_MEANING(
        title = R.string.card_preset_word_meaning,
        description = R.string.card_preset_word_meaning_desc,
        noteTypeName = "Reader Dict: word → meaning",
        fields = FIELDS,
        templates = listOf(RECOGNITION)
    ),

    /** Recall: see the meaning, produce the word. */
    MEANING_TO_WORD(
        title = R.string.card_preset_meaning_word,
        description = R.string.card_preset_meaning_word_desc,
        noteTypeName = "Reader Dict: meaning → word",
        fields = FIELDS,
        templates = listOf(RECALL)
    ),

    /** Fill the gap in the book sentence. */
    FILL_THE_GAP(
        title = R.string.card_preset_gap,
        description = R.string.card_preset_gap_desc,
        noteTypeName = "Reader Dict: fill the gap",
        fields = FIELDS,
        templates = listOf(
            CardTemplate(
                name = "Gap",
                front = "<div class=\"context\">{{Gapped}}</div>\n" +
                        "<div class=\"hint\">{{Meaning}}</div>",
                back = "{{FrontSide}}\n<hr id=\"answer\">\n<div class=\"word\">{{Word}}</div>\n" +
                        "<div class=\"context\">{{Context}}</div>\n" + EXTRAS
            )
        )
    ),

    /** Two cards per word: recognition and recall. */
    BOTH_DIRECTIONS(
        title = R.string.card_preset_both,
        description = R.string.card_preset_both_desc,
        noteTypeName = "Reader Dict: both directions",
        fields = FIELDS,
        templates = listOf(RECOGNITION, RECALL)
    );

    /** Field values for this preset, by field name. */
    fun values(draft: CardDraft): Map<String, String> {
        val context = highlight(draft.context, draft.selection)
        return when (this) {
            BASIC_WITH_CONTEXT -> mapOf(
                "Front" to draft.word.escapeHtml(),
                "Back" to listOf(draft.meaning, draft.translation)
                    .filter { it.isNotBlank() }
                    .joinToString("<br>") { it.escapeHtml() },
                "Context" to context
            )

            else -> mapOf(
                "Word" to draft.word.escapeHtml(),
                "Meaning" to draft.meaning.escapeHtml(),
                "Translation" to draft.translation.escapeHtml(),
                "Context" to context,
                "Gapped" to gap(draft.context, draft.selection),
                "Note" to draft.note.escapeHtml(),
                "Book" to draft.bookTitle.escapeHtml()
            )
        }
    }

    companion object {
        val DEFAULT = BASIC_WITH_CONTEXT

        const val CSS = """.card { font-family: sans-serif; font-size: 20px; text-align: center; color: black; background-color: white; }
.nightMode .card, .night_mode .card { color: #eee; background-color: #222; }
.word { font-size: 28px; font-weight: bold; }
.context { font-style: italic; margin-top: 14px; color: #555; }
.nightMode .context, .night_mode .context { color: #bbb; }
.context b { font-style: normal; color: #1565c0; }
.nightMode .context b, .night_mode .context b { color: #90caf9; }
.meaning { margin-top: 10px; }
.translation { margin-top: 8px; font-weight: bold; }
.hint, .note, .book { margin-top: 10px; font-size: 15px; color: #777; }"""
    }
}

private val FIELDS = listOf("Word", "Meaning", "Translation", "Context", "Gapped", "Note", "Book")

private const val EXTRAS = "{{#Translation}}<div class=\"translation\">{{Translation}}</div>{{/Translation}}\n" +
        "{{#Note}}<div class=\"note\">{{Note}}</div>{{/Note}}\n" +
        "{{#Book}}<div class=\"book\">{{Book}}</div>{{/Book}}"

private val RECOGNITION = CardTemplate(
    name = "Recognition",
    front = "<div class=\"word\">{{Word}}</div>\n" +
            "{{#Context}}<div class=\"context\">{{Context}}</div>{{/Context}}",
    back = "{{FrontSide}}\n<hr id=\"answer\">\n<div class=\"meaning\">{{Meaning}}</div>\n$EXTRAS"
)

private val RECALL = CardTemplate(
    name = "Recall",
    front = "<div class=\"meaning\">{{Meaning}}</div>\n" +
            "{{#Translation}}<div class=\"translation\">{{Translation}}</div>{{/Translation}}",
    back = "{{FrontSide}}\n<hr id=\"answer\">\n<div class=\"word\">{{Word}}</div>\n" +
            "{{#Context}}<div class=\"context\">{{Context}}</div>{{/Context}}\n" +
            "{{#Note}}<div class=\"note\">{{Note}}</div>{{/Note}}"
)

private fun String.escapeHtml(): String = this
    .replace("&", "&amp;")
    .replace("<", "&lt;")
    .replace(">", "&gt;")
    .replace("\"", "&quot;")
    .replace("\n", "<br>")

/** The sentence with the selected text in bold. */
private fun highlight(sentence: String, selection: String): String {
    val at = if (selection.isBlank()) -1 else sentence.indexOf(selection.trim(), ignoreCase = true)
    if (at < 0) return sentence.escapeHtml()
    val end = at + selection.trim().length
    return sentence.substring(0, at).escapeHtml() +
            "<b>" + sentence.substring(at, end).escapeHtml() + "</b>" +
            sentence.substring(end).escapeHtml()
}

/** The sentence with the selected text replaced by a gap. */
private fun gap(sentence: String, selection: String): String {
    val at = if (selection.isBlank()) -1 else sentence.indexOf(selection.trim(), ignoreCase = true)
    if (at < 0) return ""
    val end = at + selection.trim().length
    return sentence.substring(0, at).escapeHtml() + "<b>_____</b>" + sentence.substring(end).escapeHtml()
}
