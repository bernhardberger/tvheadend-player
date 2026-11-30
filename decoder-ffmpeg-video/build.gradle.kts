plugins {
    alias(libs.plugins.android.library)
}

extensions.configure<com.android.build.api.dsl.LibraryExtension> {
    namespace = "at.bernhardberger.tvhplayer.video.ffmpeg"
    compileSdk = 37
    defaultConfig {
        minSdk = 28
        consumerProguardFiles("consumer-rules.pro")
    }
    packaging.jniLibs.keepDebugSymbols += "**/libffmpegvideo.so"
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_21
        targetCompatibility = JavaVersion.VERSION_21
    }
}

dependencies {
    implementation("androidx.annotation:annotation:1.6.0")
    api("androidx.media3:media3-decoder:${libs.versions.media3.get()}") {
        version { strictly(libs.versions.media3.get()) }
    }
    implementation(libs.androidx.media3.exoplayer) {
        version { strictly(libs.versions.media3.get()) }
    }
}
