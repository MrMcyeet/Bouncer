package io.github.mrmcyeet.bouncer.manager

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseUser
import io.github.mrmcyeet.bouncer.core.BouncerFirebase
import io.github.mrmcyeet.bouncer.core.DeviceRepository
import io.github.mrmcyeet.bouncer.ui.BouncerTheme
import io.github.mrmcyeet.bouncer.ui.DeviceScreen
import io.github.mrmcyeet.bouncer.ui.EmptyState
import io.github.mrmcyeet.bouncer.ui.Me

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            BouncerTheme {
                Surface(Modifier.fillMaxSize()) {
                    if (!BouncerFirebase.configured) {
                        EmptyState(Icons.Rounded.Warning, "Not configured", "This copy of Bouncer Manager was built without Firebase settings.")
                    } else App()
                }
            }
        }
    }
}

@Composable
private fun App() {
    var user by remember { mutableStateOf(BouncerFirebase.auth.currentUser) }
    DisposableEffect(Unit) {
        val l = FirebaseAuth.AuthStateListener { user = it.currentUser }
        BouncerFirebase.auth.addAuthStateListener(l)
        onDispose { BouncerFirebase.auth.removeAuthStateListener(l) }
    }
    val u: FirebaseUser? = user
    if (u == null || u.isAnonymous) {
        SignInScreen()
        return
    }
    val me = Me(u.uid, u.email ?: "", u.providerData.firstOrNull { it.providerId == "google.com" }?.uid.orEmpty())
    val nav = rememberNavController()
    NavHost(nav, startDestination = "devices") {
        composable("devices") {
            DevicesScreen(me, onOpen = { nav.navigate("device/$it") }, onSetup = { nav.navigate("setup") }, onLink = { nav.navigate("link") })
        }
        composable("device/{id}") { entry ->
            val id = entry.arguments?.getString("id")!!
            val repo = remember(id) { DeviceRepository(id, { me.uid }) }
            DeviceScreen(repo, me, local = false, onBack = { nav.popBackStack() })
        }
        composable("setup") { SetupScreen(me, onBack = { nav.popBackStack() }) }
        composable("link") {
            LinkScreen(me, onBack = { nav.popBackStack() }, onLinked = { id -> nav.popBackStack(); nav.navigate("device/$id") })
        }
    }
}
