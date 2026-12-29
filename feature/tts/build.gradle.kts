import java.net.URI
import java.util.zip.ZipFile

plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.kotlin.compose)
}

android {
    namespace = "com.linleon.reader.feature.tts"
    compileSdk = 37
    buildToolsVersion = "37.0.0"
    defaultConfig { minSdk = 26 }
    buildFeatures { compose = true }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_21
        targetCompatibility = JavaVersion.VERSION_21
    }
    testOptions {
        unitTests.isIncludeAndroidResources = true
    }
}

val sherpaVersion = "2.0.4"
val sherpaAarFile =
    providers
        .environmentVariable("READER_SHERPA_AAR")
        .orNull
        ?.let(::file)
        ?: run {
            val isMac = providers.systemProperty("os.name").map { it.startsWith("Mac", ignoreCase = true) }.orElse(false).get()
            if (isMac) {
                file("${providers.systemProperty("user.home").get()}/Library/Caches/reader/libs/sherpa-onnx-static-link-onnxruntime-$sherpaVersion.aar")
            } else {
                rootProject.layout.buildDirectory.file("libs/sherpa-onnx-static-link-onnxruntime-$sherpaVersion.aar").get().asFile
            }
        }
val sherpaClassesJar = file("${sherpaAarFile.parent}/sherpa-onnx-$sherpaVersion-classes.jar")
if (!sherpaAarFile.exists()) {
    sherpaAarFile.parentFile.mkdirs()
    val url = "https://github.com/k2-fsa/sherpa-onnx/releases/download/v$sherpaVersion/sherpa-onnx-static-link-onnxruntime-$sherpaVersion.aar"
    URI(url).toURL().openStream().use { input ->
        sherpaAarFile.outputStream().use { output -> input.copyTo(output) }
    }
}
if (!sherpaClassesJar.exists()) {
    ZipFile(sherpaAarFile).use { zip ->
        val entry = zip.getEntry("classes.jar") ?: error("classes.jar missing from $sherpaAarFile")
        zip.getInputStream(entry).use { input ->
            sherpaClassesJar.outputStream().use { output -> input.copyTo(output) }
        }
    }
}

dependencies {
    implementation(projects.core.model)
    implementation(projects.core.ui)
    compileOnly(files(sherpaClassesJar))
    implementation(libs.commons.compress)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.material3)
    implementation(libs.icons.lucide)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.media3.common)
    implementation(libs.androidx.media3.session)
    implementation(libs.androidx.media3.exoplayer)
    implementation(libs.readium.shared)
    implementation(libs.readium.navigator.media.tts)
    implementation(libs.kotlinx.coroutines.android)

    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
}
