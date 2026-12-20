/*
 * Reader Dict, based on Book's Story.
 * SPDX-License-Identifier: GPL-3.0-only
 */

package ua.acclorite.book_story.data.dictionary

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonPrimitive
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.zip.ZipInputStream
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Offline English dictionary (English Wiktionary, built by tools/dictionary).
 * Downloaded once from the project's GitHub release, then used fully offline.
 */
@Singleton
class DictionaryRepository @Inject constructor(
    @ApplicationContext private val context: Context
) {
    companion object {
        const val DOWNLOAD_URL =
            "https://github.com/gaydamakha/book-story/releases/download/dictionary-en-v1/en-dictionary.zip"
        const val DOWNLOAD_SIZE_MB = 73
        private const val DB_NAME = "en-dictionary.db"
        private const val MAX_ENTRIES = 6
    }

    private val dir get() = File(context.filesDir, "dictionary")
    private val dbFile get() = File(dir, DB_NAME)
    private val mutex = Mutex()
    private var db: SQLiteDatabase? = null

    fun isInstalled(): Boolean = dbFile.exists()

    /** Downloads and unpacks the dictionary. [onProgress] gets 0..1. */
    suspend fun download(onProgress: (Float) -> Unit) = withContext(Dispatchers.IO) {
        mutex.withLock {
            dir.mkdirs()
            val tmp = File(dir, "$DB_NAME.part")
            val connection = (URL(DOWNLOAD_URL).openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = true
                connectTimeout = 20_000
                readTimeout = 60_000
            }
            try {
                if (connection.responseCode !in 200..299) {
                    error("Download failed (HTTP ${connection.responseCode})")
                }
                val total = connection.contentLengthLong.takeIf { it > 0 }
                    ?: (DOWNLOAD_SIZE_MB * 1024L * 1024L)
                var read = 0L
                val counting = object : java.io.FilterInputStream(connection.inputStream) {
                    override fun read(b: ByteArray, off: Int, len: Int): Int =
                        super.read(b, off, len).also { n ->
                            if (n > 0) {
                                read += n
                                onProgress((read.toFloat() / total).coerceIn(0f, 1f))
                            }
                        }
                }
                ZipInputStream(counting.buffered()).use { zip ->
                    var entry = zip.nextEntry
                    while (entry != null && !entry.name.endsWith(".db")) entry = zip.nextEntry
                    requireNotNull(entry) { "Dictionary file missing in download" }
                    tmp.outputStream().use { zip.copyTo(it) }
                }
            } finally {
                connection.disconnect()
            }
            // Sanity check before replacing the installed copy.
            SQLiteDatabase.openDatabase(tmp.path, null, SQLiteDatabase.OPEN_READONLY).use {
                it.rawQuery("SELECT count(*) FROM entry", null).use { c -> c.moveToFirst() }
            }
            closeDb()
            if (!tmp.renameTo(dbFile)) error("Could not install dictionary")
            onProgress(1f)
        }
    }

    suspend fun delete() = withContext(Dispatchers.IO) {
        mutex.withLock {
            closeDb()
            dbFile.delete()
        }
    }

    /**
     * Looks up a word or expression. Inflected forms resolve to their headword
     * ("deathbeds" -> "deathbed"); exact headwords come first, then the richest entries.
     */
    suspend fun lookup(text: String): List<DictEntry> = withContext(Dispatchers.IO) {
        mutex.withLock {
            val database = openDb() ?: return@withLock emptyList()
            val query = normalize(text)
            if (query.isEmpty()) return@withLock emptyList()

            val candidates = linkedSetOf(query)
            database.rawQuery("SELECT word FROM form WHERE form_key = ?", arrayOf(query)).use { c ->
                while (c.moveToNext()) candidates += c.getString(0).lowercase()
            }
            // Possessives and simple plurals the form table may not list.
            if (candidates.size == 1) {
                listOf("'s", "s'", "s").firstOrNull { query.endsWith(it) && query.length > it.length + 2 }
                    ?.let { candidates += query.removeSuffix(it) }
            }

            val entries = mutableListOf<Pair<Int, DictEntry>>()
            candidates.forEachIndexed { rank, key ->
                database.rawQuery(
                    "SELECT word, pos, ipa, senses FROM entry WHERE key = ?", arrayOf(key)
                ).use { c ->
                    while (c.moveToNext()) {
                        val senses = parseSenses(c.getString(3))
                        if (senses.isEmpty()) continue
                        entries += rank to DictEntry(
                            word = c.getString(0),
                            partOfSpeech = c.getString(1),
                            ipa = c.getString(2),
                            senses = senses
                        )
                    }
                }
            }
            entries
                .sortedWith(compareBy<Pair<Int, DictEntry>> { if (it.first == 0) 0 else 1 }
                    .thenByDescending { it.second.senses.size })
                .map { it.second }
                .take(MAX_ENTRIES)
        }
    }

    private fun normalize(text: String): String = text
        .replace('’', '\'')
        .replace('‘', '\'')
        .trim()
        .trim { !it.isLetterOrDigit() && it != '\'' }
        .trim('\'')
        .replace(Regex("\\s+"), " ")
        .lowercase()

    private fun parseSenses(json: String): List<DictSense> = runCatching {
        Json.parseToJsonElement(json).jsonArray.map { element ->
            val o = element as JsonObject
            DictSense(
                gloss = o["g"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                labels = (o["t"] as? JsonArray)?.mapNotNull { it.jsonPrimitive.contentOrNull }.orEmpty(),
                example = o["e"]?.jsonPrimitive?.contentOrNull
            )
        }.filter { it.gloss.isNotBlank() }
    }.getOrDefault(emptyList())

    private fun openDb(): SQLiteDatabase? {
        db?.let { return it }
        if (!dbFile.exists()) return null
        return SQLiteDatabase.openDatabase(dbFile.path, null, SQLiteDatabase.OPEN_READONLY)
            .also { db = it }
    }

    private fun closeDb() {
        db?.close()
        db = null
    }
}
