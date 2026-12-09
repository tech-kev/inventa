package de.techkev.inventa.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AccountCircle
import androidx.compose.material.icons.outlined.AddAPhoto
import androidx.compose.material.icons.outlined.Inbox
import androidx.compose.material.icons.outlined.Place
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import de.techkev.inventa.ui.capture.CaptureScreen
import de.techkev.inventa.ui.components.LocalCatalog
import de.techkev.inventa.ui.components.LocalServerUrl
import de.techkev.inventa.ui.components.SyncIndicator
import de.techkev.inventa.ui.inbox.InboxScreen
import de.techkev.inventa.ui.items.ItemScreen
import de.techkev.inventa.ui.locations.LocationScreen
import de.techkev.inventa.ui.locations.LocationsScreen
import de.techkev.inventa.ui.login.LoginScreen
import de.techkev.inventa.ui.move.MoveScreen
import de.techkev.inventa.ui.scan.ScanScreen
import de.techkev.inventa.ui.search.SearchScreen
import de.techkev.inventa.ui.settings.SettingsScreen

val LocalAppVm = compositionLocalOf<AppViewModel> { error("no AppViewModel") }
val LocalSnackbar = compositionLocalOf { SnackbarHostState() }

/** Sync status + profile; shown in the top bar of every main screen. */
@Composable
fun TopBarActions(nav: NavHostController) {
    val vm = LocalAppVm.current
    val state by vm.syncStatus.state.collectAsStateWithLifecycle()
    val pending by vm.pending.collectAsStateWithLifecycle()
    SyncIndicator(state, pending, vm::syncNow)
    IconButton(onClick = { nav.navigate(SettingsRoute) }) {
        Icon(Icons.Outlined.AccountCircle, contentDescription = "Profil und Einstellungen")
    }
}

private data class Tab(val route: Any, val label: String, val icon: androidx.compose.ui.graphics.vector.ImageVector)

@Composable
fun InventaRoot(vm: AppViewModel = hiltViewModel()) {
    val session by vm.session.collectAsStateWithLifecycle()
    val catalog by vm.catalog.snapshot.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }

    CompositionLocalProvider(
        LocalAppVm provides vm,
        LocalSnackbar provides snackbar,
        LocalServerUrl provides session.serverUrl,
        LocalCatalog provides catalog,
    ) {
        if (!session.loggedIn) {
            LoginScreen()
            return@CompositionLocalProvider
        }
        val nav = rememberNavController()
        LaunchedEffect(Unit) {
            vm.events.collect { e ->
                when (e) {
                    is AppEvent.OpenLocation -> nav.navigate(LocationRoute(e.id)) { launchSingleTop = true }
                    is AppEvent.Message -> snackbar.showSnackbar(e.text)
                }
            }
        }
        val backStack by nav.currentBackStackEntryAsState()
        val dest = backStack?.destination
        val fullScreen = dest?.let { it.hasRoute<CaptureRoute>() || it.hasRoute<ScanRoute>() || it.hasRoute<MoveRoute>() } ?: false
        val inboxCount by vm.inboxCount.collectAsStateWithLifecycle()

        Scaffold(
            snackbarHost = { SnackbarHost(snackbar) },
            bottomBar = {
                if (!fullScreen) {
                    NavigationBar {
                        val tabs = listOf(
                            Tab(SearchRoute, "Suchen", Icons.Outlined.Search),
                            Tab(CaptureRoute(), "Erfassen", Icons.Outlined.AddAPhoto),
                            Tab(InboxRoute, "Inbox", Icons.Outlined.Inbox),
                            Tab(LocationsRoute, "Orte", Icons.Outlined.Place),
                        )
                        for (tab in tabs) {
                            val selected = when (tab.route) {
                                SearchRoute -> dest?.hasRoute<SearchRoute>() == true
                                InboxRoute -> dest?.hasRoute<InboxRoute>() == true
                                LocationsRoute -> dest?.hasRoute<LocationsRoute>() == true || dest?.hasRoute<LocationRoute>() == true
                                else -> false
                            }
                            val isCapture = tab.route is CaptureRoute
                            NavigationBarItem(
                                selected = selected,
                                onClick = {
                                    if (isCapture) {
                                        nav.navigate(CaptureRoute())
                                    } else {
                                        nav.navigate(tab.route) {
                                            popUpTo(nav.graph.findStartDestination().id) { saveState = true }
                                            launchSingleTop = true
                                            restoreState = true
                                        }
                                    }
                                },
                                label = { Text(tab.label) },
                                icon = {
                                    if (isCapture) {
                                        // The capture button stands out: large, filled, primary.
                                        Surface(shape = CircleShape, color = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.size(52.dp)) {
                                            Box(contentAlignment = Alignment.Center) {
                                                Icon(tab.icon, contentDescription = null, tint = MaterialTheme.colorScheme.onPrimary)
                                            }
                                        }
                                    } else if (tab.route == InboxRoute && inboxCount > 0) {
                                        BadgedBox(badge = { Badge { Text("$inboxCount") } }) { Icon(tab.icon, contentDescription = null) }
                                    } else {
                                        Icon(tab.icon, contentDescription = null)
                                    }
                                },
                            )
                        }
                    }
                }
            },
        ) { padding ->
            NavHost(nav, startDestination = SearchRoute, modifier = Modifier.padding(bottom = padding.calculateBottomPadding())) {
                composable<SearchRoute> { SearchScreen(nav) }
                composable<InboxRoute> { InboxScreen(nav) }
                composable<LocationsRoute> { LocationsScreen(nav) }
                composable<LocationRoute> { LocationScreen(nav, it.toRoute<LocationRoute>().id) }
                composable<ItemRoute> { ItemScreen(nav, it.toRoute<ItemRoute>().id) }
                composable<CaptureRoute> { CaptureScreen(nav, it.toRoute<CaptureRoute>().locationId) }
                composable<MoveRoute> { val r = it.toRoute<MoveRoute>(); MoveScreen(nav, r.kind, r.id) }
                composable<ScanRoute> { ScanScreen(nav) }
                composable<SettingsRoute> { SettingsScreen(nav) }
            }
        }
    }
}
