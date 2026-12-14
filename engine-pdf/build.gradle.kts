// SPDX-License-Identifier: GPL-3.0-or-later
plugins {
    id("com.android.library")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "io.matita.pdf"
    compileSdk = 35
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
}

dependencies {
    // PdfBox-Android (Apache-2.0). Last upstream release 2023-01; see docs/04-licencias.md.
    api("com.tom-roush:pdfbox-android:2.0.27.0")
    implementation("androidx.exifinterface:exifinterface:1.3.7")
    // pdfbox-android 2.0.27.0 pulls Bouncy Castle 1.72, affected by CVE-2024-29857,
    // CVE-2024-30171 and CVE-2024-30172 (fixed in 1.78). Force a patched release.
    constraints {
        listOf("bcprov", "bcpkix", "bcutil").forEach { m ->
            implementation("org.bouncycastle:$m-jdk15to18:1.80") { because("security fixes, see docs/05") }
        }
    }
    testImplementation("junit:junit:4.13.2")
    androidTestImplementation("androidx.test:runner:1.6.2")
    androidTestImplementation("androidx.test.ext:junit:1.2.1")
}
