plugins {
    id("com.android.library")
}

android {
    namespace = "app.transy.asr"
    compileSdk = 37
    defaultConfig {
        minSdk = 29
    }
}

dependencies {
    testImplementation("junit:junit:4.13.2")
}
