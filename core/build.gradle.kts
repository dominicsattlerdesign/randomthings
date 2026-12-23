plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.animalsniffer)
}

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

kotlin {
    compilerOptions { jvmTarget = org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17 }
}

// Findet Java-Aufrufe, die es auf Android 8 nicht gibt. Läuft bei `check` und vor jedem Testlauf mit.
animalsniffer { sourceSets = listOf(project.sourceSets.main.get()) }

dependencies {
    implementation(libs.jsoup)
    implementation(libs.serialization.json)
    signature(variantOf(libs.android.api.x26) { artifactType("signature") })
    testImplementation(libs.junit)
    testImplementation(libs.coroutines.core)
}

tasks.test {
    dependsOn("animalsnifferMain")
    // LIVE=1 schaltet die Tests gegen echte Feeds ein.
    inputs.property("live", providers.environmentVariable("LIVE").orElse("0"))
    testLogging { showStandardStreams = true }
}
