package io.github.mrmcyeet.bouncer.agent

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import io.github.mrmcyeet.bouncer.ui.BouncerTheme

/** Receives a Play Store link shared from the Play Store and turns it into a request. */
class ShareRequestActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val text = intent.getStringExtra(Intent.EXTRA_TEXT).orEmpty()
        val subject = intent.getStringExtra(Intent.EXTRA_SUBJECT).orEmpty()
        val repo = Agent.repo()
        if (repo == null) { finish(); return }
        setContent {
            BouncerTheme { AskDialog(repo, initialLink = text, initialName = subject, onDismiss = { finish() }) }
        }
    }
}

/** Pulls the package name out of a Play Store link, or accepts a bare package name. */
fun packageFromText(text: String): String? {
    val url = Regex("https?://\\S+").find(text)?.value
    if (url != null) {
        Uri.parse(url).getQueryParameter("id")?.let { return it }
        return null
    }
    val t = text.trim()
    return if (Regex("^[a-zA-Z][\\w]*(\\.[a-zA-Z][\\w]*)+$").matches(t)) t else null
}
