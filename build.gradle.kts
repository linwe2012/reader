plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.android.library) apply false
    alias(libs.plugins.android.test) apply false
    alias(libs.plugins.kotlin.compose) apply false
    alias(libs.plugins.kotlin.jvm) apply false
    alias(libs.plugins.ksp) apply false
    alias(libs.plugins.hilt) apply false
    alias(libs.plugins.androidx.baselineprofile) apply false
}

val isCi = providers.environmentVariable("CI").map { it.equals("true", ignoreCase = true) }.orElse(false).get()
val isMac = providers.systemProperty("os.name").map { it.startsWith("Mac", ignoreCase = true) }.orElse(false).get()
val customBuildRoot =
    providers
        .environmentVariable("READER_BUILD_DIR")
        .orNull
        ?.takeIf { it.isNotBlank() }
        ?: if (isMac && !isCi) "${providers.systemProperty("user.home").get()}/Library/Caches/reader/build" else null

if (customBuildRoot != null) {
    allprojects {
        val relPath = path.trimStart(':').replace(':', '/').ifEmpty { "root" }
        layout.buildDirectory.set(file("$customBuildRoot/$relPath"))
    }
}

fun cliConfiguration(name: String) = configurations.create(name) {
    isCanBeConsumed = false
    isCanBeResolved = true
    attributes.attribute(
        org.gradle.api.attributes.Bundling.BUNDLING_ATTRIBUTE,
        objects.named(org.gradle.api.attributes.Bundling.EXTERNAL),
    )
}

val ktlintRuntime = configurations.create("ktlintRuntime") {
    isCanBeConsumed = false
    isCanBeResolved = true
    attributes.attribute(
        org.gradle.api.attributes.Bundling.BUNDLING_ATTRIBUTE,
        objects.named(org.gradle.api.attributes.Bundling.SHADOWED),
    )
}
val detektRuntime = cliConfiguration("detektRuntime")
dependencies {
    ktlintRuntime("com.pinterest.ktlint:ktlint-cli:1.7.1")
    detektRuntime("io.gitlab.arturbosch.detekt:detekt-cli:1.23.8")
}

val kotlinSourceRoots = listOf(
    "app/src",
    "core/model/src",
    "core/database/src",
    "core/ui/src",
    "core/network/src",
    "feature/library/src",
    "feature/reader/src",
    "feature/sources/src",
    "feature/tts/src",
    "baselineprofile/src",
).map { layout.projectDirectory.dir(it).asFile }.filter { it.isDirectory }.map { it.absolutePath }

tasks.register<JavaExec>("ktlintCheck") {
    group = "verification"
    description = "Checks Kotlin formatting in project source files."
    classpath = ktlintRuntime
    mainClass.set("com.pinterest.ktlint.Main")
    args("--relative", "--", *kotlinSourceRoots.toTypedArray())
}

tasks.register<JavaExec>("ktlintFormat") {
    group = "formatting"
    description = "Formats Kotlin source files with ktlint."
    classpath = ktlintRuntime
    mainClass.set("com.pinterest.ktlint.Main")
    args("--format", "--relative", "--", *kotlinSourceRoots.toTypedArray())
}

tasks.register<JavaExec>("detekt") {
    group = "verification"
    description = "Runs detekt static analysis over Kotlin source files."
    classpath = detektRuntime
    mainClass.set("io.gitlab.arturbosch.detekt.cli.Main")
    args(
        "--input",
        kotlinSourceRoots.joinToString(","),
        "--config",
        layout.projectDirectory.file("config/detekt.yml").asFile.absolutePath,
    )
}

@CacheableTask
abstract class CheckTranslationsTask : DefaultTask() {
    @get:InputFiles
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val resourceFiles: ConfigurableFileCollection

    @get:InputFiles
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val kotlinFiles: ConfigurableFileCollection

    @get:OutputFile
    abstract val reportFile: RegularFileProperty

    @TaskAction
    fun check() {
        val violations = mutableListOf<String>()
        val requiredLocales = listOf("values", "values-zh-rCN", "values-ja", "values-fr", "values-es")
        val formatSpecRegex = Regex("""%(?:\d+\$)?[-#+ 0,(]*(?:\d+)?(?:\.\d+)?[a-zA-Z]""")

        // 1. Validate 5-locale XML key parity and format specifiers per res/ root
        val resByRoot = resourceFiles.files.filter { it.isFile }.groupBy { it.parentFile.parentFile.path }
        val docFactory = javax.xml.parsers.DocumentBuilderFactory.newInstance()
        for ((resRoot, files) in resByRoot.toSortedMap()) {
            val byLocale = files.associateBy { it.parentFile.name }
            val defaultFile = byLocale["values"] ?: continue
            val defaultStrings = parseTranslatableStrings(docFactory, defaultFile)
            for (locale in requiredLocales) {
                val localeFile = byLocale[locale]
                if (localeFile == null) {
                    violations += "[xml] Missing $locale/strings.xml under $resRoot"
                    continue
                }
                if (locale == "values") continue
                val localeStrings = parseTranslatableStrings(docFactory, localeFile)
                val missing = defaultStrings.keys - localeStrings.keys
                val extra = localeStrings.keys - defaultStrings.keys
                missing.sorted().forEach { key ->
                    violations += "[xml] $locale/strings.xml missing key '$key' (present in values/strings.xml)"
                }
                extra.sorted().forEach { key ->
                    violations += "[xml] $locale/strings.xml has extra key '$key' (not in values/strings.xml)"
                }
                for (key in defaultStrings.keys.intersect(localeStrings.keys).sorted()) {
                    val expectedSpecs = extractFormatSpecs(defaultStrings.getValue(key), formatSpecRegex)
                    val actualSpecs = extractFormatSpecs(localeStrings.getValue(key), formatSpecRegex)
                    if (expectedSpecs != actualSpecs) {
                        violations +=
                            "[xml] $locale/strings.xml key '$key' format specifiers mismatch: expected $expectedSpecs, found $actualSpecs"
                    }
                }
            }
        }

        // 2. Scan Compose UI Kotlin files for hardcoded user-facing string literals
        val directUiCallRegex = Regex("""\b(?:Text|SettingsSectionLabel)\s*\(\s*"((?:[^"\\]|\\.)*)"""")
        val namedUiParamRegex =
            Regex("""\b(?:text|title|subtitle|placeholder|retryLabel|contentDescription|label)\s*=\s*"((?:[^"\\]|\\.)*)"""")
        val itemsListRegex = Regex("""\bitems\s*=\s*listOf\s*\(([^)]*)\)""")
        val quotedStringRegex = Regex(""""((?:[^"\\]|\\.)*)"""")
        val animationContextRegex =
            Regex("""\b(?:animate\w*AsState|AnimatedContent|AnimatedVisibility|updateTransition|rememberInfiniteTransition|animateFloat|animateColor|animateDp|animateInt|animateOffset|animateRect|animateSize)\b""")
        val allowedNonTranslatable =
            setOf(
                "Aa", "UTF-8", "PDF", "EPUB", "TXT", "MD", "TTS", "SMB", "OPDS",
                "URL", "HTTP", "HTTPS", "GBK", "OLED", "DPI", "AI", "LLM",
                "GB", "MB", "KB", "ms", "px", "dp", "sp",
            )

        for (file in kotlinFiles.files.sortedBy { it.path }) {
            if (!file.isFile || file.name == "ThemeStudioScreen.kt") continue
            val lines = file.readLines()
            var inBlockComment = false
            var inPreviewAnnotation = false
            for (i in lines.indices) {
                val rawLine = lines[i]
                val trimmed = rawLine.trim()
                if (inBlockComment) {
                    if (trimmed.contains("*/")) inBlockComment = false
                    continue
                }
                if (trimmed.startsWith("/*")) {
                    if (!trimmed.contains("*/")) inBlockComment = true
                    continue
                }
                if (trimmed.startsWith("//") || rawLine.contains("i18n-ignore")) continue
                if (trimmed.startsWith("@Preview")) {
                    inPreviewAnnotation = true
                    continue
                }
                if (inPreviewAnnotation && trimmed.startsWith("fun ")) {
                    inPreviewAnnotation = false
                }
                if (trimmed.contains("textMeasurer.measure")) continue

                val codePart = rawLine.substringBefore("//")

                // Direct Text("...") / SettingsSectionLabel("...")
                for (match in directUiCallRegex.findAll(codePart)) {
                    val literal = match.groupValues[1]
                    if (isTranslatableUiLiteral(literal, allowedNonTranslatable)) {
                        violations += "[kt] ${file.name}:${i + 1}: hardcoded UI string \"$literal\""
                    }
                }

                // Multiline Text(\n "...") or SettingsSectionLabel(\n "...")
                if (i > 0 && Regex("""^\s*"((?:[^"\\]|\\.)*)"""").containsMatchIn(codePart)) {
                    val prevTrimmed = lines[i - 1].trim()
                    if (prevTrimmed.endsWith("Text(") || prevTrimmed.endsWith("SettingsSectionLabel(")) {
                        val literal = Regex("""^\s*"((?:[^"\\]|\\.)*)"""").find(codePart)?.groupValues?.get(1).orEmpty()
                        if (isTranslatableUiLiteral(literal, allowedNonTranslatable)) {
                            violations += "[kt] ${file.name}:${i + 1}: hardcoded multiline UI string \"$literal\""
                        }
                    }
                }

                // Named UI parameters (text =, title =, subtitle =, etc.)
                for (match in namedUiParamRegex.findAll(codePart)) {
                    val fullMatch = match.value
                    val literal = match.groupValues[1]
                    if (!isTranslatableUiLiteral(literal, allowedNonTranslatable)) continue
                    if (fullMatch.startsWith("label")) {
                        val windowStart = (i - 25).coerceAtLeast(0)
                        val isAnimLabel =
                            (windowStart..i).any { idx -> animationContextRegex.containsMatchIn(lines[idx]) }
                        if (isAnimLabel) continue
                    }
                    violations += "[kt] ${file.name}:${i + 1}: hardcoded UI parameter $fullMatch"
                }

                // items = listOf("...", "...")
                for (match in itemsListRegex.findAll(codePart)) {
                    val args = match.groupValues[1]
                    for (q in quotedStringRegex.findAll(args)) {
                        val literal = q.groupValues[1]
                        if (isTranslatableUiLiteral(literal, allowedNonTranslatable)) {
                            violations += "[kt] ${file.name}:${i + 1}: hardcoded UI list item \"$literal\""
                        }
                    }
                }
            }
        }

        val out = reportFile.get().asFile
        out.parentFile.mkdirs()
        if (violations.isNotEmpty()) {
            val report =
                buildString {
                    appendLine("Translation check failed with ${violations.size} issue(s):")
                    violations.forEach { appendLine("  - $it") }
                    appendLine()
                    appendLine("Move user-facing strings to all 5 core/ui/src/main/res/values*/strings.xml files")
                    appendLine("and load them via stringResource(...), or append '// i18n-ignore' for non-translatable symbols.")
                }
            out.writeText(report)
            throw GradleException(report)
        }
        out.writeText("OK: ${resourceFiles.files.size} XML files and ${kotlinFiles.files.size} Kotlin files verified.\n")
    }

    private fun parseTranslatableStrings(
        factory: javax.xml.parsers.DocumentBuilderFactory,
        file: File,
    ): Map<String, String> {
        val doc = factory.newDocumentBuilder().parse(file)
        val nodes = doc.getElementsByTagName("string")
        val result = linkedMapOf<String, String>()
        for (i in 0 until nodes.length) {
            val el = nodes.item(i) as? org.w3c.dom.Element ?: continue
            if (el.getAttribute("translatable").equals("false", ignoreCase = true)) continue
            val name = el.getAttribute("name")
            if (name.isNotBlank()) {
                result[name] = el.textContent.orEmpty()
            }
        }
        return result
    }

    private fun extractFormatSpecs(
        value: String,
        regex: Regex,
    ): List<String> =
        regex
            .findAll(value.replace("%%", ""))
            .map { it.value }
            .sorted()
            .toList()

    private fun isTranslatableUiLiteral(
        literal: String,
        allowed: Set<String>,
    ): Boolean {
        val trimmed = literal.trim()
        if (trimmed.isEmpty() || trimmed in allowed) return false
        if (trimmed.startsWith("#") && trimmed.length in listOf(4, 7, 9)) return false
        // Strip Kotlin string template expressions like $foo or ${foo.bar} before checking for static letters
        val withoutTemplates = trimmed.replace(Regex("""\$\{[^}]*\}|\$[A-Za-z_][A-Za-z0-9_]*"""), "").trim()
        if (withoutTemplates.isEmpty() || withoutTemplates in allowed) return false
        val letters = withoutTemplates.filter { it.isLetter() }
        if (letters.length <= 1) return false
        return true
    }
}

tasks.register<CheckTranslationsTask>("checkTranslations") {
    group = "verification"
    description = "Verifies 5-locale strings.xml parity and blocks hardcoded user-facing Compose UI strings."
    resourceFiles.from(
        fileTree(layout.projectDirectory.dir("core/ui/src/main/res")) { include("values*/strings.xml") },
        fileTree(layout.projectDirectory.dir("app/src/main/res")) { include("values*/strings.xml") },
    )
    kotlinFiles.from(
        listOf(
            "app/src/main",
            "core/ui/src/main",
            "feature/library/src/main",
            "feature/reader/src/main",
            "feature/sources/src/main",
            "feature/tts/src/main",
        ).map { dir ->
            fileTree(layout.projectDirectory.dir(dir)) {
                include("**/*.kt")
            }
        },
    )
    reportFile.set(layout.buildDirectory.file("reports/checkTranslations/report.txt"))
}
