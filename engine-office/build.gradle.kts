// SPDX-License-Identifier: GPL-3.0-or-later
plugins {
    id("com.android.library")
    id("org.jetbrains.kotlin.android")
}

android {
    // POI keeps whole documents in memory: big test files (BigDeckGenerator) need room.
    testOptions { unitTests.all { it.maxHeapSize = "2g" } }
    namespace = "io.matita.engine"
    compileSdk = 36
    defaultConfig {
        minSdk = 26
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        consumerProguardFiles("consumer-rules.pro")
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    packaging {
        resources.excludes += setOf(
            "META-INF/DEPENDENCIES", "META-INF/LICENSE*", "META-INF/NOTICE*",
            "META-INF/versions/**", "META-INF/*.md", "META-INF/AL2.0", "META-INF/LGPL2.1",
        )
    }
}

dependencies {
    // Apache POI (Apache-2.0): OOXML/BIFF read-write. java.awt-based rendering is
    // not available on Android, so this module only uses the model APIs.
    api("org.apache.poi:poi:5.5.1")
    api("org.apache.poi:poi-ooxml:5.5.1") {
        exclude(group = "org.apache.poi", module = "poi-ooxml-full")
    }
    api("org.apache.poi:poi-ooxml-lite:5.5.1")
    api("org.apache.poi:poi-scratchpad:5.5.1")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-core:1.8.1")

    testImplementation("junit:junit:4.13.2")
    androidTestImplementation("androidx.test:runner:1.6.2")
    androidTestImplementation("androidx.test.ext:junit:1.2.1")
    androidTestImplementation("junit:junit:4.13.2")
}
