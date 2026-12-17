plugins {
    id("com.android.application") version "8.9.1"
    id("org.jetbrains.kotlin.android") version "2.1.20"
}

val appVersion = providers.fileContents(rootProject.layout.projectDirectory.file("VERSION")).asText.get().trim()
require(Regex("""(0|[1-9][0-9]{0,2})(\.(0|[1-9][0-9]{0,2})){2}""").matches(appVersion)) {
    "VERSION must use MAJOR.MINOR.PATCH with each component between 0 and 999."
}
val appVersionCode = appVersion.split(".").fold(0) { code, part -> code * 1000 + part.toInt() }
require(appVersionCode > 0) { "VERSION must be greater than 0.0.0." }

android {
    namespace = "com.pixelkarma.vectrox"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.pixelkarma.vectrox"
        minSdk = 29
        targetSdk = 35
        versionCode = appVersionCode
        versionName = appVersion
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

kotlin {
    compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) }
}

dependencies {
    testImplementation("junit:junit:4.13.2")
}
