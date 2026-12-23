plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.ksp)
}

android {
    namespace = "de.morgennews"
    compileSdk { version = release(37) { minorApiLevel = 1 } }

    defaultConfig {
        applicationId = "de.morgennews"
        minSdk = 26
        targetSdk = 36
        versionCode = 14
        versionName = "1.1"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }
    // Die fertige App trägt denselben Schlüssel wie alle Testfassungen (~/.android/debug.keystore). Nur so lässt sie sich darüber
    // installieren, ohne dass Daten verloren gehen. Der Schlüssel gehört nicht ins Repository, siehe ANLEITUNG.md.
    buildTypes { release { signingConfig = signingConfigs.getByName("debug") } }
    // Mit -Pprobe=release laufen die Geräteproben gegen die fertige App.
    testBuildType = providers.gradleProperty("probe").getOrElse("debug")
    buildFeatures { compose = true }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    // Urteile vom PC, mit denen PatternProbe auf dem Gerät vergleicht. Entstehen beim Testlauf von :core.
    sourceSets["androidTest"].assets.srcDir("../core/build/urteile")
    lint { ignoreTestSources = true }
    testOptions {
        unitTests.isIncludeAndroidResources = true
        unitTests.all {
            it.maxHeapSize = "3g"
            it.inputs.property("live", providers.environmentVariable("LIVE").orElse("0"))
            it.inputs.property("shots", providers.environmentVariable("SHOTS").orElse("0"))
            it.testLogging.showStandardStreams = true
        }
    }
}

ksp { arg("room.schemaLocation", "$projectDir/schemas") }

dependencies {
    implementation(project(":core"))
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.material3)
    implementation(libs.activity.compose)
    implementation(libs.lifecycle.viewmodel.compose)
    implementation(libs.lifecycle.runtime.compose)
    implementation(libs.core.ktx)
    implementation(libs.browser)
    implementation(libs.room.runtime)
    implementation(libs.room.ktx)
    ksp(libs.room.compiler)
    implementation(libs.datastore)
    implementation(libs.work)
    implementation(libs.okhttp)
    implementation(libs.coil.compose)
    implementation(libs.coil.okhttp)
    implementation(libs.coroutines.core)

    testImplementation(platform(libs.compose.bom))
    testImplementation(libs.junit)
    testImplementation(libs.robolectric)
    testImplementation(libs.coroutines.test)
    testImplementation(libs.mockwebserver)
    testImplementation(libs.compose.ui.test)
    debugImplementation(libs.compose.ui.test.manifest)

    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.test.junit)
}
