import java.io.File
import java.net.URI

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.ksp)
    alias(libs.plugins.hilt)
    alias(libs.plugins.androidx.baselineprofile)
}

android {
    namespace = "com.linleon.reader"
    compileSdk = 37
    buildToolsVersion = "37.0.0"

    defaultConfig {
        applicationId = "com.linleon.reader"
        minSdk = 26
        targetSdk = 37
        versionCode = 252
        versionName = "0.2.252"
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
        }
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    val enableAbiSplits =
        providers
            .gradleProperty("enableAbiSplits")
            .map { it.toBoolean() }
            .orElse(true)
            .get()
    val abiSplitIncludes =
        providers
            .gradleProperty("abiSplitIncludes")
            .map { prop -> prop.split(",").map(String::trim).filter(String::isNotEmpty) }
            .orElse(listOf("armeabi-v7a", "arm64-v8a"))
            .get()
    val includeUniversalApk =
        providers
            .gradleProperty("universalApk")
            .map { it.toBoolean() }
            .orElse(true)
            .get()

    splits {
        abi {
            isEnable = enableAbiSplits
            reset()
            include(*abiSplitIncludes.toTypedArray())
            isUniversalApk = includeUniversalApk
        }
    }
    testOptions {
        unitTests.isIncludeAndroidResources = true
    }
    lint {
        warningsAsErrors = true
        abortOnError = true
        lintConfig = rootProject.file("config/lint.xml")
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_21
        targetCompatibility = JavaVersion.VERSION_21
        isCoreLibraryDesugaringEnabled = true
    }
    packaging {
        jniLibs {
            pickFirsts += "**/libc++_shared.so"
        }
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
            excludes += "/META-INF/DEPENDENCIES"
            excludes += "/META-INF/LICENSE*"
            excludes += "/META-INF/NOTICE*"
        }
    }
}

configurations.configureEach {
    resolutionStrategy.force("org.jetbrains.kotlin:kotlin-metadata-jvm:2.4.20")
}

baselineProfile {
    mergeIntoMain = true
    saveInSrc = true
    automaticGenerationDuringBuild = false
}

abstract class EnsureSherpaAarValueSource :
    org.gradle.api.provider.ValueSource<String, EnsureSherpaAarValueSource.Params> {
    interface Params : org.gradle.api.provider.ValueSourceParameters {
        val targetPath: org.gradle.api.provider.Property<String>
        val downloadUrl: org.gradle.api.provider.Property<String>
    }

    override fun obtain(): String {
        val aarFile = File(parameters.targetPath.get())
        if (!aarFile.exists()) {
            aarFile.parentFile?.mkdirs()
            URI(parameters.downloadUrl.get()).toURL().openStream().use { input ->
                aarFile.outputStream().use { output -> input.copyTo(output) }
            }
        }
        return aarFile.absolutePath
    }
}

val sherpaVersion = "2.0.4"
val sherpaTargetFile =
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
val sherpaAarFile =
    file(
        providers
            .of(EnsureSherpaAarValueSource::class.java) {
                parameters.targetPath.set(sherpaTargetFile.absolutePath)
                parameters.downloadUrl.set(
                    "https://github.com/k2-fsa/sherpa-onnx/releases/download/v$sherpaVersion/sherpa-onnx-static-link-onnxruntime-$sherpaVersion.aar",
                )
            }.get(),
    )

dependencies {
    coreLibraryDesugaring(libs.desugar.jdk.libs)
    implementation(files(sherpaAarFile))

    implementation(projects.core.model)
    implementation(projects.core.database)
    implementation(projects.core.network)
    implementation(projects.core.ui)
    implementation(projects.feature.library)
    implementation(projects.feature.reader)
    implementation(projects.feature.sources)
    implementation(projects.feature.tts)

    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.appcompat)
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.material3)
    implementation(libs.icons.lucide)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.navigation.compose)
    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.work.runtime)
    implementation(libs.androidx.profileinstaller)
    implementation(libs.hilt.android)
    implementation(libs.okhttp)
    implementation(libs.litertlm.android)
    ksp(libs.hilt.compiler)
    baselineProfile(projects.baselineprofile)

    debugImplementation(libs.androidx.compose.ui.tooling)

    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.androidx.work.testing)
    testImplementation(libs.robolectric)
    testImplementation(libs.androidx.test.core)
}
