plugins {
    id("com.android.application") version "9.0.1"
}

android {
    namespace = "io.github.pslyman.stylerunner"
    compileSdk = 36

    defaultConfig {
        applicationId = "io.github.pslyman.stylerunner"
        minSdk = 29
        targetSdk = 36
        versionCode = 1
        versionName = "0.1.0"
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}
