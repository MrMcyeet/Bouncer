package io.github.mrmcyeet.bouncer.manager

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material3.Button
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.credentials.CredentialManager
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import androidx.credentials.exceptions.GetCredentialCancellationException
import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import com.google.firebase.auth.GoogleAuthProvider
import io.github.mrmcyeet.bouncer.core.BouncerFirebase
import io.github.mrmcyeet.bouncer.ui.ShapeBadge
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await

/** The Google prompt opens by itself once per app launch; after that (cancel, sign-out) the button is used. */
private var autoPrompted = false

/**
 * Google is the only way to sign in. [autoPrompt] opens Google's account picker as soon as the
 * screen shows; the button stays as the way back in after cancelling or signing out.
 */
@Composable
fun SignInScreen(autoPrompt: Boolean = true) {
    var busy by remember { mutableStateOf(false) }
    var msg by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val ctx = LocalContext.current
    val configured = BuildConfig.GOOGLE_WEB_CLIENT_ID.isNotBlank()

    fun google() {
        if (busy) return
        busy = true; msg = null
        scope.launch {
            try {
                val request = GetCredentialRequest.Builder()
                    .addCredentialOption(GetSignInWithGoogleOption.Builder(BuildConfig.GOOGLE_WEB_CLIENT_ID).build())
                    .build()
                val cred = CredentialManager.create(ctx).getCredential(ctx, request).credential
                if (cred is CustomCredential && cred.type == GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL) {
                    val token = GoogleIdTokenCredential.createFrom(cred.data).idToken
                    BouncerFirebase.auth.signInWithCredential(GoogleAuthProvider.getCredential(token, null)).await()
                } else msg = "Google didn't return an account."
            } catch (_: GetCredentialCancellationException) {
            } catch (e: Exception) { msg = e.message ?: "Google sign-in failed" }
            busy = false
        }
    }

    LaunchedEffect(Unit) {
        if (autoPrompt && configured && !autoPrompted) { autoPrompted = true; google() }
    }

    Column(
        Modifier.fillMaxSize().safeDrawingPadding().padding(32.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        ShapeBadge(Icons.Rounded.Shield, 112.dp)
        Spacer(Modifier.size(8.dp))
        Text("Bouncer Manager", style = MaterialTheme.typography.displaySmall, fontWeight = FontWeight.Bold)
        Text("Sign in to manage your family's phones", textAlign = TextAlign.Center)
        msg?.let { Text(it, color = MaterialTheme.colorScheme.error, textAlign = TextAlign.Center) }
        when {
            !configured -> Text("This build has no Google sign-in ID.", color = MaterialTheme.colorScheme.error, textAlign = TextAlign.Center)
            busy -> LoadingIndicator()
            else -> Button(onClick = { google() }, Modifier.fillMaxWidth()) { Text("Sign in with Google") }
        }
    }
}
