package com.cloudgather.app.ui

import androidx.compose.material.icons.Icons
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.cloudgather.app.data.AppViewModel
import com.cloudgather.app.data.text
import com.cloudgather.app.ui.screens.*
import com.cloudgather.app.ui.theme.CloudGatherTheme

/** Destinations reachable from the bottom bar. */
enum class Destination(val route: String, val label: String, val icon: ImageVector) {
    Home("home", "Home", Icons.Outlined.Home),
    Files("files", "Files", Icons.Outlined.Folder),
    Search("search", "Search", Icons.Outlined.Search),
    Transfers("transfers", "Activity", Icons.Outlined.SwapVert),
    Account("account", "Account", Icons.Outlined.Person),
    ;
}

val destinations = listOf(Destination.Home, Destination.Files, Destination.Search, Destination.Transfers, Destination.Account)

object Routes {
    const val SHARED = "shared"
    const val TRASH = "trash"
    const val NOTIFICATIONS = "notifications"
    const val PROVIDERS = "providers"
    const val BROWSE = "provider/{id}/browse?folder={folder}"
    const val STORAGE = "storage"
    const val BILLING = "billing"
    const val DEVICES = "devices"
    const val SECURITY = "security"
    const val PROFILE = "profile"
    const val PREFERENCES = "preferences"
    const val ACTIVITY = "activity"
    const val API_KEYS = "api-keys"
    const val PUBLIC = "public/{token}"
    const val ADMIN = "admin"
    const val BLOG = "blog"
    const val CONTACT = "contact"
    const val HELP = "help"

    fun provider(id: String) = "provider/${android.net.Uri.encode(id)}"
    fun browse(id: String, folder: String? = null) = "provider/${android.net.Uri.encode(id)}/browse" + (folder?.let { "?folder=${android.net.Uri.encode(it)}" } ?: "")
    fun publicLink(token: String) = "public/${android.net.Uri.encode(token)}"
}

@Composable
fun CloudGatherApp(viewModel: AppViewModel) {
    // Appearance lives in activity-scoped state so a change applies immediately.
    val theme by viewModel.appearance.collectAsStateWithLifecycle()
    val dynamic by viewModel.dynamicColor.collectAsStateWithLifecycle()
    CloudGatherTheme(theme = theme, dynamicColor = dynamic) {
        val user by viewModel.user.collectAsStateWithLifecycle()
        val starting by viewModel.starting.collectAsStateWithLifecycle()
        val maintenance by viewModel.maintenance.collectAsStateWithLifecycle()

        if (!starting && maintenance != null && user == null) {
            MaintenanceScreen(maintenance!!, onRetry = { viewModel.restore() })
            return@CloudGatherTheme
        }
        if (starting) {
            SplashScreen()
            return@CloudGatherTheme
        }
        if (user == null) {
            AuthScreen(viewModel)
        } else {
            SignedInShell(viewModel)
        }
    }
}

@Composable
private fun SignedInShell(viewModel: AppViewModel) {
    val nav = rememberNavController()
    val snackbar = remember { SnackbarHostState() }
    val backStack by nav.currentBackStackEntryAsState()
    val route = backStack?.destination?.route
    val topLevel = destinations.firstOrNull { it.route == route } != null
    val unread by viewModel.unread.collectAsStateWithLifecycle()

    SnackMessages(viewModel, snackbar)
    LaunchedEffect(Unit) { viewModel.refreshUnread() }

    // Deep links handed to us before or while the signed-in shell is shown,
    // and transfers persisted from a previous process. The signed-in user is
    // read as State, never from the flow's .value, so recomposition stays sound.
    val signedInAs by viewModel.user.collectAsStateWithLifecycle()
    LaunchedEffect(signedInAs?.text("id")) {
        viewModel.takePendingPublicLink()?.let {
            nav.navigate(Routes.publicLink(it))
            return@LaunchedEffect
        }
        if (viewModel.resumeStoredTransfers()) {
            nav.navigate(Destination.Transfers.route) { launchSingleTop = true }
        }
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        bottomBar = {
            if (topLevel) {
                NavigationBar {
                    destinations.forEach { destination ->
                        val selected = route == destination.route
                        NavigationBarItem(
                            selected = selected,
                            onClick = {
                                nav.navigate(destination.route) {
                                    popUpTo(nav.graph.findStartDestination().id) { saveState = true }
                                    launchSingleTop = true
                                    restoreState = true
                                }
                            },
                            icon = {
                                if (destination == Destination.Account && unread > 0) {
                                    BadgedBox(badge = { Badge { Text(if (unread > 99) "99+" else "$unread") } }) {
                                        Icon(destination.icon, null)
                                    }
                                } else Icon(destination.icon, destination.label)
                            },
                            label = { Text(destination.label) },
                        )
                    }
                }
            }
        },
    ) { padding ->
        NavHost(nav, startDestination = Destination.Home.route, modifier = Modifier.padding(padding)) {
            composable(Destination.Home.route) { HomeScreen(viewModel) { nav.navigate(it) } }
            composable(Destination.Files.route) { FilesScreen(viewModel) }
            composable(Destination.Search.route) { SearchScreen(viewModel) }
            composable(Destination.Transfers.route) { TransfersScreen(viewModel) }
            composable(Destination.Account.route) { AccountScreen(viewModel) { nav.navigate(it) } }
            composable(Routes.SHARED) { SharesScreen(viewModel) }
            composable(Routes.TRASH) { TrashScreen(viewModel) }
            composable(Routes.NOTIFICATIONS) { NotificationsScreen(viewModel) }
            composable(Routes.PROVIDERS) { ProvidersScreen(viewModel) { nav.navigate(Routes.browse(it)) } }
            composable(
                Routes.BROWSE,
                arguments = listOf(
                    navArgument("id") { type = NavType.StringType },
                    navArgument("folder") { type = NavType.StringType; nullable = true; defaultValue = null },
                ),
            ) {
                ProviderBrowseScreen(
                    viewModel, it.arguments?.getString("id") ?: "", it.arguments?.getString("folder"),
                    onImported = { nav.navigate(Destination.Files.route) },
                    onBack = { nav.popBackStack() },
                )
            }
            composable(Routes.STORAGE) { StorageScreen(viewModel) }
            composable(Routes.BILLING) { BillingScreen(viewModel) }
            composable(Routes.DEVICES) { DevicesScreen(viewModel) }
            composable(Routes.SECURITY) { SecurityScreen(viewModel) }
            composable(Routes.PROFILE) { ProfileScreen(viewModel) }
            composable(Routes.PREFERENCES) { PreferencesScreen(viewModel) }
            composable(Routes.ACTIVITY) { ActivityScreen(viewModel) }
            composable(Routes.API_KEYS) { ApiKeysScreen(viewModel) }
            composable(Routes.ADMIN) { AdminScreen(viewModel) }
            composable(Routes.BLOG) { BlogScreen(viewModel) }
            composable(Routes.CONTACT) { ContactScreen(viewModel) }
            composable(Routes.HELP) { HelpScreen(viewModel) }
            composable(
                Routes.PUBLIC,
                arguments = listOf(navArgument("token") { type = NavType.StringType }),
            ) { entry ->
                PublicLinkScreen(viewModel, entry.arguments?.getString("token") ?: "")
            }
        }
    }
}

