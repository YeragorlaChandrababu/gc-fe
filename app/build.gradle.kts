import java.net.URI

plugins {
    id("com.android.application")
    kotlin("android")
    kotlin("kapt")
    id("org.jetbrains.kotlin.plugin.compose")
}
android {
    namespace = "com.gullycricket.app"
    compileSdk = 36
    defaultConfig {
        manifestPlaceholders["appLabel"] = "@string/app_name"
        applicationId = "com.gullycricket.app"
        minSdk = 26
        targetSdk = 36
        val apiUrl = providers.gradleProperty("GC_API_URL").orElse("").get()
        require(apiUrl.isEmpty() || apiUrl.matches(Regex("https://[A-Za-z0-9.:-]+/?"))) { "GC_API_URL must be an HTTPS origin" }
        buildConfigField("String", "API_URL", "\"$apiUrl\"")
        versionCode = providers.gradleProperty("GC_VERSION_CODE").orElse("1").get().toInt().also {
            require(it in 1..2100000000)
        }
        versionName = providers.gradleProperty("GC_VERSION_NAME").orElse("0.1.0").get().also {
            require(Regex("[0-9]+[.][0-9]+[.][0-9]+").matches(it))
        }
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }
    buildTypes {
        getByName("release") {
            isDebuggable = false
            // Sign outside Gradle so the build never needs the upload keystore.
            signingConfig = null
        }
        getByName("debug") {
            applicationIdSuffix = ".testing"
            versionNameSuffix = "-test"
            resValue("string","test_app_name","Gully Cricket Test")
            manifestPlaceholders["appLabel"] = "@string/test_app_name"
        }
        // Isolate public testing from private accounts, queued scoring and Room data.
        create("publicTest") {
            initWith(getByName("debug"))
            matchingFallbacks += listOf("debug")
            applicationIdSuffix = ".publictest"
            versionNameSuffix = "-public-test"
            resValue("string", "public_test_name", "Gully Cricket Public Test")
            manifestPlaceholders["appLabel"] = "@string/public_test_name"
            buildConfigField("String", "API_URL", "\"https://home-server.tailba779a.ts.net:10000\"")
        }
    }
    buildFeatures { compose = true; buildConfig = true }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}
kotlin { jvmToolchain(17) }
kapt { arguments { arg("room.schemaLocation", "$projectDir/schemas") } }
dependencies {
    implementation("androidx.core:core-splashscreen:1.0.1")
    implementation(platform("androidx.compose:compose-bom:2025.05.01"))
    implementation("androidx.activity:activity-compose:1.10.1")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.9.0")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.9.0")
    implementation("androidx.lifecycle:lifecycle-viewmodel-ktx:2.9.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.2")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("androidx.room:room-runtime:2.7.2")
    implementation("androidx.room:room-ktx:2.7.2")
    implementation("androidx.work:work-runtime-ktx:2.10.1")
    kapt("androidx.room:room-compiler:2.7.2")
    androidTestImplementation("androidx.test.ext:junit:1.2.1")
    androidTestImplementation("androidx.test:runner:1.6.2")
    implementation("androidx.compose.material:material-icons-core")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    debugImplementation("androidx.compose.ui:ui-tooling")
    testImplementation("junit:junit:4.13.2")
}

// A Play build must connect directly to the configured service on first launch.
val releaseOrigin = providers.gradleProperty("GC_API_URL").orElse("")
val checkReleaseOrigin = tasks.register("checkReleaseOrigin") {
    inputs.property("origin", releaseOrigin)
    doLast {
        val url = URI(releaseOrigin.get())
        require(url.scheme == "https" && !url.host.isNullOrBlank() &&
            url.rawUserInfo == null && url.rawPath in listOf("", "/") &&
            url.rawQuery == null && url.rawFragment == null &&
            (url.port == -1 || url.port in 1..65535)) {
            "Provide -PGC_API_URL with a valid HTTPS origin for the release bundle"
        }
    }
}
tasks.matching { it.name == "bundleRelease" || it.name == "assembleRelease" }.configureEach {
    dependsOn(checkReleaseOrigin)
}
