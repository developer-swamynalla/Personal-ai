package dev.personalai.agent.ui.navigation

import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Chat
import androidx.compose.material.icons.rounded.Dashboard
import androidx.compose.material.icons.rounded.Insights
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavDestination.Companion.hierarchy
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import dev.personalai.agent.ui.conversation.ConversationScreen
import dev.personalai.agent.ui.dashboard.DashboardScreen
import dev.personalai.agent.ui.monitor.ConfirmationDialogHost
import dev.personalai.agent.ui.monitor.ConfirmationViewModel
import dev.personalai.agent.ui.monitor.ExecutionMonitorScreen
import dev.personalai.agent.ui.security.SecurityScreen
import dev.personalai.agent.ui.settings.SettingsScreen

private enum class Dest(val route: String, val label: String, val icon: ImageVector) {
    Dashboard("dashboard", "Home", Icons.Rounded.Dashboard),
    Conversation("conversation", "Agent", Icons.AutoMirrored.Rounded.Chat),
    Monitor("monitor", "Monitor", Icons.Rounded.Insights),
    Security("security", "Security", Icons.Rounded.Shield),
    Settings("settings", "Settings", Icons.Rounded.Settings),
}

@Composable
fun AgentNavHost() {
    val nav = rememberNavController()
    val backStack by nav.currentBackStackEntryAsState()
    val confirmations: ConfirmationViewModel = hiltViewModel()
    val pending by confirmations.requests.collectAsStateWithLifecycle()

    fun go(dest: Dest) = nav.navigate(dest.route) {
        popUpTo(nav.graph.findStartDestination().id) { saveState = true }
        launchSingleTop = true
        restoreState = true
    }

    // Phones get a bottom bar; tablets and unfolded foldables (600dp+) get a side rail and a
    // centred content column so text lines stay readable.
    val wide = LocalConfiguration.current.screenWidthDp >= 600

    @Composable
    fun NavIcon(dest: Dest) {
        if (dest == Dest.Monitor && pending.isNotEmpty()) {
            BadgedBox(badge = { Badge { Text("${pending.size}") } }) { Icon(dest.icon, null) }
        } else {
            Icon(dest.icon, null)
        }
    }

    fun isSelected(dest: Dest) = backStack?.destination?.hierarchy?.any { it.route == dest.route } == true

    @Composable
    fun Content(padding: PaddingValues) {
        NavHost(
            navController = nav,
            startDestination = Dest.Dashboard.route,
            enterTransition = { fadeIn() },
            exitTransition = { fadeOut() },
        ) {
            composable(Dest.Dashboard.route) {
                DashboardScreen(
                    contentPadding = padding,
                    onOpenConversation = { go(Dest.Conversation) },
                    onOpenSettings = { go(Dest.Settings) },
                    onOpenSecurity = { go(Dest.Security) },
                )
            }
            composable(Dest.Conversation.route) { ConversationScreen(padding) }
            composable(Dest.Monitor.route) { ExecutionMonitorScreen(padding) }
            composable(Dest.Security.route) { SecurityScreen(padding) }
            composable(Dest.Settings.route) { SettingsScreen(padding) }
        }
    }

    if (wide) {
        Scaffold(
            containerColor = MaterialTheme.colorScheme.background,
            contentWindowInsets = WindowInsets.safeDrawing,
        ) { padding: PaddingValues ->
            Row(Modifier.fillMaxSize()) {
                NavigationRail(
                    modifier = Modifier.padding(top = padding.calculateTopPadding()),
                    containerColor = MaterialTheme.colorScheme.surface,
                ) {
                    Dest.entries.forEach { dest ->
                        NavigationRailItem(
                            selected = isSelected(dest),
                            onClick = { go(dest) },
                            icon = { NavIcon(dest) },
                            label = { Text(dest.label) },
                        )
                    }
                }
                Box(Modifier.weight(1f).fillMaxHeight(), contentAlignment = Alignment.TopCenter) {
                    Box(Modifier.widthIn(max = 840.dp).fillMaxSize()) {
                        Content(PaddingValues(top = padding.calculateTopPadding(), bottom = padding.calculateBottomPadding()))
                    }
                }
            }
        }
    } else {
        Scaffold(
            containerColor = MaterialTheme.colorScheme.background,
            contentWindowInsets = WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal),
            bottomBar = {
                NavigationBar(containerColor = MaterialTheme.colorScheme.surface) {
                    Dest.entries.forEach { dest ->
                        NavigationBarItem(
                            selected = isSelected(dest),
                            onClick = { go(dest) },
                            icon = { NavIcon(dest) },
                            label = { Text(dest.label) },
                        )
                    }
                }
            },
        ) { padding: PaddingValues ->
            Box { Content(padding) }
        }
    }
    // Approvals can be needed while any screen is open.
    ConfirmationDialogHost(confirmations)
}
