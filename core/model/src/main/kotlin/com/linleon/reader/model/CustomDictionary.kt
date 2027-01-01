package com.linleon.reader.model

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Localized string bundle embedded in a custom dictionary pack. */
data class LocalizedDictText(
    val en: String,
    val zh: String = en,
    val ja: String = en,
    val extra: Map<String, String> = emptyMap(),
) {
    /** Resolves the best text for [languageTag], falling back gracefully to English. */
    fun resolve(languageTag: String): String {
        val norm = languageTag.trim().lowercase()
        if (norm.isEmpty()) return en
        extra[norm]?.let { return it }
        val baseLang = norm.substringBefore('-').substringBefore('_')
        extra[baseLang]?.let { return it }
        return when (baseLang) {
            "zh" -> zh
            "ja" -> ja
            else -> en
        }
    }
}

/** A single frame inside a generic SVG animation visual (for non-Go diagram packs). */
data class SvgAnimationFrame(
    val svg: String,
    val durationMs: Int = DEFAULT_FRAME_DURATION_MS,
    val note: LocalizedDictText? = null,
) {
    companion object {
        const val DEFAULT_FRAME_DURATION_MS = 1200
    }
}

/** Polymorphic visual diagram payload attached to a [DictionaryEntry]. */
sealed interface DictionaryVisual {
    /** Text-only dictionary entry with no interactive animation. */
    data object None : DictionaryVisual

    /** Interactive rule-verified Go board sequence. */
    data class GoBoard(
        val boardSize: Int,
        val initialBlack: List<GoPoint>,
        val initialWhite: List<GoPoint>,
        val initialNote: LocalizedDictText,
        val initialMarkers: List<GoMarker> = emptyList(),
        val steps: List<GoStep> = emptyList(),
    ) : DictionaryVisual {
        val totalStates: Int
            get() = steps.size + 1
    }

    /** Generic multi-frame SVG animation defined directly in a dictionary pack. */
    data class SvgFrames(
        val width: Int,
        val height: Int,
        val frames: List<SvgAnimationFrame>,
    ) : DictionaryVisual
}

/** Single terminology entry loaded from a custom dictionary pack. */
data class DictionaryEntry(
    val id: String,
    val packId: String,
    val title: LocalizedDictText,
    val reading: String = "",
    val category: String = "",
    val aliases: List<String>,
    val summary: LocalizedDictText,
    val visual: DictionaryVisual = DictionaryVisual.None,
) {
    /** Formatted heading combining the active language with a secondary reference term. */
    fun displayTitle(languageTag: String): String {
        val primary = title.resolve(languageTag)
        val baseLang =
            languageTag
                .trim()
                .lowercase()
                .substringBefore('-')
                .substringBefore('_')
        val secondary =
            when (baseLang) {
                "zh", "ja" -> title.en
                else -> title.zh
            }
        return if (secondary.isNotBlank() && secondary != primary) {
            "$primary · $secondary"
        } else {
            primary
        }
    }
}

/** A versioned, self-contained dictionary pack (`.json` or `.json.gz`). */
data class DictionaryPack(
    val schemaVersion: Int,
    val packId: String,
    val name: LocalizedDictText,
    val domain: String,
    val entries: List<DictionaryEntry>,
    val priority: Int = 0,
    val categories: Map<String, LocalizedDictText> = emptyMap(),
) {
    /** Resolves a category label using the pack's own localized category table, falling back to [category]. */
    fun resolveCategory(
        category: String,
        languageTag: String,
    ): String = categories[category]?.resolve(languageTag) ?: category

    /** Returns the distinct BCP-47 language codes populated across this pack's metadata and entries. */
    fun supportedLanguages(): List<String> {
        val langs = LinkedHashSet<String>()
        val texts =
            buildList {
                add(name)
                entries.forEach {
                    add(it.title)
                    add(it.summary)
                }
            }
        if (texts.any { it.en.isNotBlank() }) langs.add("en")
        if (texts.any { it.zh.isNotBlank() && it.zh != it.en }) langs.add("zh")
        if (texts.any { it.ja.isNotBlank() && it.ja != it.en && it.ja != it.zh }) langs.add("ja")
        texts.forEach { text ->
            text.extra.forEach { (code, value) ->
                val norm = code.trim().lowercase()
                if (norm.isNotEmpty() && value.isNotBlank()) langs.add(norm)
            }
        }
        return langs.toList()
    }

    companion object {
        const val SUPPORTED_SCHEMA_VERSION = 1
    }
}

/** Match result returned by [CustomDictionaryRegistry.lookup]. */
data class DictionaryMatch(
    val entry: DictionaryEntry,
    val pack: DictionaryPack,
    val matchedAlias: String,
    val isExactMatch: Boolean,
)

/** Summary metadata for a loaded dictionary pack shown in Dictionary Management settings. */
data class DictionaryPackSummary(
    val packId: String,
    val name: LocalizedDictText,
    val domain: String,
    val entryCount: Int,
    val priority: Int,
    val isBundled: Boolean = true,
    val supportedLanguages: List<String> = emptyList(),
)

/** Read-only snapshot of the registry's background loading and cache status. */
data class DictionaryRegistryState(
    val isLoaded: Boolean = false,
    val isLoading: Boolean = false,
    val packIds: List<String> = emptyList(),
    val packs: List<DictionaryPackSummary> = emptyList(),
    val disabledPackIds: Set<String> = emptySet(),
    val entryCount: Int = 0,
    val aliasCount: Int = 0,
    val lastError: String? = null,
)

/**
 * Thread-safe in-memory index and cache over one or more [DictionaryPack]s.
 * Supports O(1) exact normalized alias lookup, longest-alias substring extraction for short
 * highlighted passages, and cached [GoBoardSnapshot] simulation results.
 */
class CustomDictionaryRegistry(
    private val maxCachedSimulations: Int = DEFAULT_SIMULATION_CACHE_SIZE,
) {
    private val loadMutex = Mutex()
    private val stateFlow = MutableStateFlow(DictionaryRegistryState())

    /** Observed by UI layers to react once background dictionary loading completes. */
    val state: StateFlow<DictionaryRegistryState> = stateFlow.asStateFlow()

    @Volatile
    private var snapshotIndex: DictionaryIndex = DictionaryIndex.EMPTY

    @Volatile
    private var allRegisteredPacks: List<DictionaryPack> = emptyList()

    @Volatile
    private var bundledPackIds: Set<String> = emptySet()

    @Volatile
    private var disabledPackIds: Set<String> = emptySet()

    private val simulationCacheLock = Any()
    private val simulationCache =
        object : LinkedHashMap<String, List<GoBoardSnapshot>>(INITIAL_CACHE_CAPACITY, CACHE_LOAD_FACTOR, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, List<GoBoardSnapshot>>?): Boolean =
                size > maxCachedSimulations
        }

    /** Registers or replaces [pack] and atomically swaps in a rebuilt lookup index. */
    suspend fun registerPack(
        pack: DictionaryPack,
        isBundled: Boolean = false,
    ) {
        loadMutex.withLock {
            val currentPacks = allRegisteredPacks.filterNot { it.packId == pack.packId }
            val nextPacks = (currentPacks + pack).sortedByDescending { it.priority }
            if (isBundled) {
                bundledPackIds = bundledPackIds + pack.packId
            } else {
                bundledPackIds = bundledPackIds - pack.packId
            }
            swapPacks(nextPacks, error = null)
        }
    }

    /** Runs [loader] once off the caller's thread if the registry has not yet been populated. */
    suspend fun ensureLoaded(
        bundledIds: Set<String> = emptySet(),
        loader: suspend () -> List<DictionaryPack>,
    ) {
        if (stateFlow.value.isLoaded) return
        loadMutex.withLock {
            if (stateFlow.value.isLoaded) return
            stateFlow.value = stateFlow.value.copy(isLoading = true, lastError = null)
            try {
                val packs = loader().sortedByDescending { it.priority }
                bundledPackIds = if (bundledIds.isNotEmpty()) bundledIds else packs.mapTo(mutableSetOf()) { it.packId }
                swapPacks(packs, error = null)
            } catch (err: Exception) {
                stateFlow.value =
                    stateFlow.value.copy(
                        isLoaded = false,
                        isLoading = false,
                        lastError = err.message ?: err::class.simpleName,
                    )
                throw err
            }
        }
    }

    /** Updates the set of disabled pack IDs and immediately rebuilds the active lookup index. */
    fun setDisabledPackIds(ids: Set<String>) {
        if (disabledPackIds == ids) return
        disabledPackIds = ids
        swapPacks(allRegisteredPacks, error = null)
    }

    /**
     * Removes a registered pack by [packId] and invalidates any cached simulations belonging to it.
     */
    suspend fun unregisterPack(packId: String) {
        loadMutex.withLock {
            bundledPackIds = bundledPackIds - packId
            val nextPacks = allRegisteredPacks.filterNot { it.packId == packId }
            swapPacks(nextPacks, error = null)
        }
    }

    /** Returns the registered [DictionaryPack] for [packId], whether enabled or disabled. */
    fun getPack(packId: String): DictionaryPack? = allRegisteredPacks.firstOrNull { it.packId == packId }

    /**
     * Searches or lists entries for UI browsing.
     * When [packId] is provided, searches inside that specific pack (including disabled packs).
     * Otherwise searches across all currently active packs.
     */
    fun browseEntries(
        packId: String? = null,
        query: String = "",
        languageTag: String = "en",
        limit: Int = DEFAULT_BROWSE_LIMIT,
    ): List<DictionaryMatch> {
        if (limit <= 0) return emptyList()
        val packs =
            if (packId != null) {
                allRegisteredPacks.filter { it.packId == packId }
            } else {
                allRegisteredPacks.filterNot { it.packId in disabledPackIds }
            }
        if (packs.isEmpty()) return emptyList()

        val normQuery = normalizeQuery(query)
        val rawLower = query.trim().lowercase()
        if (normQuery.isEmpty() && rawLower.isEmpty()) {
            val results = mutableListOf<DictionaryMatch>()
            for (pack in packs) {
                for (entry in pack.entries) {
                    results.add(
                        DictionaryMatch(
                            entry = entry,
                            pack = pack,
                            matchedAlias = entry.title.resolve(languageTag),
                            isExactMatch = true,
                        ),
                    )
                    if (results.size >= limit) return results
                }
            }
            return results
        }

        val scored = mutableListOf<Pair<Int, DictionaryMatch>>()
        for (pack in packs) {
            for (entry in pack.entries) {
                val score = scoreBrowseEntry(entry, pack, normQuery, rawLower, languageTag)
                if (score != null) {
                    scored.add(
                        score to
                            DictionaryMatch(
                                entry = entry,
                                pack = pack,
                                matchedAlias = entry.title.resolve(languageTag),
                                isExactMatch = score == 0,
                            ),
                    )
                }
            }
        }
        return scored
            .sortedWith(
                compareBy({ it.first }, {
                    it.second.entry.title
                        .resolve(languageTag)
                        .lowercase()
                }),
            ).take(limit)
            .map { it.second }
    }

    private fun scoreBrowseEntry(
        entry: DictionaryEntry,
        pack: DictionaryPack,
        normQuery: String,
        rawLower: String,
        languageTag: String,
    ): Int? {
        val titles =
            buildList {
                add(entry.title.resolve(languageTag))
                add(entry.title.en)
                add(entry.title.zh)
                add(entry.title.ja)
                addAll(entry.title.extra.values)
            }.distinct()
        val normTitles = titles.map { normalizeQuery(it) }
        val normAliases = entry.aliases.map { normalizeQuery(it) }

        return when {
            normQuery.isNotEmpty() && normTitles.any { it == normQuery } -> 0
            normQuery.isNotEmpty() && normAliases.any { it == normQuery } -> 1
            normQuery.isNotEmpty() && normTitles.any { it.startsWith(normQuery) } -> 2
            normQuery.isNotEmpty() && normAliases.any { it.startsWith(normQuery) } -> 3
            normQuery.isNotEmpty() && normTitles.any { normQuery in it } -> 4
            normQuery.isNotEmpty() && normAliases.any { normQuery in it } -> 5
            rawLower.isNotEmpty() && entry.reading.lowercase().contains(rawLower) -> 6
            rawLower.isNotEmpty() && pack.resolveCategory(entry.category, languageTag).lowercase().contains(rawLower) -> 7
            rawLower.isNotEmpty() &&
                entry.summary
                    .resolve(languageTag)
                    .lowercase()
                    .contains(rawLower)
            -> 8
            rawLower.isNotEmpty() &&
                entry.summary.en
                    .lowercase()
                    .contains(rawLower)
            -> 9
            else -> null
        }
    }

    /**
     * Looks up [query] in the current in-memory index (lock-free, safe from any thread).
     * Prefers exact normalized matches before falling back to longest alias inside short phrases.
     */
    fun lookup(query: String): DictionaryMatch? {
        val index = snapshotIndex
        val normalized = normalizeQuery(query)
        if (normalized.isEmpty()) return null
        index.exactAliases[normalized]?.firstOrNull()?.let { hit ->
            return DictionaryMatch(
                entry = hit.entry,
                pack = hit.pack,
                matchedAlias = hit.alias,
                isExactMatch = true,
            )
        }
        if (normalized.length > MAX_PASSAGE_MATCH_LENGTH) return null
        val fallback =
            index.sortedAliases.firstOrNull { candidate ->
                if (candidate.isAscii) {
                    " ${candidate.alias} " in " $normalized "
                } else {
                    candidate.alias in normalized
                }
            } ?: return null
        return DictionaryMatch(
            entry = fallback.entry,
            pack = fallback.pack,
            matchedAlias = fallback.alias,
            isExactMatch = false,
        )
    }

    /**
     * Returns all exact normalized matches for [query] across active packs in priority order,
     * retaining colliding senses instead of discarding secondary entries.
     */
    fun lookupAllExact(query: String): List<DictionaryMatch> {
        val index = snapshotIndex
        val normalized = normalizeQuery(query)
        if (normalized.isEmpty()) return emptyList()
        val hits = index.exactAliases[normalized].orEmpty()
        if (hits.isEmpty()) return emptyList()
        return hits.map { hit ->
            DictionaryMatch(
                entry = hit.entry,
                pack = hit.pack,
                matchedAlias = hit.alias,
                isExactMatch = true,
            )
        }
    }

    /**
     * Finds all non-overlapping dictionary matches inside [query], preferring longest aliases first
     * and returning them ordered by position of appearance (deduplicated by entry id).
     */
    fun findAllMatches(
        query: String,
        maxMatches: Int = 8,
        allowAlias: (String) -> Boolean = { true },
    ): List<DictionaryMatch> {
        if (maxMatches <= 0) return emptyList()
        val index = snapshotIndex
        val normalized = normalizeQuery(query)
        if (normalized.isEmpty() || normalized.length > MAX_PASSAGE_MATCH_LENGTH) return emptyList()

        val covered = BooleanArray(normalized.length)
        val seenEntryIds = HashSet<String>()
        val hits = mutableListOf<Pair<Int, DictionaryMatch>>()
        val padded = " $normalized "

        for (candidate in index.sortedAliases) {
            if (hits.size >= maxMatches) break
            val alias = candidate.alias
            if (!allowAlias(alias)) continue
            if (candidate.entry.id in seenEntryIds) continue
            val searchPos =
                if (candidate.isAscii) {
                    val idx = padded.indexOf(" $alias ")
                    if (idx >= 0) idx else -1
                } else {
                    normalized.indexOf(alias)
                }
            if (searchPos < 0) continue
            val endPos = searchPos + alias.length
            if (endPos > covered.size) continue
            var overlaps = false
            for (i in searchPos until endPos) {
                if (covered[i]) {
                    overlaps = true
                    break
                }
            }
            if (overlaps) continue
            for (i in searchPos until endPos) covered[i] = true
            seenEntryIds.add(candidate.entry.id)
            hits.add(
                searchPos to
                    DictionaryMatch(
                        entry = candidate.entry,
                        pack = candidate.pack,
                        matchedAlias = alias,
                        isExactMatch = alias == normalized,
                    ),
            )
        }
        return hits.sortedBy { it.first }.map { it.second }
    }

    /** Returns cached Go board snapshots for [entry], simulating once on first access. */
    fun getOrSimulateGoBoard(
        entry: DictionaryEntry,
        visual: DictionaryVisual.GoBoard,
    ): List<GoBoardSnapshot> {
        val cacheKey = "${entry.packId}:${entry.id}"
        synchronized(simulationCacheLock) {
            simulationCache[cacheKey]?.let { return it }
        }
        val computed = GoBoardEngine.simulate(entry.id, visual)
        synchronized(simulationCacheLock) {
            simulationCache[cacheKey] = computed
        }
        return computed
    }

    private fun swapPacks(
        packs: List<DictionaryPack>,
        error: String?,
    ) {
        allRegisteredPacks = packs
        val activePacks = packs.filterNot { it.packId in disabledPackIds }
        val nextIndex = buildIndex(activePacks)
        snapshotIndex = nextIndex
        synchronized(simulationCacheLock) {
            simulationCache.clear()
        }
        stateFlow.value =
            DictionaryRegistryState(
                isLoaded = true,
                isLoading = false,
                packIds = activePacks.map { it.packId },
                packs =
                    packs.map { pack ->
                        DictionaryPackSummary(
                            packId = pack.packId,
                            name = pack.name,
                            domain = pack.domain,
                            entryCount = pack.entries.size,
                            priority = pack.priority,
                            isBundled = pack.packId in bundledPackIds,
                            supportedLanguages = pack.supportedLanguages(),
                        )
                    },
                disabledPackIds = disabledPackIds,
                entryCount = nextIndex.entryCount,
                aliasCount = nextIndex.exactAliases.size,
                lastError = error,
            )
    }

    private fun buildIndex(packs: List<DictionaryPack>): DictionaryIndex {
        val exact = HashMap<String, MutableList<IndexedAlias>>()
        var entryTotal = 0
        for (pack in packs) {
            entryTotal += pack.entries.size
            for (entry in pack.entries) {
                val titleTerms =
                    buildList {
                        listOf(entry.title.en, entry.title.zh, entry.title.ja)
                            .filterNotNull()
                            .forEach { rawTitle ->
                                add(rawTitle)
                                if ('/' in rawTitle) {
                                    rawTitle.split('/').forEach { part -> add(part) }
                                }
                            }
                    }
                val seenKeysForEntry = HashSet<String>()
                for (rawAlias in entry.aliases + titleTerms) {
                    val key = normalizeQuery(rawAlias)
                    if (key.isNotEmpty() && seenKeysForEntry.add(key)) {
                        val bucket = exact.getOrPut(key) { mutableListOf() }
                        val alreadyPresent =
                            bucket.any { it.pack.packId == pack.packId && it.entry.id == entry.id }
                        if (!alreadyPresent) {
                            bucket.add(
                                IndexedAlias(
                                    alias = key,
                                    entry = entry,
                                    pack = pack,
                                    isAscii = key.all { it in 'a'..'z' || it in '0'..'9' || it == ' ' },
                                ),
                            )
                        }
                    }
                }
            }
        }
        val sorted =
            exact.values
                .mapNotNull { it.firstOrNull() }
                .sortedByDescending { it.alias.length }
        return DictionaryIndex(
            packs = packs,
            exactAliases = exact,
            sortedAliases = sorted,
            entryCount = entryTotal,
        )
    }

    private data class IndexedAlias(
        val alias: String,
        val entry: DictionaryEntry,
        val pack: DictionaryPack,
        val isAscii: Boolean,
    )

    private class DictionaryIndex(
        val packs: List<DictionaryPack>,
        val exactAliases: Map<String, List<IndexedAlias>>,
        val sortedAliases: List<IndexedAlias>,
        val entryCount: Int,
    ) {
        companion object {
            val EMPTY = DictionaryIndex(emptyList(), emptyMap(), emptyList(), 0)
        }
    }

    companion object {
        const val DEFAULT_SIMULATION_CACHE_SIZE = 64
        const val DEFAULT_BROWSE_LIMIT = 80
        private const val INITIAL_CACHE_CAPACITY = 16
        private const val CACHE_LOAD_FACTOR = 0.75f
        private const val MAX_PASSAGE_MATCH_LENGTH = 28
        private val PUNCTUATION_REGEX = Regex("[\\p{P}“”‘’「」『』【】（）()·]+")
        private val WHITESPACE_REGEX = Regex("\\s+")

        /** Lowercases and strips punctuation and excess whitespace for fast alias lookup. */
        fun normalizeQuery(raw: String): String =
            raw
                .trim()
                .lowercase()
                .replace(PUNCTUATION_REGEX, " ")
                .replace(WHITESPACE_REGEX, " ")
                .trim()
    }
}
