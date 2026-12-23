plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.android.library) apply false
    alias(libs.plugins.kotlin.compose) apply false
    alias(libs.plugins.kotlin.jvm) apply false
    alias(libs.plugins.ksp) apply false
    alias(libs.plugins.hilt) apply false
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
