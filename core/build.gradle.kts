plugins {
    alias(libs.plugins.android.library)
}

android {
    namespace = "io.github.mrmcyeet.bouncer.core"
    compileSdk {
        version = release(37) { minorApiLevel = 2 }
    }
    defaultConfig {
        minSdk = 31
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    api(platform(libs.firebase.bom))
    api(libs.firebase.firestore)
    api(libs.firebase.auth)
    api(libs.coroutines.android)
    api(libs.coroutines.play.services)
    api(libs.androidx.core.ktx)
}
