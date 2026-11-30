plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.compose.compiler)
    alias(libs.plugins.detekt)
}

kotlin {
    jvmToolchain(21)
}

android {
    namespace = "at.bernhardberger.tvhplayer.touch"
    compileSdk = 37

    defaultConfig {
        applicationId = "at.bernhardberger.tvhplayer"
        minSdk = 28
        targetSdk = 36
    }
    buildTypes {
        val debug = getByName("debug")
        debug.applicationIdSuffix = ".touch.debug"
        create("optimized") {
            // Match the debug APK's install identity without inheriting debug behavior.
            applicationIdSuffix = debug.applicationIdSuffix
            signingConfig = debug.signingConfig
            isDebuggable = false
            isMinifyEnabled = true
            matchingFallbacks += "release"
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }
    buildFeatures.compose = true
    testOptions.unitTests.isIncludeAndroidResources = true
}

androidComponents.beforeVariants { variant ->
    val isDebug = variant.buildType == "debug"
    variant.enable = isDebug || variant.buildType == "optimized"
    if (!isDebug && variant.enable) {
        variant.hostTests.values.forEach { it.enable = false }
        variant.deviceTests.values.forEach { it.enable = false }
        variant.enableLint = false
    }
}

tasks.withType<Test>().configureEach {
    val captureDir = layout.buildDirectory.dir("captures").get().asFile
    outputs.dir(captureDir)
    systemProperty("touch.captureDir", captureDir.absolutePath)
}

dependencies {
    implementation(project(":brand"))
    implementation(project(":client"))
    implementation(project(":decoder-ffmpeg-video"))
    implementation(project(":presentation"))
    implementation(libs.tvheadend.sdk.android) {
        version { strictly(libs.versions.tvheadend.sdk.get()) }
    }
    implementation(libs.tvheadend.sdk.media3) {
        version { strictly(libs.versions.tvheadend.sdk.get()) }
    }
    implementation(libs.androidx.media3.exoplayer)
    implementation(libs.androidx.media3.ui)
    implementation(libs.androidx.media3.session)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.datastore.preferences)
    implementation(libs.androidx.lifecycle.viewmodel.navigation3)
    implementation(libs.androidx.navigation3.ui)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.koin.android)
    implementation(libs.koin.androidx.compose)
    implementation(libs.coil.compose)
    implementation("androidx.compose.material3:material3:1.5.0-rc01")
    implementation("androidx.compose.material3.adaptive:adaptive:1.3.0")
    implementation("androidx.compose.material3.adaptive:adaptive-layout:1.3.0")
    implementation(libs.androidx.activity.compose)

    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.tvheadend.sdk.testing) {
        version { strictly(libs.versions.tvheadend.sdk.get()) }
    }
    testImplementation("org.robolectric:robolectric:4.17")
    testImplementation(libs.androidx.compose.ui.test.junit4)
    // ComponentActivity for screen tests that compose a single screen on fixture state.
    debugImplementation(libs.androidx.compose.ui.test.manifest)
}
