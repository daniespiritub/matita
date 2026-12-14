// SPDX-License-Identifier: GPL-3.0-or-later
import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

// Release signing from signing.properties (never committed) or environment variables.
val signing = Properties().apply {
    val f = rootProject.file("signing.properties")
    if (f.exists()) f.inputStream().use { load(it) }
}
fun secret(key: String, env: String): String? = signing.getProperty(key) ?: System.getenv(env)

android {
    namespace = "io.matita.app"
    compileSdk = 36

    defaultConfig {
        applicationId = "io.github.daniespiritub.matita"
        minSdk = 26
        targetSdk = 36
        // Overridable from the command line for release builds and update tests:
        //   ./gradlew assembleRelease -Pmatita.versionCode=2 -Pmatita.versionName=0.1.1
        versionCode = (findProperty("matita.versionCode") as String?)?.toInt() ?: 1
        versionName = (findProperty("matita.versionName") as String?) ?: "0.1.0-alpha"
        // Public repository ("owner/name"). It drives the GitHub star link and the update channel
        // (update.json attached to the latest release). Empty = both hidden/disabled.
        val repo = (findProperty("matita.githubRepo") as String?).orEmpty().trim()
        buildConfigField("String", "GITHUB_REPO", "\"$repo\"")
        buildConfigField("String", "UPDATE_URL",
            "\"${if (repo.isEmpty()) "" else "https://github.com/$repo/releases/latest/download/update.json"}\"")
        buildConfigField("String", "KOFI_URL", "\"https://ko-fi.com/danivex\"")
        buildConfigField("String", "INSTAGRAM_URL", "\"https://instagram.com/dani.bpe\"")
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        vectorDrawables.useSupportLibrary = true
    }

    // Only the three launch languages are packaged; others are added as translations arrive.
    defaultConfig { resourceConfigurations += listOf("en", "es", "it") }

    signingConfigs {
        create("release") {
            val store = secret("storeFile", "MATITA_KEYSTORE_FILE")
            if (store != null) {
                storeFile = rootProject.file(store.removePrefix("../"))
                storePassword = secret("storePassword", "MATITA_KEYSTORE_PASSWORD")
                keyAlias = secret("keyAlias", "MATITA_KEY_ALIAS")
                keyPassword = secret("keyPassword", "MATITA_KEY_PASSWORD")
            }
        }
    }

    // Two distributions of the same app:
    //  github → APKs from GitHub releases, with the built-in updater (needs INTERNET
    //           and REQUEST_INSTALL_PACKAGES, declared only in src/github).
    //  play   → Google Play; Play delivers updates, so no updater and no network
    //           permission at all (Play policy restricts REQUEST_INSTALL_PACKAGES).
    flavorDimensions += "store"
    productFlavors {
        create("github") { dimension = "store" }
        create("play") {
            dimension = "store"
            buildConfigField("String", "UPDATE_URL", "\"\"")
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            if (secret("storeFile", "MATITA_KEYSTORE_FILE") != null) signingConfig = signingConfigs.getByName("release")
        }
        debug {
            applicationIdSuffix = ".debug"
            // Debug builds test updates against a local server: adb reverse tcp:8765 tcp:8765
            // (github flavor only; see androidComponents below).
        }
    }

    splits {
        // Universal APK plus per-ABI APKs (only native code differs: OCR engine).
        abi {
            isEnable = true
            reset()
            include("arm64-v8a", "armeabi-v7a", "x86_64")
            isUniversalApk = true
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    buildFeatures { compose = true; buildConfig = true }
    packaging {
        resources.excludes += setOf(
            "META-INF/DEPENDENCIES", "META-INF/LICENSE*", "META-INF/NOTICE*",
            "META-INF/versions/**", "META-INF/*.md", "META-INF/AL2.0", "META-INF/LGPL2.1",
        )
    }
}

// The in-app licence screen shows the same notices file that ships with the source.
val copyNotices by tasks.registering(Copy::class) {
    from(rootProject.file("THIRD_PARTY_NOTICES.md"))
    into(layout.buildDirectory.dir("generated/notices"))
}
android.sourceSets["main"].assets.srcDir(layout.buildDirectory.dir("generated/notices"))
tasks.named("preBuild") { dependsOn(copyNotices) }

androidComponents {
    onVariants(selector().withFlavor("store" to "github").withBuildType("debug")) { v ->
        v.buildConfigFields.put("UPDATE_URL", com.android.build.api.variant.BuildConfigField("String", "\"http://127.0.0.1:8765/update.json\"", "local update test server"))
    }
}

dependencies {
    implementation(project(":core"))
    implementation(project(":engine-office"))
    implementation(project(":engine-pdf"))
    implementation(project(":engine-ocr"))

    val bom = platform("androidx.compose:compose-bom:2024.09.03")
    implementation(bom)
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.activity:activity-compose:1.9.2")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.6")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.6")
    implementation("androidx.lifecycle:lifecycle-process:2.8.6")
    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.biometric:biometric:1.1.0")
    implementation("androidx.exifinterface:exifinterface:1.3.7")
    val camerax = "1.3.4"
    implementation("androidx.camera:camera-core:$camerax")
    implementation("androidx.camera:camera-camera2:$camerax")
    implementation("androidx.camera:camera-lifecycle:$camerax")
    implementation("androidx.camera:camera-view:$camerax")

    testImplementation("junit:junit:4.13.2")
    androidTestImplementation("androidx.test.ext:junit:1.2.1")
    androidTestImplementation("androidx.test:runner:1.6.2")
    androidTestImplementation(bom)
    androidTestImplementation("androidx.compose.ui:ui-test-junit4")
    debugImplementation("androidx.compose.ui:ui-test-manifest")
}
