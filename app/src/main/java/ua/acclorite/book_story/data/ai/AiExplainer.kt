/*
 * Reader Dict, based on Book's Story.
 * SPDX-License-Identifier: GPL-3.0-only
 */

package ua.acclorite.book_story.data.ai

import com.anthropic.client.AnthropicClient
import com.anthropic.client.okhttp.AnthropicOkHttpClient
import com.anthropic.core.JsonValue
import com.anthropic.errors.AnthropicIoException
import com.anthropic.errors.AnthropicServiceException
import com.anthropic.errors.UnauthorizedException
import com.anthropic.models.beta.AnthropicBeta
import com.anthropic.models.beta.messages.BetaJsonOutputFormat
import com.anthropic.models.beta.messages.BetaOutputConfig
import com.anthropic.models.beta.messages.BetaStopReason
import com.anthropic.models.beta.messages.MessageCreateParams
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.jvm.optionals.getOrNull

/** What Claude says about a selection, shaped like the back of a flashcard. */
data class AiExplanation(
    /** Dictionary form of the word or whole expression, e.g. "come up with". */
    val lemma: String,
    /** word, phrasal verb, idiom, expression, name or term. */
    val kind: String,
    /** English definition of the sense used in this sentence only. */
    val meaning: String,
    /** Translation of that sense, in the reader's language. */
    val translation: String,
    /** Optional one-line note on register, domain or a pitfall. */
    val note: String = ""
)

class AiExplainException(message: String) : Exception(message)

/**
 * "Explain with AI": asks Claude which sense of the selection the sentence uses.
 * Only called when the reader set an API key; everything else in the app works offline.
 */
@Singleton
class AiExplainer @Inject constructor() {

    @Volatile
    private var cached: Pair<String, AnthropicClient>? = null

    private fun client(apiKey: String): AnthropicClient {
        cached?.let { (key, client) -> if (key == apiKey) return client }
        val client = AnthropicOkHttpClient.builder().apiKey(apiKey).build()
        cached?.second?.close()
        cached = apiKey to client
        return client
    }

    suspend fun explain(
        apiKey: String,
        selection: String,
        sentence: String,
        bookTitle: String,
        language: String
    ): AiExplanation = withContext(Dispatchers.IO) {
        val params = MessageCreateParams.builder()
            .model(MODEL)
            .maxTokens(4096L)
            .system(systemPrompt(language.ifBlank { "Russian" }))
            .addUserMessage(
                buildString {
                    if (bookTitle.isNotBlank()) append("Book: ").append(bookTitle).append('\n')
                    append("Sentence: ").append(sentence.ifBlank { selection }).append('\n')
                    append("Selected: ").append(selection)
                }
            )
            .outputConfig(
                BetaOutputConfig.builder()
                    // Short answer; low effort keeps the popup fast.
                    .effort(BetaOutputConfig.Effort.LOW)
                    .format(OUTPUT_FORMAT)
                    .build()
            )
            // If a safety classifier declines, let the API retry on a fallback model.
            .addBeta(AnthropicBeta.SERVER_SIDE_FALLBACK_2026_07_01)
            .fallbacksDefault()
            .build()

        val response = try {
            client(apiKey).beta().messages().create(params)
        } catch (e: UnauthorizedException) {
            throw AiExplainException("The API key was rejected. Check it in Settings > Reader > Dictionary.")
        } catch (e: AnthropicIoException) {
            throw AiExplainException("No connection. Explain with AI needs the internet.")
        } catch (e: AnthropicServiceException) {
            throw AiExplainException(e.message ?: "Claude API error (${e.statusCode()})")
        }

        when (response.stopReason().getOrNull()) {
            BetaStopReason.REFUSAL -> throw AiExplainException("Claude declined to explain this passage.")
            BetaStopReason.MAX_TOKENS -> throw AiExplainException("The answer was cut off. Try a shorter selection.")
            else -> Unit
        }

        val text = response.content()
            .mapNotNull { it.text().getOrNull()?.text() }
            .joinToString("")
        runCatching {
            val obj = Json.parseToJsonElement(text).jsonObject
            fun field(name: String) = obj[name]?.jsonPrimitive?.content.orEmpty().trim()
            AiExplanation(
                lemma = field("lemma"),
                kind = field("kind"),
                meaning = field("meaning"),
                translation = field("translation"),
                note = field("note")
            ).also { require(it.lemma.isNotEmpty() && it.meaning.isNotEmpty()) }
        }.getOrElse { throw AiExplainException("Couldn't read Claude's answer.") }
    }

    companion object {
        const val MODEL = "claude-opus-5-5"

        private fun systemPrompt(language: String) = """
            You help an advanced English learner whose native language is $language understand words while reading a book.
            You get the text the reader selected and the sentence it came from. The answer goes on a flashcard, so it must fit this sentence only.

            Decide which unit the reader needs. If the selection is part of a phrasal verb, idiom or fixed expression in this sentence, explain the whole expression, not the single word. If the selection is longer than needed, narrow it to the unit that carries the meaning.

            - lemma: the dictionary form of that unit: infinitive for verbs, singular for nouns, the canonical form of an expression (for example "come up with", "a far cry from").
            - kind: one of word, phrasal verb, idiom, expression, name, term.
            - meaning: one learner's-dictionary definition in English of the sense used in this sentence, under 25 words, without repeating the lemma. For a technical term, define it as the field uses it.
            - translation: the best $language translation of that sense, as you would write it on a flashcard: a word or a short phrase, at most two alternatives separated by a comma.
            - note: at most one short sentence on register, domain or a trap (a false friend, a word that looks like another), or an empty string when there is nothing useful to add.
        """.trimIndent()

        private fun stringProp(description: String) = mapOf("type" to "string", "description" to description)

        private val OUTPUT_FORMAT: BetaJsonOutputFormat = BetaJsonOutputFormat.builder()
            .type(JsonValue.from("json_schema"))
            .schema(
                BetaJsonOutputFormat.Schema.builder()
                    .putAdditionalProperty("type", JsonValue.from("object"))
                    .putAdditionalProperty(
                        "properties", JsonValue.from(
                            mapOf(
                                "lemma" to stringProp("Dictionary form of the word or expression"),
                                "kind" to mapOf(
                                    "type" to "string",
                                    "enum" to listOf("word", "phrasal verb", "idiom", "expression", "name", "term")
                                ),
                                "meaning" to stringProp("English definition of the sense used in the sentence"),
                                "translation" to stringProp("Translation of that sense"),
                                "note" to stringProp("Optional short note, or empty")
                            )
                        )
                    )
                    .putAdditionalProperty(
                        "required",
                        JsonValue.from(listOf("lemma", "kind", "meaning", "translation", "note"))
                    )
                    .putAdditionalProperty("additionalProperties", JsonValue.from(false))
                    .build()
            )
            .build()
    }
}
