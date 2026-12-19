package io.github.mrmcyeet.bouncer.agent

import android.app.Application
import io.github.mrmcyeet.bouncer.core.BouncerFirebase

class AgentApp : Application() {
    override fun onCreate() {
        super.onCreate()
        BouncerFirebase.init(this, BuildConfig.FIREBASE_PROJECT_ID, BuildConfig.FIREBASE_APP_ID, BuildConfig.FIREBASE_API_KEY)
        Agent.init(this)
        if (Agent.isOwner) AgentService.start(this)
    }
}
