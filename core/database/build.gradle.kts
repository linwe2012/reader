plugins {
    alias(libs.plugins.android.library)
}

android {
    namespace = "com.linleon.reader.${project.path.removePrefix(":").replace(":", ".").replace("-", "") }"
    compileSdk = 37
    buildToolsVersion = "37.0.0"
    defaultConfig { minSdk = 26 }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_21
        targetCompatibility = JavaVersion.VERSION_21
    }
}
