package com.linleon.reader.model

import kotlinx.coroutines.flow.Flow
import java.util.regex.PatternSyntaxException

/** Built-in offline heading detection presets for TXT and Markdown books. */
enum class HeadingPreset(
    val label: String,
    val pattern: String?,
) {
    OFF("Off", null),
    AUTO("Auto (detect from content)", null),
    NUMBERED_LINE("Numbered line (333.)", "^[ \\t]*[0-9]+\\.[ \\t]*$"),
    NUMBER_AND_TITLE("Number and title (333. Return)", "^[ \\t]*[0-9]+\\.[ \\t]*[^0-9\\s\\.].*$"),
    ENGLISH_CHAPTER("English (Chapter 12)", "^[ \\t]*(?:chapter|part|book|prologue|epilogue)\\b.*$"),
    CHINESE_CHAPTER(
        "Chinese (第十二章)",
        "^[ \\t\\u3000]*(?:(?:正文[ \\t\\u3000]*)?第[0-9一二三四五六七八九十百千万零〇两]+[章节回卷部篇集幕话]|" +
            "序章|序言|前言|引子|楔子|尾声|终章|大结局|后记|番外|外传|特别篇).*$",
    ),
    CUSTOM("Custom regex", null),
}

/** Origin of an accepted heading entry. */
enum class HeadingSource {
    EXPLICIT_MARKDOWN,
    PATTERN,
    LOCAL_LLM,
}

/** High-level chapter heading detection mode chosen in Titles & chapter headings. */
enum class HeadingDetectionMode(
    val label: String,
    val subtitle: String,
) {
    AUTO("Auto", "Uses AI pattern detection when available, otherwise heuristics"),
    HEURISTICS("Heuristics", "Built-in presets or your own custom regex"),
    AI_PATTERN("AI", "Uses local AI to find chapter patterns or scan headings"),
    AI_FULL("Full AI analysis", "Scans the book in chunks to find chapter titles"),
    OFF("Off", "Do not detect chapter headings automatically"),
}

/** On-device or OpenAI-compatible cloud AI backend preference configured in AI settings. */
enum class LocalAiBackend(
    val label: String,
) {
    AUTO("Auto"),
    AICORE("System AI"),
    LITERT_LM("LiteRT-LM"),
    CLOUD_API("Cloud API"),
    OFF("Off"),
}

/** Quick-fill provider preset for OpenAI-compatible chat completions endpoints. */
data class AiApiPreset(
    val id: String,
    val label: String,
    val baseUrl: String,
    val defaultModel: String,
)

/** Downloadable or imported LiteRT-LM model metadata (weights always live outside the APK). */
data class LocalAiModelSpec(
    val id: String,
    val displayName: String,
    val fileName: String,
    val approxSizeBytes: Long,
    val downloadUrl: String,
    val description: String,
    val recommendedFor: String,
    val minRamGb: Int = 4,
    val isImported: Boolean = false,
    val supportsTranslation: Boolean = true,
)

/** Runtime download / installation state for a single local AI model. */
data class LocalAiModelState(
    val modelId: String,
    val isInstalled: Boolean = false,
    val isDownloading: Boolean = false,
    val progress: Float = 0f,
    val downloadedBytes: Long = 0L,
    val totalBytes: Long = 0L,
    val errorMessage: String? = null,
    val filePath: String? = null,
)

/** Curated downloadable LiteRT-LM models stored in app filesDir and OpenAI-compatible API defaults. */
object LocalAiCatalog {
    const val GEMMA3_1B_ID = "gemma-3-1b-it"
    const val QWEN3_0_6B_ID = "qwen3-0.6b"
    const val QWEN3_5_0_8B_ID = "qwen3.5-0.8b"
    const val QWEN3_5_2B_ID = "qwen3.5-2b"
    const val GEMMA4_E2B_ID = "gemma-4-e2b-it"
    const val QWEN3_5_4B_ID = "qwen3.5-4b"
    const val GEMMA4_E4B_ID = "gemma-4-e4b-it"
    const val DEFAULT_AI_SAMPLE_CHARS = 16_000
    val SAMPLE_CHAR_OPTIONS: List<Int> = listOf(8_000, 16_000, 32_000, 64_000)

    const val DEFAULT_AI_API_BASE_URL = "https://api.openai.com/v1"
    const val DEFAULT_AI_API_MODEL = "gpt-4o-mini"

    val API_PRESETS: List<AiApiPreset> =
        listOf(
            AiApiPreset(
                id = "openai",
                label = "OpenAI",
                baseUrl = "https://api.openai.com/v1",
                defaultModel = "gpt-4o-mini",
            ),
            AiApiPreset(
                id = "deepseek",
                label = "DeepSeek",
                baseUrl = "https://api.deepseek.com/v1",
                defaultModel = "deepseek-chat",
            ),
            AiApiPreset(
                id = "openrouter",
                label = "OpenRouter",
                baseUrl = "https://openrouter.ai/api/v1",
                defaultModel = "openai/gpt-4o-mini",
            ),
            AiApiPreset(
                id = "gemini",
                label = "Gemini",
                baseUrl = "https://generativelanguage.googleapis.com/v1beta/openai",
                defaultModel = "gemini-2.5-flash",
            ),
        )

    val models: List<LocalAiModelSpec> =
        listOf(
            LocalAiModelSpec(
                id = GEMMA3_1B_ID,
                displayName = "Gemma 3 1B",
                fileName = "Gemma3-1B-IT_multi-prefill-seq_q4_ekv4096.litertlm",
                approxSizeBytes = 584_417_280L,
                downloadUrl =
                    "https://huggingface.co/litert-community/Gemma3-1B-IT/resolve/main/" +
                        "Gemma3-1B-IT_multi-prefill-seq_q4_ekv4096.litertlm",
                description = "Ultra-light Q4 model for older phones and fast English scans.",
                recommendedFor = "4 GB+ RAM · ~0.58 GB",
                minRamGb = 4,
                supportsTranslation = false,
            ),
            LocalAiModelSpec(
                id = QWEN3_0_6B_ID,
                displayName = "Qwen3 0.6B",
                fileName = "Qwen3-0.6B.litertlm",
                approxSizeBytes = 613_722_264L,
                downloadUrl = "https://huggingface.co/litert-community/Qwen3-0.6B/resolve/main/Qwen3-0.6B.litertlm",
                description = "Compact multilingual model for quick pattern discovery and scans.",
                recommendedFor = "4 GB+ RAM · ~0.61 GB",
                minRamGb = 4,
                supportsTranslation = false,
            ),
            LocalAiModelSpec(
                id = QWEN3_5_0_8B_ID,
                displayName = "Qwen3.5 0.8B",
                fileName = "Qwen3.5-0.8B_int8.litertlm",
                approxSizeBytes = 964_657_152L,
                downloadUrl = "https://huggingface.co/litert-community/Qwen3.5-0.8B/resolve/main/Qwen3.5-0.8B_int8.litertlm",
                description = "Upgraded compact Qwen3.5 with stronger Chinese & English chapter detection.",
                recommendedFor = "6 GB+ RAM · ~0.96 GB",
                minRamGb = 6,
                supportsTranslation = false,
            ),
            LocalAiModelSpec(
                id = QWEN3_5_2B_ID,
                displayName = "Qwen3.5 2B",
                fileName = "Qwen3.5-2B_int8.litertlm",
                approxSizeBytes = 2_119_843_840L,
                downloadUrl = "https://huggingface.co/litert-community/Qwen3.5-2B/resolve/main/Qwen3.5-2B_int8.litertlm",
                description = "Balanced Qwen3.5 accuracy and speed for mid-range phones.",
                recommendedFor = "8 GB+ RAM · ~2.1 GB",
                minRamGb = 8,
                supportsTranslation = true,
            ),
            LocalAiModelSpec(
                id = GEMMA4_E2B_ID,
                displayName = "Gemma 4 E2B",
                fileName = "gemma-4-E2B-it.litertlm",
                approxSizeBytes = 2_481_831_936L,
                downloadUrl = "https://huggingface.co/litert-community/gemma-4-E2B-it-litert-lm/resolve/main/gemma-4-E2B-it.litertlm",
                description = "Higher-accuracy Gemma 4 model for tricky or mixed-language books.",
                recommendedFor = "8 GB+ RAM · ~2.5 GB",
                minRamGb = 8,
                supportsTranslation = true,
            ),
            LocalAiModelSpec(
                id = QWEN3_5_4B_ID,
                displayName = "Qwen3.5 4B",
                fileName = "Qwen3.5-4B_mixed_int4.litertlm",
                approxSizeBytes = 2_754_166_784L,
                downloadUrl = "https://huggingface.co/litert-community/Qwen3.5-4B/resolve/main/Qwen3.5-4B_mixed_int4.litertlm",
                description = "Flagship small Qwen3.5 (int4) for top chapter detection on 12 GB+ phones.",
                recommendedFor = "12 GB+ RAM · ~2.8 GB",
                minRamGb = 12,
                supportsTranslation = true,
            ),
            LocalAiModelSpec(
                id = GEMMA4_E4B_ID,
                displayName = "Gemma 4 E4B",
                fileName = "gemma-4-E4B-it.litertlm",
                approxSizeBytes = 3_486_040_064L,
                downloadUrl = "https://huggingface.co/litert-community/gemma-4-E4B-it-litert-lm/resolve/main/gemma-4-E4B-it.litertlm",
                description = "Largest Gemma 4 mobile option for high-RAM flagship devices.",
                recommendedFor = "16 GB+ RAM · ~3.5 GB",
                minRamGb = 16,
                supportsTranslation = true,
            ),
        )

    /** Models strong enough for reliable translation as well as headings and dialogue tasks. */
    val translationCapableModels: List<LocalAiModelSpec>
        get() = models.filter { it.supportsTranslation }

    /** Picks the best default model for a device's total RAM in gigabytes. */
    fun recommendedModelId(
        totalRamGb: Int,
        requireTranslation: Boolean = false,
    ): String =
        if (requireTranslation) {
            when {
                totalRamGb >= 12 -> QWEN3_5_4B_ID
                else -> QWEN3_5_2B_ID
            }
        } else {
            when {
                totalRamGb >= 12 -> QWEN3_5_4B_ID
                totalRamGb >= 8 -> QWEN3_5_2B_ID
                totalRamGb >= 6 -> QWEN3_5_0_8B_ID
                else -> GEMMA3_1B_ID
            }
        }
}

/** Availability snapshot describing which on-device AI backend is currently ready. */
data class LocalAiAvailability(
    val isAvailable: Boolean,
    val activeBackend: LocalAiBackend = LocalAiBackend.OFF,
    val activeLabel: String = "Not available",
    val detail: String = "",
    val aicoreStatus: String = "Unavailable",
    val installedModelCount: Int = 0,
    val isSystemRestricted: Boolean = false,
    val isSystemAiSupported: Boolean = false,
    val isChecking: Boolean = false,
)

/** Result of translating selected text using an on-device AI model. */
data class LocalAiTranslationResult(
    val success: Boolean,
    val translatedText: String = "",
    val backendUsed: String = "",
    val errorMessage: String? = null,
    val needsSetup: Boolean = false,
)

/** Result of asking a local AI model to infer a chapter heading regex from a book sample. */
data class LocalAiPatternResult(
    val available: Boolean,
    val pattern: String? = null,
    val suggestedTitle: String? = null,
    val statusMessage: String = "",
    val backendUsed: String = "",
)

/** Download, deletion, and import contract for LiteRT-LM models stored outside the APK. */
interface LocalAiModelManager {
    val modelStates: Flow<Map<String, LocalAiModelState>>
    val importedModels: Flow<List<LocalAiModelSpec>>

    suspend fun availability(
        preferredBackend: LocalAiBackend,
        selectedModelId: String?,
    ): LocalAiAvailability

    suspend fun downloadModel(spec: LocalAiModelSpec): Result<Unit>

    fun cancelDownload(modelId: String)

    suspend fun deleteModel(modelId: String): Result<Unit>

    suspend fun importLocalModel(
        uriString: String,
        displayName: String? = null,
    ): Result<LocalAiModelSpec>
}

/** Saved per-book heading detection and title suggestion rules (stored separately from book files). */
data class HeadingRuleConfig(
    val bookId: BookId,
    val detectChaptersEnabled: Boolean = true,
    val suggestTitleEnabled: Boolean = true,
    val preset: HeadingPreset = HeadingPreset.AUTO,
    val customRegex: String = "",
    val enableLocalLlmSuggestions: Boolean = false,
    val acceptedLlmHeadingLines: Set<Int> = emptySet(),
    val rejectedLlmHeadingLines: Set<Int> = emptySet(),
    val previousConfigJson: String? = null,
    val updatedAtEpochMs: Long = 0L,
    val detectionMode: HeadingDetectionMode = HeadingDetectionMode.AUTO,
    val aiSampleChars: Int = LocalAiCatalog.DEFAULT_AI_SAMPLE_CHARS,
)

/** Heading candidate surfaced in previews, TOC, and styled rendering. */
data class DetectedHeading(
    val lineIndex: Int,
    val text: String,
    val level: Int,
    val beforeContext: String = "",
    val afterContext: String = "",
    val source: HeadingSource = HeadingSource.PATTERN,
)

/** Result of previewing a heading rule against a TXT or Markdown book. */
data class HeadingPreviewResult(
    val isValid: Boolean,
    val errorMessage: String? = null,
    val suggestedTitle: String? = null,
    val headings: List<DetectedHeading> = emptyList(),
    val inferredPreset: HeadingPreset? = null,
)

/** Parsed block types for TXT, Markdown, and Rust Book IR rendering. */
sealed interface TextBlock {
    val index: Int
    val lineIndex: Int
    val progression: Double
    val sourceChapterIndex: Int
        get() = -1
    val sourceBlockIndex: Int
        get() = -1
    val sourceBlockId: String
        get() = ""

    data class Heading(
        override val index: Int,
        override val lineIndex: Int,
        override val progression: Double,
        val level: Int,
        val text: String,
        val source: HeadingSource,
        val spans: List<IrTextSpan> = emptyList(),
        val typography: IrTypographyRecord? = null,
        val layoutGroup: TextBlockGroupInfo? = null,
        override val sourceChapterIndex: Int = -1,
        override val sourceBlockIndex: Int = -1,
        override val sourceBlockId: String = "",
    ) : TextBlock

    data class Paragraph(
        override val index: Int,
        override val lineIndex: Int,
        override val progression: Double,
        val text: String,
        val spans: List<IrTextSpan> = emptyList(),
        val align: IrTextAlign = IrTextAlign.INHERIT,
        val lineOffset: Int? = null,
        val typography: IrTypographyRecord? = null,
        val layoutGroup: TextBlockGroupInfo? = null,
        val continuesOnNextPage: Boolean = false,
        val continuationPreview: String = "",
        val maxDisplayLines: Int = Int.MAX_VALUE,
        override val sourceChapterIndex: Int = -1,
        override val sourceBlockIndex: Int = -1,
        override val sourceBlockId: String = "",
    ) : TextBlock

    data class ListItem(
        override val index: Int,
        override val lineIndex: Int,
        override val progression: Double,
        val marker: String,
        val text: String,
        val spans: List<IrTextSpan> = emptyList(),
        val typography: IrTypographyRecord? = null,
        val layoutGroup: TextBlockGroupInfo? = null,
        val isContinuation: Boolean = false,
        val continuesOnNextPage: Boolean = false,
        val continuationPreview: String = "",
        val maxDisplayLines: Int = Int.MAX_VALUE,
        override val sourceChapterIndex: Int = -1,
        override val sourceBlockIndex: Int = -1,
        override val sourceBlockId: String = "",
    ) : TextBlock

    data class CodeBlock(
        override val index: Int,
        override val lineIndex: Int,
        override val progression: Double,
        val language: String,
        val code: String,
        val layoutGroup: TextBlockGroupInfo? = null,
        override val sourceChapterIndex: Int = -1,
        override val sourceBlockIndex: Int = -1,
        override val sourceBlockId: String = "",
    ) : TextBlock

    data class BlockQuote(
        override val index: Int,
        override val lineIndex: Int,
        override val progression: Double,
        val text: String,
        val spans: List<IrTextSpan> = emptyList(),
        val typography: IrTypographyRecord? = null,
        val layoutGroup: TextBlockGroupInfo? = null,
        override val sourceChapterIndex: Int = -1,
        override val sourceBlockIndex: Int = -1,
        override val sourceBlockId: String = "",
    ) : TextBlock

    data class Image(
        override val index: Int,
        override val lineIndex: Int,
        override val progression: Double,
        val resourcePath: String,
        val alt: String = "",
        val caption: String = "",
        val widthPx: Int = 0,
        val heightPx: Int = 0,
        val sizeHint: IrImageSizeRecord? = null,
        val layoutGroup: TextBlockGroupInfo? = null,
        // Paged fragments retain the full caption for zoom and source navigation.
        val captionRange: IntRange? = null,
        override val sourceChapterIndex: Int = -1,
        override val sourceBlockIndex: Int = -1,
        override val sourceBlockId: String = "",
    ) : TextBlock

    data class Table(
        override val index: Int,
        override val lineIndex: Int,
        override val progression: Double,
        val rows: List<List<String>>,
        val richRows: List<List<TextTableCell>> = emptyList(),
        val hasExplicitHeader: Boolean? = null,
        val layoutGroup: TextBlockGroupInfo? = null,
        override val sourceChapterIndex: Int = -1,
        override val sourceBlockIndex: Int = -1,
        override val sourceBlockId: String = "",
    ) : TextBlock

    data class Svg(
        override val index: Int,
        override val lineIndex: Int,
        override val progression: Double,
        val svgXml: String,
        val widthPx: Int = 0,
        val heightPx: Int = 0,
        val alt: String = "",
        override val sourceChapterIndex: Int = -1,
        override val sourceBlockIndex: Int = -1,
        override val sourceBlockId: String = "",
    ) : TextBlock

    data class Math(
        override val index: Int,
        override val lineIndex: Int,
        override val progression: Double,
        val format: IrMathFormat,
        val display: Boolean = true,
        val source: String,
        override val sourceChapterIndex: Int = -1,
        override val sourceBlockIndex: Int = -1,
        override val sourceBlockId: String = "",
    ) : TextBlock

    data class ThematicBreak(
        override val index: Int,
        override val lineIndex: Int,
        override val progression: Double,
        override val sourceChapterIndex: Int = -1,
        override val sourceBlockIndex: Int = -1,
        override val sourceBlockId: String = "",
    ) : TextBlock

    data class PageBreak(
        override val index: Int,
        override val lineIndex: Int,
        override val progression: Double,
        override val sourceChapterIndex: Int = -1,
        override val sourceBlockIndex: Int = -1,
        override val sourceBlockId: String = "",
    ) : TextBlock
}

/** Fully analyzed TXT/Markdown document derived without modifying the source file. */
data class AnalyzedTextBook(
    val blocks: List<TextBlock>,
    val tocItems: List<TocItem>,
    val headings: List<DetectedHeading>,
    val suggestedTitle: String?,
)

/** Optional on-device language model advisor for ambiguous headings and titles. */
data class LlmSuggestionResult(
    val available: Boolean,
    val suggestedTitle: String? = null,
    val suggestedHeadings: List<DetectedHeading> = emptyList(),
    val statusMessage: String = "",
)

/** Result of asking local AI whether a book's current title should be cleaned up. */
data class LocalAiTitleResult(
    val available: Boolean,
    val shouldChange: Boolean = false,
    val suggestedTitle: String? = null,
    val statusMessage: String = "",
)

interface LocalLlmAdvisor {
    suspend fun availability(): LocalAiAvailability =
        LocalAiAvailability(
            isAvailable = false,
            activeBackend = LocalAiBackend.OFF,
            activeLabel = "No local AI model",
            detail = "Install a LiteRT-LM model or use a device with system AI.",
        )

    suspend fun suggestBookTitle(
        currentTitle: String,
        sampleText: String,
    ): LocalAiTitleResult = LocalAiTitleResult(available = false)

    suspend fun suggestPattern(
        fileName: String,
        sampleText: String,
    ): LocalAiPatternResult =
        LocalAiPatternResult(
            available = false,
            statusMessage = "No local AI model installed. Using heuristics.",
        )

    suspend fun suggestStructure(
        fileName: String,
        sampleText: String,
        existingHeadings: List<DetectedHeading>,
    ): LlmSuggestionResult

    suspend fun translateText(
        text: String,
        targetLanguageName: String,
        targetLanguageCode: String,
    ): LocalAiTranslationResult =
        LocalAiTranslationResult(
            success = false,
            errorMessage = "No local AI model installed.",
            needsSetup = true,
        )

    suspend fun analyzeDialogueBatch(
        items: List<DialogueBatchItem>,
        knownCast: Map<String, DialogueGender>,
        backendOverride: LocalAiBackend = LocalAiBackend.AUTO,
        modelIdOverride: String? = null,
    ): DialogueBatchResult =
        DialogueBatchResult(
            success = false,
            errorMessage = "No local AI model installed.",
        )

    suspend fun profileBookCast(
        dialogueSnippets: List<String>,
        candidates: List<CastEvidenceCandidate>,
        languageHint: String,
        backendOverride: LocalAiBackend = LocalAiBackend.AUTO,
        modelIdOverride: String? = null,
    ): CastProfileResult =
        CastProfileResult(
            success = false,
            errorMessage = "No local AI model installed.",
        )
}

/** Persistence contract for per-book heading detection rules and undo history. */
interface TextStructureRepository {
    fun observeRuleConfig(bookId: BookId): Flow<HeadingRuleConfig?>

    suspend fun getRuleConfig(bookId: BookId): HeadingRuleConfig?

    suspend fun saveRuleConfig(
        config: HeadingRuleConfig,
        initialConfig: HeadingRuleConfig? = null,
    )

    suspend fun undoLastRuleConfig(bookId: BookId): HeadingRuleConfig?
}

/** Pure-Kotlin analyzer implementing Phase 8/9 TXT, Markdown, heading, and title rules. */
object TextBookAnalyzer {
    private const val MAX_SUGGESTED_TITLE_LENGTH = 80
    private const val MAX_TITLE_SCAN_LINES = 20
    private const val BODY_TEXT_PUNCTUATION_LIMIT = 2
    private const val MAX_SINGLE_BLOCK_CHARS = 1_200
    private const val MAX_AUTO_SCAN_NON_BLANK_LINES = 2_000
    private const val MAX_AUTO_HEADING_LINE_LENGTH = 100

    private val markdownHeadingRegex = Regex("^ {0,3}(#{1,6})[ \\t]+(.+?)\\s*#*$")
    private val fenceRegex = Regex("^ {0,3}(```|~~~)(.*)$")
    private val unorderedListRegex = Regex("^[ \\t]*([-*+])[ \\t]+(.+)$")
    private val orderedListRegex = Regex("^[ \\t]*([0-9]+\\.)[ \\t]+(.+)$")
    private val blockQuoteRegex = Regex("^[ \\t]*>[ \\t]?(.*)$")
    private val thematicBreakRegex = Regex("^ {0,3}(?:(\\*[ \\t]*){3,}|(-[ \\t]*){3,}|(_[ \\t]*){3,})$")

    fun inferBestRule(
        lines: List<String>,
        format: BookFormat = BookFormat.TXT,
    ): TxtTocRule? {
        val counts = IntArray(LegadoTxtTocRules.rules.size)
        var scannedNonBlank = 0
        var inFence = false

        for (i in lines.indices) {
            val line = lines[i]
            if (format == BookFormat.MARKDOWN && fenceRegex.matches(line)) {
                inFence = !inFence
                continue
            }
            if (inFence) continue
            val trimmed = line.trim()
            if (trimmed.isEmpty()) continue
            scannedNonBlank += 1
            if (scannedNonBlank > MAX_AUTO_SCAN_NON_BLANK_LINES) break
            if (format == BookFormat.MARKDOWN && markdownHeadingRegex.matches(line)) continue
            if (LegadoTxtTocRules.inlineBodyNumberRegex.containsMatchIn(line)) continue
            if (trimmed.length > MAX_AUTO_HEADING_LINE_LENGTH) continue

            val prevBlank = isBlankOrEdge(lines, i - 1)
            val nextBlank = isBlankOrEdge(lines, i + 1)

            for (rIdx in LegadoTxtTocRules.rules.indices) {
                val rule = LegadoTxtTocRules.rules[rIdx]
                if (rule.requireIsolated && !(prevBlank && nextBlank)) continue
                if (!LegadoTxtTocRules.passesHeadingGuards(trimmed, rule.maxLineLength, rule.allowExclamationQuestionEnd)) {
                    continue
                }
                if (rule.regex.matches(line)) {
                    counts[rIdx] += 1
                    break
                }
            }
        }

        var bestRule: TxtTocRule? = null
        var bestScore = 0
        for (rIdx in LegadoTxtTocRules.rules.indices) {
            val rule = LegadoTxtTocRules.rules[rIdx]
            val hits = counts[rIdx]
            if (hits >= rule.minMatches) {
                val score = hits * rule.priorityWeight
                if (score > bestScore) {
                    bestScore = score
                    bestRule = rule
                }
            }
        }
        return bestRule
    }

    fun inferBestPreset(
        lines: List<String>,
        format: BookFormat = BookFormat.TXT,
    ): HeadingPreset? = inferBestRule(lines, format)?.mappedPreset

    fun compilePattern(config: HeadingRuleConfig): Result<Regex?> {
        if (config.detectionMode == HeadingDetectionMode.OFF ||
            !config.detectChaptersEnabled ||
            (
                config.detectionMode == HeadingDetectionMode.HEURISTICS &&
                    (config.preset == HeadingPreset.OFF || config.preset == HeadingPreset.AUTO)
            ) ||
            (
                config.detectionMode == HeadingDetectionMode.AUTO &&
                    config.customRegex.isBlank() &&
                    (config.preset == HeadingPreset.OFF || config.preset == HeadingPreset.AUTO)
            )
        ) {
            return Result.success(null)
        }
        val rawPattern =
            when {
                (config.detectionMode == HeadingDetectionMode.AI_PATTERN || config.detectionMode == HeadingDetectionMode.AUTO) &&
                    config.customRegex.isNotBlank() ->
                    config.customRegex.trim()
                config.detectionMode == HeadingDetectionMode.AI_FULL ->
                    ""
                config.preset == HeadingPreset.CUSTOM ->
                    config.customRegex.trim()
                else ->
                    config.preset.pattern.orEmpty()
            }
        if (rawPattern.isEmpty()) {
            return if (config.detectionMode == HeadingDetectionMode.HEURISTICS && config.preset == HeadingPreset.CUSTOM) {
                Result.failure(IllegalArgumentException("Enter a regular expression for the custom preset."))
            } else {
                Result.success(null)
            }
        }
        return try {
            val options =
                if (
                    config.preset == HeadingPreset.ENGLISH_CHAPTER &&
                    (
                        config.detectionMode == HeadingDetectionMode.HEURISTICS ||
                            (config.detectionMode == HeadingDetectionMode.AUTO && config.customRegex.isBlank())
                    )
                ) {
                    setOf(RegexOption.IGNORE_CASE)
                } else {
                    emptySet()
                }
            Result.success(Regex(rawPattern, options))
        } catch (ex: PatternSyntaxException) {
            val detail = ex.description ?: "Invalid regular expression"
            Result.failure(IllegalArgumentException("Invalid regex: $detail"))
        }
    }

    internal fun resolveMatcher(
        sampleLines: List<String>,
        format: BookFormat,
        config: HeadingRuleConfig,
    ): Result<CompiledHeadingMatcher?> {
        if (config.detectionMode == HeadingDetectionMode.OFF || !config.detectChaptersEnabled) {
            return Result.success(null)
        }
        val isAutoPreset =
            config.preset == HeadingPreset.AUTO &&
                (
                    config.detectionMode == HeadingDetectionMode.HEURISTICS ||
                        (config.detectionMode == HeadingDetectionMode.AUTO && config.customRegex.isBlank())
                )
        if (isAutoPreset) {
            val inferredRule = inferBestRule(sampleLines, format) ?: return Result.success(null)
            return Result.success(
                CompiledHeadingMatcher(
                    primaryRegex = inferredRule.regex,
                    companionRegex = LegadoTxtTocRules.companionStructuralRegex,
                    inferredPreset = inferredRule.mappedPreset,
                    matchedRuleId = inferredRule.id,
                    requireIsolated = inferredRule.requireIsolated,
                    applyHeuristicGuards = true,
                    maxLineLength = inferredRule.maxLineLength,
                    allowExclamationQuestionEnd = inferredRule.allowExclamationQuestionEnd,
                ),
            )
        }
        val patternResult = compilePattern(config)
        val compiled = patternResult.getOrElse { return Result.failure(it) } ?: return Result.success(null)
        return Result.success(
            CompiledHeadingMatcher(
                primaryRegex = compiled,
                companionRegex = null,
                inferredPreset = null,
                matchedRuleId = null,
                requireIsolated = config.preset == HeadingPreset.NUMBERED_LINE,
                applyHeuristicGuards = false,
            ),
        )
    }

    fun preview(
        rawText: String,
        format: BookFormat,
        fallbackFileName: String,
        config: HeadingRuleConfig,
    ): HeadingPreviewResult {
        val lines = normalizeLines(rawText)
        val matcherResult = resolveMatcher(lines, format, config)
        val matcher =
            matcherResult.getOrElse { err ->
                return HeadingPreviewResult(
                    isValid = false,
                    errorMessage = err.message ?: "Invalid heading pattern",
                    suggestedTitle = suggestTitle(rawText, format, fallbackFileName, config.suggestTitleEnabled),
                    headings = emptyList(),
                    inferredPreset = null,
                )
            }
        val headings = detectHeadings(lines, format, matcher)
        return HeadingPreviewResult(
            isValid = true,
            suggestedTitle = suggestTitle(rawText, format, fallbackFileName, config.suggestTitleEnabled),
            headings = headings,
            inferredPreset = matcher?.inferredPreset,
        )
    }

    fun analyze(
        rawText: String,
        format: BookFormat,
        fallbackFileName: String,
        config: HeadingRuleConfig,
        llmAcceptedHeadings: List<DetectedHeading> = emptyList(),
    ): AnalyzedTextBook {
        val lines = normalizeLines(rawText)
        val matcher = resolveMatcher(lines, format, config).getOrNull()
        val detected = detectHeadings(lines, format, matcher).toMutableList()
        val existingLines = detected.mapTo(mutableSetOf()) { it.lineIndex }
        for (extra in llmAcceptedHeadings) {
            if (extra.lineIndex in config.acceptedLlmHeadingLines &&
                extra.lineIndex !in config.rejectedLlmHeadingLines &&
                existingLines.add(extra.lineIndex)
            ) {
                detected += extra
            }
        }
        detected.sortBy { it.lineIndex }
        val headingByLine = detected.associateBy { it.lineIndex }

        val blocks = parseBlocks(lines, format, headingByLine)
        val tocItems =
            detected.map { heading ->
                TocItem(
                    href = "line:${heading.lineIndex}",
                    title = heading.text,
                    level = (heading.level - 1).coerceAtLeast(0),
                )
            }
        val title = suggestTitle(rawText, format, fallbackFileName, config.suggestTitleEnabled)
        return AnalyzedTextBook(
            blocks = blocks,
            tocItems = tocItems,
            headings = detected,
            suggestedTitle = title,
        )
    }

    fun suggestTitle(
        rawText: String,
        format: BookFormat,
        fallbackFileName: String,
        suggestTitleEnabled: Boolean,
    ): String {
        val cleanFallback =
            fallbackFileName
                .substringBeforeLast('.')
                .trim()
                .ifBlank { "Untitled Book" }
        if (!suggestTitleEnabled) return cleanFallback

        val lines = normalizeLines(rawText)
        if (format == BookFormat.MARKDOWN) {
            var inFence = false
            for (line in lines) {
                if (fenceRegex.matches(line)) {
                    inFence = !inFence
                    continue
                }
                if (inFence) continue
                val match = markdownHeadingRegex.matchEntire(line)
                if (match != null && match.groupValues[1].length == 1) {
                    val h1 = match.groupValues[2].trim()
                    if (h1.isNotEmpty()) return h1.take(MAX_SUGGESTED_TITLE_LENGTH)
                }
            }
        }

        val candidates =
            lines
                .take(MAX_TITLE_SCAN_LINES)
                .map { it.trim() }
                .filter { it.isNotEmpty() }
        val firstLine = candidates.firstOrNull() ?: return cleanFallback
        if (TextEncodingDetector.looksGarbled(firstLine)) return cleanFallback
        val openingTitle = candidates.firstOrNull(::isPlausibleOpeningTitle)
        return openingTitle?.take(MAX_SUGGESTED_TITLE_LENGTH) ?: cleanFallback
    }

    fun String.isSpeechBoundary(index: Int): Boolean =
        when (this[index]) {
            '.' -> getOrNull(index - 1)?.isDigit() != true || getOrNull(index + 1)?.isDigit() != true
            '!', '?', '。', '！', '？' -> true
            else -> false
        }

    fun toTtsSentences(
        book: AnalyzedTextBook,
        format: BookFormat,
        maxSentences: Int = 2_000,
        startLineIndex: Int = 0,
        targetLine: Int = startLineIndex,
        targetOffset: Int = 0,
    ): List<TtsSentence> {
        val result = ArrayDeque<TtsSentence>()
        val historyLimit = maxSentences / 2
        val useOffsets = format == BookFormat.TXT || format == BookFormat.MARKDOWN
        var idx = 0
        var previousLine = -1
        var nextBlockOffset = 0
        // Find the first split of the requested line, including when several blocks share it.
        var first = book.blocks.binarySearch { if (it.lineIndex < startLineIndex) -1 else 1 }.inv()
        if (useOffsets && (targetLine > startLineIndex || targetOffset > 0)) {
            // Only skip complete splits with known source offsets. Older blocks need forward counting.
            var from =
                book.blocks
                    .binarySearch { block ->
                        val beforeOffset =
                            block.lineIndex == targetLine && block is TextBlock.Paragraph &&
                                block.lineOffset != null && block.lineOffset + block.text.length <= targetOffset
                        if (block.lineIndex < targetLine || beforeOffset) -1 else 1
                    }.inv()
            // Walk back only until enough complete sentences are available for Previous.
            var remaining = historyLimit
            while (from > first && remaining > 0) {
                val block = book.blocks[--from]
                if (block is TextBlock.Paragraph && block.lineOffset != null) {
                    // Each nonblank split produces at least one chunk, even without punctuation.
                    val stops = block.text.indices.count { block.text.isSpeechBoundary(it) }
                    remaining -= if (stops == 0 && block.text.isNotBlank()) 1 else stops
                    if (remaining <= 0) first = from
                }
            }
        }
        for (index in first until book.blocks.size) {
            if (result.size >= maxSentences) break
            val block = book.blocks[index]
            val raw =
                when (block) {
                    is TextBlock.Heading -> block.text
                    is TextBlock.Paragraph -> block.text
                    is TextBlock.ListItem -> block.text
                    is TextBlock.BlockQuote -> block.text
                    is TextBlock.Table -> block.rows.joinToString(". ") { it.joinToString(", ") }
                    is TextBlock.Svg -> block.alt
                    is TextBlock.Math -> ""
                    is TextBlock.CodeBlock, is TextBlock.Image, is TextBlock.ThematicBreak, is TextBlock.PageBreak -> ""
                }
            val blockOffset =
                (block as? TextBlock.Paragraph)?.lineOffset ?: if (block.lineIndex == previousLine) nextBlockOffset else 0
            previousLine = block.lineIndex
            nextBlockOffset = blockOffset + raw.length
            var cursor = 0
            while (cursor < raw.length) {
                if (result.size >= maxSentences) break
                if (raw[cursor].isWhitespace()) {
                    cursor++
                    continue
                }
                val start = cursor
                while (cursor < raw.length && !raw.isSpeechBoundary(cursor)) cursor++
                if (cursor < raw.length) cursor++
                val chunk = raw.substring(start, cursor).trimEnd()
                val locator =
                    LocatorData(
                        href = "line:${block.lineIndex}",
                        type = format.mimeType,
                        position = if (useOffsets) blockOffset + start else null,
                        progression = block.progression,
                        totalProgression = block.progression,
                        highlightText = chunk,
                    )
                // Reserve forward playback even when the lookback contains thousands of sentences.
                val beforeTarget =
                    block.lineIndex < targetLine ||
                        (block.lineIndex == targetLine && useOffsets && blockOffset + start + chunk.length <= targetOffset)
                result += TtsSentence(index = idx++, text = chunk, locator = locator)
                if (beforeTarget && result.size > historyLimit) result.removeFirst()
            }
        }
        return if (idx == result.size) result else result.mapIndexed { index, sentence -> sentence.copy(index = index) }
    }

    private fun detectHeadings(
        lines: List<String>,
        format: BookFormat,
        matcher: CompiledHeadingMatcher?,
    ): List<DetectedHeading> {
        val headings = mutableListOf<DetectedHeading>()
        val seenLines = mutableSetOf<Int>()
        var inFence = false

        for (i in lines.indices) {
            val line = lines[i]
            if (format == BookFormat.MARKDOWN && fenceRegex.matches(line)) {
                inFence = !inFence
                continue
            }
            if (inFence) continue

            if (format == BookFormat.MARKDOWN) {
                val mdMatch = markdownHeadingRegex.matchEntire(line)
                if (mdMatch != null) {
                    val level = mdMatch.groupValues[1].length
                    val text = mdMatch.groupValues[2].trim()
                    if (text.isNotEmpty() && seenLines.add(i)) {
                        headings +=
                            DetectedHeading(
                                lineIndex = i,
                                text = text,
                                level = level,
                                beforeContext = contextLine(lines, i - 1),
                                afterContext = contextLine(lines, i + 1),
                                source = HeadingSource.EXPLICIT_MARKDOWN,
                            )
                    }
                    continue
                }
            }

            if (matcher == null) continue
            val trimmed = line.trim()
            if (trimmed.isEmpty()) continue

            val prevBlank = isBlankOrEdge(lines, i - 1)
            val nextBlank = isBlankOrEdge(lines, i + 1)
            val isMarkdown = format == BookFormat.MARKDOWN
            val isMarkdownListLine = isMarkdown && isListLine(line)
            if (isMarkdownListLine && !(matcher.requireIsolated && prevBlank && nextBlank)) continue

            if (matcher.matchesLine(line, prevBlank = prevBlank, nextBlank = nextBlank, isMarkdown = isMarkdown) &&
                seenLines.add(i)
            ) {
                headings +=
                    DetectedHeading(
                        lineIndex = i,
                        text = trimmed,
                        level = 2,
                        beforeContext = contextLine(lines, i - 1),
                        afterContext = contextLine(lines, i + 1),
                        source = HeadingSource.PATTERN,
                    )
            }
        }
        return headings
    }

    private fun parseBlocks(
        lines: List<String>,
        format: BookFormat,
        headingByLine: Map<Int, DetectedHeading>,
    ): List<TextBlock> {
        val blocks = mutableListOf<TextBlock>()
        val totalLines = lines.size.coerceAtLeast(1)
        val paragraphLines = mutableListOf<String>()
        var paragraphStart = 0
        var blockIndex = 0
        var i = 0

        fun flushParagraph() {
            if (paragraphLines.isNotEmpty()) {
                val joined = paragraphLines.joinToString("\n").trim()
                if (joined.isNotEmpty()) {
                    var offset = 0
                    for (chunk in TextBookIndexer.splitOversizedParagraph(joined, MAX_SINGLE_BLOCK_CHARS)) {
                        blocks +=
                            TextBlock.Paragraph(
                                index = blockIndex++,
                                lineIndex = paragraphStart,
                                progression = paragraphStart.toDouble() / totalLines,
                                text = chunk,
                                lineOffset = offset,
                            )
                        offset += chunk.length
                    }
                }
                paragraphLines.clear()
            }
        }

        while (i < lines.size) {
            val line = lines[i]
            val progression = i.toDouble() / totalLines

            if (format == BookFormat.MARKDOWN) {
                val fenceMatch = fenceRegex.matchEntire(line)
                if (fenceMatch != null) {
                    flushParagraph()
                    val fence = fenceMatch.groupValues[1]
                    val language = fenceMatch.groupValues[2].trim()
                    val startLine = i
                    val codeLines = mutableListOf<String>()
                    i += 1
                    while (i < lines.size && !lines[i].trimStart().startsWith(fence)) {
                        codeLines += lines[i]
                        i += 1
                    }
                    blocks +=
                        TextBlock.CodeBlock(
                            index = blockIndex++,
                            lineIndex = startLine,
                            progression = progression,
                            language = language,
                            code = codeLines.joinToString("\n"),
                        )
                    i += 1
                    continue
                }
            }

            val heading = headingByLine[i]
            if (heading != null) {
                flushParagraph()
                blocks +=
                    TextBlock.Heading(
                        index = blockIndex++,
                        lineIndex = i,
                        progression = progression,
                        level = heading.level,
                        text = heading.text,
                        source = heading.source,
                    )
                i += 1
                continue
            }

            if (line.isBlank()) {
                flushParagraph()
                i += 1
                continue
            }

            if (format == BookFormat.MARKDOWN) {
                if (thematicBreakRegex.matches(line)) {
                    flushParagraph()
                    blocks += TextBlock.ThematicBreak(blockIndex++, i, progression)
                    i += 1
                    continue
                }
                val quoteMatch = blockQuoteRegex.matchEntire(line)
                if (quoteMatch != null) {
                    flushParagraph()
                    blocks +=
                        TextBlock.BlockQuote(
                            index = blockIndex++,
                            lineIndex = i,
                            progression = progression,
                            text = quoteMatch.groupValues[1].trim(),
                        )
                    i += 1
                    continue
                }
                val unordered = unorderedListRegex.matchEntire(line)
                val ordered = orderedListRegex.matchEntire(line)
                if (unordered != null || ordered != null) {
                    flushParagraph()
                    val match = unordered ?: ordered!!
                    blocks +=
                        TextBlock.ListItem(
                            index = blockIndex++,
                            lineIndex = i,
                            progression = progression,
                            marker = match.groupValues[1],
                            text = match.groupValues[2].trim(),
                        )
                    i += 1
                    continue
                }
            }

            if (format == BookFormat.TXT) {
                // Treat each non-blank line as its own paragraph so novels without blank lines
                // between paragraphs (common in Chinese TXT files) never collapse into a giant
                // single Text() block that freezes StaticLayout/ANR.
                flushParagraph()
                var offset = 0
                for (piece in TextBookIndexer.splitOversizedParagraph(line.trimEnd(), MAX_SINGLE_BLOCK_CHARS)) {
                    blocks += TextBlock.Paragraph(blockIndex++, i, progression, piece, lineOffset = offset)
                    offset += piece.length
                }
                i += 1
                continue
            }

            if (paragraphLines.isEmpty()) {
                paragraphStart = i
            }
            paragraphLines += line.trimEnd()
            i += 1
        }
        flushParagraph()
        return blocks
    }

    private fun isListLine(line: String): Boolean = unorderedListRegex.matches(line) || orderedListRegex.matches(line)

    private fun isBlankOrEdge(
        lines: List<String>,
        index: Int,
    ): Boolean = index < 0 || index >= lines.size || lines[index].isBlank()

    private fun contextLine(
        lines: List<String>,
        index: Int,
    ): String = if (index in lines.indices) lines[index].trim().take(MAX_SUGGESTED_TITLE_LENGTH) else ""

    private fun isPlausibleOpeningTitle(line: String): Boolean {
        if (line.length !in 2..MAX_SUGGESTED_TITLE_LENGTH) return false
        if (line.startsWith("#")) return false
        if (TextEncodingDetector.looksGarbled(line)) return false
        val sentencePunct = line.count { it == '.' || it == '!' || it == '?' || it == '。' }
        if (sentencePunct >= BODY_TEXT_PUNCTUATION_LIMIT) return false
        if (line.endsWith(".") && !line.startsWith("Chapter", ignoreCase = true)) return false
        return true
    }

    private fun normalizeLines(raw: String): List<String> =
        raw
            .removePrefix("\uFEFF")
            .replace("\r\n", "\n")
            .replace("\r", "\n")
            .split('\n')
}

data class TextTableCell(
    val text: String,
    val spans: List<IrTextSpan> = emptyList(),
    val align: IrTextAlign = IrTextAlign.INHERIT,
    val isHeader: Boolean = false,
    val headerScope: IrTableHeaderScope = IrTableHeaderScope.NONE,
    val colSpan: Int = 1,
    val rowSpan: Int = 1,
)

/**
 * Per-block view of an enclosing figure/box/callout layout group so long groups remain pageable
 * across page breaks while preserving alignment, width, padding, borders, and single-caption rendering.
 */
data class TextBlockGroupInfo(
    val groupId: Int,
    val kind: IrLayoutGroupKind,
    val isFirstInGroup: Boolean,
    val isLastInGroup: Boolean,
    val isCaption: Boolean = false,
    val align: IrTextAlign = IrTextAlign.INHERIT,
    val width: IrCssLength = IrCssLength.ABSENT,
    val maxWidth: IrCssLength = IrCssLength.ABSENT,
    val paddingTop: IrCssLength = IrCssLength.ABSENT,
    val paddingBottom: IrCssLength = IrCssLength.ABSENT,
    val paddingStart: IrCssLength = IrCssLength.ABSENT,
    val paddingEnd: IrCssLength = IrCssLength.ABSENT,
    val marginTop: IrCssLength = IrCssLength.ABSENT,
    val marginBottom: IrCssLength = IrCssLength.ABSENT,
    val borderWidthPxX100: Int = 0,
    val borderStyle: IrBorderStyleKind = IrBorderStyleKind.NONE,
    val borderColorArgb: Int = 0,
    val backgroundColorArgb: Int = 0,
)
