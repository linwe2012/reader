package com.linleon.reader.feature.tts

import android.content.Context
import com.linleon.reader.model.BookCharacterVoice
import com.linleon.reader.model.BookId
import com.linleon.reader.model.CachedQuoteAttribution
import com.linleon.reader.model.DialogueAgeGroup
import com.linleon.reader.model.DialogueBatchItem
import com.linleon.reader.model.DialogueGender
import com.linleon.reader.model.DialogueQuoteAttribution
import com.linleon.reader.model.DialogueTone
import com.linleon.reader.model.DialogueVoiceTimbre
import com.linleon.reader.model.TtsVoiceSlot
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.Locale

/**
 * Atomic per-book JSON persistence for stabilized character-to-voice assignments,
 * rich character profiles (gender, age, timbre, pitch bias, direct voice ID, aliases),
 * and cached sentence quote attributions so reopening a book never recomputes analyzed quotes.
 */
class BookDialogueStore(
    private val cacheDir: File,
) {
    constructor(context: Context) : this(File(context.filesDir, CACHE_DIR_NAME))

    private data class BookCache(
        val cast: MutableMap<String, BookCharacterVoice> = linkedMapOf(),
        val sentences: MutableMap<String, List<CachedQuoteAttribution>> = linkedMapOf(),
    )

    private val lock = Any()
    private val memoryCache = mutableMapOf<String, BookCache>()

    fun getCachedAttributions(
        bookId: BookId,
        sentenceHash: String,
    ): List<CachedQuoteAttribution>? =
        synchronized(lock) {
            ensureLoadedLocked(bookId).sentences[sentenceHash]
        }

    fun knownCast(bookId: BookId): Map<String, DialogueGender> =
        synchronized(lock) {
            ensureLoadedLocked(bookId)
                .cast
                .values
                .associate { it.canonicalName to it.gender }
        }

    fun getCast(bookId: BookId): List<BookCharacterVoice> =
        synchronized(lock) {
            ensureLoadedLocked(bookId).cast.values.toList()
        }

    fun getCastMap(bookId: BookId): Map<String, BookCharacterVoice> =
        synchronized(lock) {
            ensureLoadedLocked(bookId).cast.toMap()
        }

    fun lookupCharacter(
        bookId: BookId,
        speakerName: String,
    ): BookCharacterVoice? {
        val normalized = DialogueSegmenter.normalizeSpeakerName(speakerName)
        if (normalized.isEmpty()) return null
        val key = normalized.lowercase(Locale.ROOT)
        return synchronized(lock) {
            val cast = ensureLoadedLocked(bookId).cast
            cast[key] ?: cast.values.firstOrNull { entry ->
                entry.aliases.any { it.equals(normalized, ignoreCase = true) }
            }
        }
    }

    fun mergeCastProfiles(
        bookId: BookId,
        profiles: List<BookCharacterVoice>,
    ) {
        if (profiles.isEmpty()) return
        synchronized(lock) {
            val cache = ensureLoadedLocked(bookId)
            var dirty = false
            for (profile in profiles) {
                val canonical = DialogueSegmenter.normalizeSpeakerName(profile.canonicalName)
                if (canonical.isEmpty()) continue
                val key = canonical.lowercase(Locale.ROOT)
                cache.cast[key] = profile.copy(canonicalName = canonical)
                dirty = true
            }
            if (dirty) {
                persistLocked(bookId, cache)
            }
        }
    }

    fun updateCharacter(
        bookId: BookId,
        character: BookCharacterVoice,
    ): List<BookCharacterVoice> =
        synchronized(lock) {
            val cache = ensureLoadedLocked(bookId)
            val canonical = DialogueSegmenter.normalizeSpeakerName(character.canonicalName)
            if (canonical.isEmpty()) return cache.cast.values.toList()
            val key = canonical.lowercase(Locale.ROOT)
            val sanitized =
                character.copy(
                    canonicalName = canonical,
                    pitchBias = character.pitchBias.coerceIn(-0.2f, 0.2f),
                    assignedVoiceId = character.assignedVoiceId?.trim()?.takeIf { it.isNotEmpty() },
                )
            cache.cast[key] = sanitized
            for ((hash, list) in cache.sentences) {
                var changed = false
                val updatedList =
                    list.map { attr ->
                        val matches =
                            attr.speakerName.equals(canonical, ignoreCase = true) ||
                                sanitized.aliases.any { it.equals(attr.speakerName, ignoreCase = true) }
                        if (matches && (attr.slot != sanitized.slot || attr.gender != sanitized.gender)) {
                            changed = true
                            attr.copy(
                                speakerName = canonical,
                                gender = sanitized.gender,
                                slot = sanitized.slot,
                            )
                        } else {
                            attr
                        }
                    }
                if (changed) {
                    cache.sentences[hash] = updatedList
                }
            }
            persistLocked(bookId, cache)
            cache.cast.values.toList()
        }

    fun removeCharacter(
        bookId: BookId,
        canonicalName: String,
    ): List<BookCharacterVoice> =
        synchronized(lock) {
            val cache = ensureLoadedLocked(bookId)
            val normalized = DialogueSegmenter.normalizeSpeakerName(canonicalName)
            val key = normalized.lowercase(Locale.ROOT)
            if (key.isNotEmpty() && cache.cast.remove(key) != null) {
                persistLocked(bookId, cache)
            }
            cache.cast.values.toList()
        }

    fun recordBatchResults(
        bookId: BookId,
        items: List<DialogueBatchItem>,
        attributions: List<DialogueQuoteAttribution>,
    ) {
        if (items.isEmpty() || attributions.isEmpty()) return
        val byQuoteId = attributions.associateBy { it.quoteId }
        synchronized(lock) {
            val cache = ensureLoadedLocked(bookId)
            var dirty = false
            for (item in items) {
                val resolvedForSentence = mutableListOf<CachedQuoteAttribution>()
                for (quote in item.quotes) {
                    val raw = byQuoteId[quote.quoteId] ?: continue
                    val canonical = DialogueSegmenter.normalizeSpeakerName(raw.speakerName)
                    val key = canonical.lowercase(Locale.ROOT)
                    val existing =
                        if (key.isNotEmpty()) {
                            cache.cast[key]
                                ?: cache.cast.values.firstOrNull { entry ->
                                    entry.aliases.any { it.equals(canonical, ignoreCase = true) }
                                }
                        } else {
                            null
                        }
                    val effectiveGender =
                        when {
                            existing != null && existing.gender != DialogueGender.UNKNOWN -> existing.gender
                            else -> raw.gender
                        }
                    val slot =
                        if (existing != null) {
                            existing.slot
                        } else {
                            DialogueSegmenter.assignSlotForSpeaker(canonical, effectiveGender, cache.cast)
                        }
                    if (key.isNotEmpty() && existing == null && slot != TtsVoiceSlot.NARRATOR) {
                        cache.cast[key] =
                            BookCharacterVoice(
                                canonicalName = canonical,
                                gender = effectiveGender,
                                slot = slot,
                            )
                    }
                    resolvedForSentence +=
                        CachedQuoteAttribution(
                            quoteIndex = quote.quoteIndex,
                            speakerName = existing?.canonicalName ?: canonical,
                            gender = effectiveGender,
                            slot = slot,
                            tone = raw.tone,
                        )
                }
                if (resolvedForSentence.isNotEmpty()) {
                    cache.sentences[item.sentenceHash] = resolvedForSentence
                    dirty = true
                }
            }
            if (dirty) {
                persistLocked(bookId, cache)
            }
        }
    }

    fun clearBook(bookId: BookId) {
        synchronized(lock) {
            memoryCache.remove(bookId.value)
            val file = fileForBook(bookId)
            if (file.exists()) {
                runCatching { file.delete() }
            }
        }
    }

    fun clearAll() {
        synchronized(lock) {
            memoryCache.clear()
            if (cacheDir.exists()) {
                cacheDir.listFiles()?.forEach { runCatching { it.delete() } }
            }
        }
    }

    private fun ensureLoadedLocked(bookId: BookId): BookCache {
        memoryCache[bookId.value]?.let { return it }
        val loaded = readFromDisk(fileForBook(bookId))
        memoryCache[bookId.value] = loaded
        return loaded
    }

    private fun readFromDisk(file: File): BookCache {
        val cache = BookCache()
        if (!file.exists()) return cache
        runCatching {
            val root = JSONObject(file.readText(Charsets.UTF_8))
            val castArr = root.optJSONArray(KEY_CAST)
            if (castArr != null) {
                for (i in 0 until castArr.length()) {
                    val obj = castArr.optJSONObject(i) ?: continue
                    val name = obj.optString(KEY_NAME).trim()
                    val gender =
                        runCatching { DialogueGender.valueOf(obj.optString(KEY_GENDER)) }
                            .getOrDefault(DialogueGender.UNKNOWN)
                    val slot =
                        runCatching { TtsVoiceSlot.valueOf(obj.optString(KEY_SLOT)) }
                            .getOrDefault(TtsVoiceSlot.NARRATOR)
                    val ageGroup =
                        runCatching { DialogueAgeGroup.valueOf(obj.optString(KEY_AGE)) }
                            .getOrDefault(DialogueAgeGroup.UNKNOWN)
                    val timbre =
                        runCatching { DialogueVoiceTimbre.valueOf(obj.optString(KEY_TIMBRE)) }
                            .getOrDefault(DialogueVoiceTimbre.NEUTRAL)
                    val pitchBias = obj.optDouble(KEY_PITCH_BIAS, 0.0).toFloat().coerceIn(-0.2f, 0.2f)
                    val assignedVoiceId = obj.optString(KEY_VOICE_ID, "").takeIf { it.isNotBlank() }
                    val aliasesArr = obj.optJSONArray(KEY_ALIASES)
                    val aliases =
                        buildList {
                            if (aliasesArr != null) {
                                for (j in 0 until aliasesArr.length()) {
                                    val alias = aliasesArr.optString(j).trim()
                                    if (alias.isNotEmpty()) add(alias)
                                }
                            }
                        }
                    if (name.isNotEmpty()) {
                        cache.cast[name.lowercase(Locale.ROOT)] =
                            BookCharacterVoice(
                                canonicalName = name,
                                gender = gender,
                                slot = slot,
                                ageGroup = ageGroup,
                                timbre = timbre,
                                pitchBias = pitchBias,
                                assignedVoiceId = assignedVoiceId,
                                aliases = aliases,
                            )
                    }
                }
            }
            val sentencesObj = root.optJSONObject(KEY_SENTENCES)
            if (sentencesObj != null) {
                val keys = sentencesObj.keys()
                while (keys.hasNext()) {
                    val hash = keys.next()
                    val arr = sentencesObj.optJSONArray(hash) ?: continue
                    val list = mutableListOf<CachedQuoteAttribution>()
                    for (i in 0 until arr.length()) {
                        val obj = arr.optJSONObject(i) ?: continue
                        list +=
                            CachedQuoteAttribution(
                                quoteIndex = obj.optInt(KEY_QUOTE_INDEX, i),
                                speakerName = obj.optString(KEY_NAME, ""),
                                gender =
                                    runCatching { DialogueGender.valueOf(obj.optString(KEY_GENDER)) }
                                        .getOrDefault(DialogueGender.UNKNOWN),
                                slot =
                                    runCatching { TtsVoiceSlot.valueOf(obj.optString(KEY_SLOT)) }
                                        .getOrDefault(TtsVoiceSlot.NARRATOR),
                                tone =
                                    runCatching { DialogueTone.valueOf(obj.optString(KEY_TONE)) }
                                        .getOrDefault(DialogueTone.NEUTRAL),
                            )
                    }
                    if (list.isNotEmpty()) {
                        cache.sentences[hash] = list
                    }
                }
            }
        }
        return cache
    }

    private fun persistLocked(
        bookId: BookId,
        cache: BookCache,
    ) {
        runCatching {
            if (!cacheDir.exists()) cacheDir.mkdirs()
            val root = JSONObject()
            val castArr = JSONArray()
            for (entry in cache.cast.values) {
                val obj =
                    JSONObject()
                        .put(KEY_NAME, entry.canonicalName)
                        .put(KEY_GENDER, entry.gender.name)
                        .put(KEY_SLOT, entry.slot.name)
                        .put(KEY_AGE, entry.ageGroup.name)
                        .put(KEY_TIMBRE, entry.timbre.name)
                        .put(KEY_PITCH_BIAS, entry.pitchBias.toDouble())
                if (!entry.assignedVoiceId.isNullOrBlank()) {
                    obj.put(KEY_VOICE_ID, entry.assignedVoiceId)
                }
                if (entry.aliases.isNotEmpty()) {
                    val aliasesArr = JSONArray()
                    entry.aliases.forEach { aliasesArr.put(it) }
                    obj.put(KEY_ALIASES, aliasesArr)
                }
                castArr.put(obj)
            }
            root.put(KEY_CAST, castArr)

            val sentencesObj = JSONObject()
            for ((hash, list) in cache.sentences) {
                val arr = JSONArray()
                for (q in list) {
                    arr.put(
                        JSONObject()
                            .put(KEY_QUOTE_INDEX, q.quoteIndex)
                            .put(KEY_NAME, q.speakerName)
                            .put(KEY_GENDER, q.gender.name)
                            .put(KEY_SLOT, q.slot.name)
                            .put(KEY_TONE, q.tone.name),
                    )
                }
                sentencesObj.put(hash, arr)
            }
            root.put(KEY_SENTENCES, sentencesObj)

            val target = fileForBook(bookId)
            val tmp = File(cacheDir, "${target.name}.tmp")
            tmp.writeText(root.toString(), Charsets.UTF_8)
            if (!tmp.renameTo(target)) {
                tmp.copyTo(target, overwrite = true)
                tmp.delete()
            }
        }
    }

    private fun fileForBook(bookId: BookId): File {
        val safeName = DialogueSegmenter.sentenceHash(bookId.value)
        return File(cacheDir, "book_$safeName.json")
    }

    companion object {
        private const val CACHE_DIR_NAME = "tts_dialogue_cache"
        private const val KEY_CAST = "cast"
        private const val KEY_SENTENCES = "sentences"
        private const val KEY_NAME = "name"
        private const val KEY_GENDER = "gender"
        private const val KEY_SLOT = "slot"
        private const val KEY_AGE = "age"
        private const val KEY_TIMBRE = "timbre"
        private const val KEY_PITCH_BIAS = "pitchBias"
        private const val KEY_VOICE_ID = "voiceId"
        private const val KEY_ALIASES = "aliases"
        private const val KEY_QUOTE_INDEX = "qi"
        private const val KEY_TONE = "tone"
    }
}
