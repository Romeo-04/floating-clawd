import groovy.json.JsonSlurper

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("org.jetbrains.kotlin.plugin.serialization")
}

// The laptop and the phone share one config file, so they can't point at different projects.
// -PsupabaseUrl / -PsupabaseAnonKey override it for tests against a local server.
val configFile = rootProject.file("../desktop/config.local.json")
@Suppress("UNCHECKED_CAST")
val shared = if (configFile.exists()) JsonSlurper().parse(configFile) as Map<String, String> else emptyMap()
fun setting(name: String) = (findProperty(name) as String?) ?: shared[name] ?: ""

android {
    namespace = "app.floatingclawd"
    compileSdk = 36
    buildToolsVersion = "36.0.0"
    defaultConfig {
        applicationId = "app.floatingclawd"
        minSdk = 26
        targetSdk = 36
        versionCode = 1
        versionName = "0.1.0"
        buildConfigField("String", "SUPABASE_URL", "\"${setting("supabaseUrl")}\"")
        buildConfigField("String", "SUPABASE_ANON_KEY", "\"${setting("supabaseAnonKey")}\"")
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    // Signed with this laptop's debug key: fine for handing to friends, not for a store.
    buildTypes { release { signingConfig = signingConfigs.getByName("debug") } }
    buildFeatures { compose = true; buildConfig = true }
    testOptions.unitTests {
        isIncludeAndroidResources = true // Robolectric draws the real screens, so no emulator is needed
        all {
            it.maxHeapSize = "1g"
            it.testLogging.events("passed", "failed", "skipped")
            it.systemProperty("robolectric.pixelCopyRenderMode", "hardware")
            it.systemProperty("shots", layout.buildDirectory.dir("shots").get().asFile.path)
        }
    }
}

kotlin { compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) } }

dependencies {
    implementation(platform("androidx.compose:compose-bom:2025.11.01"))
    implementation("androidx.compose.material3:material3")
    implementation("androidx.activity:activity-compose:1.12.4")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.9.4")
    implementation("androidx.glance:glance-appwidget:1.1.1")
    implementation("androidx.work:work-runtime-ktx:2.11.2")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.9.0")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.robolectric:robolectric:4.18.1")
    testImplementation("androidx.compose.ui:ui-test-junit4")
    debugImplementation("androidx.compose.ui:ui-test-manifest")
}
