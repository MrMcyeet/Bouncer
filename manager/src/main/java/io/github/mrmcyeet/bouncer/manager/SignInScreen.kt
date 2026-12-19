package io.github.mrmcyeet.bouncer.manager

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material3.Button
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.material3.OutlinedButton
import androidx.compose.ui.platform.LocalContext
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

@Composable
fun SignInScreen() {
    var email by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var creating by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var msg by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val auth = BouncerFirebase.auth

    val ctx = LocalContext.current
    val googleReady = BuildConfig.GOOGLE_WEB_CLIENT_ID.isNotBlank()
    var useEmail by remember { mutableStateOf(!googleReady) }

    fun google() {
        busy = true; msg = null
        scope.launch {
            try {
                val request = GetCredentialRequest.Builder()
                    .addCredentialOption(GetSignInWithGoogleOption.Builder(BuildConfig.GOOGLE_WEB_CLIENT_ID).build())
                    .build()
                val cred = CredentialManager.create(ctx).getCredential(ctx, request).credential
                if (cred is CustomCredential && cred.type == GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL) {
                    val token = GoogleIdTokenCredential.createFrom(cred.data).idToken
                    auth.signInWithCredential(GoogleAuthProvider.getCredential(token, null)).await()
                } else msg = "Google didn't return an account."
            } catch (_: GetCredentialCancellationException) {
            } catch (e: Exception) { msg = e.message ?: "Google sign-in failed" }
            busy = false
        }
    }

    Column(
        Modifier.fillMaxSize().safeDrawingPadding().imePadding().padding(32.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        ShapeBadge(Icons.Rounded.Shield, 112.dp)
        Spacer(Modifier.size(8.dp))
        Text("Bouncer Manager", style = MaterialTheme.typography.displaySmall, fontWeight = FontWeight.Bold)
        Text(if (useEmail && creating) "Create a parent account" else "Sign in to manage your family's phones", textAlign = TextAlign.Center)
        if (!useEmail) {
            msg?.let { Text(it, color = MaterialTheme.colorScheme.error, textAlign = TextAlign.Center) }
            if (busy) LoadingIndicator() else Button(onClick = { google() }, Modifier.fillMaxWidth()) { Text("Sign in with Google") }
            TextButton(onClick = { useEmail = true; msg = null }) { Text("Use email and password instead") }
        } else {
            OutlinedTextField(email, { email = it.trim() }, Modifier.fillMaxWidth(), label = { Text("Email") }, singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email))
            OutlinedTextField(password, { password = it }, Modifier.fillMaxWidth(), label = { Text("Password") }, singleLine = true,
                visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password))
            msg?.let { Text(it, color = MaterialTheme.colorScheme.error, textAlign = TextAlign.Center) }
            if (busy) LoadingIndicator() else Button(
                onClick = {
                    busy = true; msg = null
                    scope.launch {
                        try {
                            if (creating) auth.createUserWithEmailAndPassword(email, password).await()
                            else auth.signInWithEmailAndPassword(email, password).await()
                        } catch (e: Exception) { msg = e.message }
                        busy = false
                    }
                },
                enabled = email.contains('@') && password.length >= 6,
                modifier = Modifier.fillMaxWidth(),
            ) { Text(if (creating) "Create account" else "Sign in") }
            TextButton(onClick = { creating = !creating; msg = null }) {
                Text(if (creating) "I already have an account" else "Create an account")
            }
            if (!creating) TextButton(onClick = {
                scope.launch {
                    msg = try { auth.sendPasswordResetEmail(email).await(); "Check your email for a reset link." } catch (e: Exception) { e.message }
                }
            }, enabled = email.contains('@')) { Text("Forgot password") }
            if (googleReady) OutlinedButton(onClick = { useEmail = false; msg = null }, Modifier.fillMaxWidth()) { Text("Sign in with Google") }
        }
    }
}
