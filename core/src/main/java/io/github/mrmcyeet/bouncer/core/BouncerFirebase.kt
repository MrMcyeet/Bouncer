package io.github.mrmcyeet.bouncer.core

import android.content.Context
import com.google.firebase.FirebaseApp
import com.google.firebase.FirebaseOptions
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore

/** Firebase is set up by hand from values baked in at build time (see each app's build.gradle.kts). */
object BouncerFirebase {
    var configured: Boolean = false
        private set

    fun init(context: Context, projectId: String, appId: String, apiKey: String): Boolean {
        if (configured) return true
        if (projectId.isBlank() || appId.isBlank() || apiKey.isBlank()) return false
        if (FirebaseApp.getApps(context).isEmpty()) {
            val options = FirebaseOptions.Builder()
                .setProjectId(projectId)
                .setApplicationId(appId)
                .setApiKey(apiKey)
                .build()
            FirebaseApp.initializeApp(context, options)
        }
        configured = true
        return true
    }

    val auth: FirebaseAuth get() = FirebaseAuth.getInstance()
    val db: FirebaseFirestore get() = FirebaseFirestore.getInstance()
}
