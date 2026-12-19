import groovy.json.JsonSlurper
import java.util.Properties

// Release signing: keystore.properties in the repo root, or the file named by BOUNCER_KEYSTORE_PROPS.
val ks: Properties? = listOfNotNull(rootProject.file("keystore.properties"), System.getenv("BOUNCER_KEYSTORE_PROPS")?.let { file(it) })
    .firstOrNull { it.exists() }?.let { f -> Properties().apply { f.inputStream().use { load(it) } } }

// Reads google-services.json (not committed) so Firebase can start without the google-services plugin.
fun firebaseValues(appId: String): Map<String, String> {
    val f = file("google-services.json")
    if (!f.exists()) return mapOf("projectId" to "", "appId" to "", "apiKey" to "")
    @Suppress("UNCHECKED_CAST")
    val json = JsonSlurper().parse(f) as Map<String, Any?>
    val projectId = (json["project_info"] as Map<*, *>)["project_id"] as String
    val clients = json["client"] as List<*>
    val client = (clients.firstOrNull {
        (((it as Map<*, *>)["client_info"] as Map<*, *>)["android_client_info"] as Map<*, *>)["package_name"] == appId
    } ?: clients.first()) as Map<*, *>
    val mobileAppId = (client["client_info"] as Map<*, *>)["mobilesdk_app_id"] as String
    val apiKey = ((client["api_key"] as List<*>).first() as Map<*, *>)["current_key"] as String
    return mapOf("projectId" to projectId, "appId" to mobileAppId, "apiKey" to apiKey)
}

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

android {
    namespace = "io.github.mrmcyeet.bouncer.manager"
    compileSdk {
        version = release(37) { minorApiLevel = 2 }
    }
    defaultConfig {
        applicationId = "io.github.mrmcyeet.bouncer.manager"
        minSdk = 31
        targetSdk = 37
        versionCode = (property("bouncer.versionCode") as String).toInt()
        versionName = property("bouncer.versionName") as String
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    signingConfigs {
        if (ks != null) create("release") {
            storeFile = file(ks.getProperty("storeFile"))
            storePassword = ks.getProperty("storePassword")
            keyAlias = ks.getProperty("keyAlias")
            keyPassword = ks.getProperty("keyPassword")
        }
    }
    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            if (ks != null) signingConfig = signingConfigs.getByName("release")
        }
        debug {
            // Debug builds use the release key too, so they can update an installed release.
            if (ks != null) signingConfig = signingConfigs.getByName("release")
        }
    }
}

val fb = firebaseValues("io.github.mrmcyeet.bouncer.manager")
android.defaultConfig {
    buildConfigField("String", "FIREBASE_PROJECT_ID", "\"${fb["projectId"]}\"")
    buildConfigField("String", "FIREBASE_APP_ID", "\"${fb["appId"]}\"")
    buildConfigField("String", "FIREBASE_API_KEY", "\"${fb["apiKey"]}\"")
    buildConfigField("String", "AGENT_CHECKSUM", "\"${property("bouncer.agentSignatureChecksum")}\"")
    buildConfigField("String", "AGENT_DOWNLOAD_URL", "\"${property("bouncer.agentDownloadUrl")}\"")
}

kotlin {
    compilerOptions {
        optIn.addAll(
            "androidx.compose.material3.ExperimentalMaterial3Api",
            "androidx.compose.material3.ExperimentalMaterial3ExpressiveApi",
        )
    }
}

dependencies {
    implementation(project(":ui"))
    implementation(libs.code.scanner)
    implementation(libs.navigation.compose)
}
