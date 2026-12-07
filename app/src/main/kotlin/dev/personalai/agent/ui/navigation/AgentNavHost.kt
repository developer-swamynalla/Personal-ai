package dev.personalai.agent.ui.navigation

import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import dev.personalai.agent.ui.approval.ApprovalDialogHost
import dev.personalai.agent.ui.conversation.ConversationScreen
import dev.personalai.agent.ui.home.HomeScreen
import dev.personalai.agent.ui.security.SecurityScreen
import dev.personalai.agent.ui.settings.SettingsScreen
import dev.personalai.agent.ui.setup.SetupScreen

private object Routes {
    const val HOME = "home"
    const val SETUP = "setup"
    const val SETTINGS = "settings"
    const val CHAT = "chat"
    const val PRIVACY = "privacy"
}

/**
 * Voice-first navigation: Home (the mic) is the only main screen. Setup, Settings, the typed
 * chat and the privacy page open from it and go back with the system Back gesture or the arrow.
 * No bottom bar.
 */
@Composable
fun AgentNavHost() {
    val nav = rememberNavController()
    fun open(route: String) = nav.navigate(route) { launchSingleTop = true }
    val back: () -> Unit = { nav.popBackStack() }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        contentWindowInsets = WindowInsets.safeDrawing,
    ) { padding: PaddingValues ->
        // Centred column on tablets and unfolded foldables so lines stay readable.
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
            Box(Modifier.widthIn(max = 720.dp).fillMaxSize()) {
                NavHost(
                    navController = nav,
                    startDestination = Routes.HOME,
                    enterTransition = { fadeIn() },
                    exitTransition = { fadeOut() },
                ) {
                    composable(Routes.HOME) {
                        HomeScreen(
                            contentPadding = padding,
                            onOpenSettings = { open(Routes.SETTINGS) },
                            onOpenSetup = { open(Routes.SETUP) },
                            onOpenChat = { open(Routes.CHAT) },
                        )
                    }
                    composable(Routes.SETUP) { SetupScreen(padding, onBack = back) }
                    composable(Routes.SETTINGS) {
                        WithBack(padding, back) { inner ->
                            SettingsScreen(inner, onOpenSetup = { open(Routes.SETUP) }, onOpenPrivacy = { open(Routes.PRIVACY) })
                        }
                    }
                    composable(Routes.CHAT) { WithBack(padding, back) { ConversationScreen(it) } }
                    composable(Routes.PRIVACY) { WithBack(padding, back) { SecurityScreen(it) } }
                }
            }
        }
    }
    // Approvals can be needed while any screen is open.
    ApprovalDialogHost()
}

@Composable
private fun WithBack(padding: PaddingValues, onBack: () -> Unit, content: @Composable (PaddingValues) -> Unit) {
    Column(Modifier.fillMaxSize().padding(top = padding.calculateTopPadding())) {
        IconButton(onClick = onBack, modifier = Modifier.padding(start = 8.dp)) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back") }
        Box(Modifier.weight(1f)) {
            content(PaddingValues(bottom = padding.calculateBottomPadding()))
        }
    }
}
