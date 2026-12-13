package de.techkev.inventa.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import de.techkev.inventa.ui.capture.CaptureScreen
import de.techkev.inventa.ui.components.LocalCatalog
import de.techkev.inventa.ui.components.LocalServerUrl
import de.techkev.inventa.ui.components.Lucide
import de.techkev.inventa.ui.components.SyncIndicator
import de.techkev.inventa.ui.admin.AdminScreen
import de.techkev.inventa.ui.home.HomeScreen
import de.techkev.inventa.ui.inbox.InboxScreen
import de.techkev.inventa.ui.lists.ItemListScreen
import de.techkev.inventa.ui.photos.AddPhotosScreen
import de.techkev.inventa.ui.photos.PhotoViewerScreen
import de.techkev.inventa.ui.home.LocationScreen
import de.techkev.inventa.ui.items.ItemScreen
import de.techkev.inventa.ui.login.LoginScreen
import de.techkev.inventa.ui.move.MoveScreen
import de.techkev.inventa.ui.settings.SettingsScreen
import de.techkev.inventa.ui.theme.Ink
import de.techkev.inventa.ui.theme.ts

val LocalAppVm = compositionLocalOf<AppViewModel> { error("no AppViewModel") }
val LocalSnackbar = compositionLocalOf { SnackbarHostState() }

/** Set by full-screen phases (camera, history) to hide the bottom navigation. */
val LocalImmersive = compositionLocalOf<MutableState<Boolean>> { mutableStateOf(false) }

/** Sync cloud + profile avatar; top right on the main screens. */
@Composable
fun TopBarActions(nav: NavHostController) {
    val vm = LocalAppVm.current
    val state by vm.syncStatus.state.collectAsStateWithLifecycle()
    val pending by vm.pending.collectAsStateWithLifecycle()
    val session by vm.session.collectAsStateWithLifecycle()
    SyncIndicator(state, pending, vm::syncNow)
    Box(
        Modifier.size(48.dp).clip(CircleShape).clickable(role = Role.Button) { nav.navigate(SettingsRoute) }
            .semantics { contentDescription = "Profil und Einstellungen" },
        contentAlignment = Alignment.Center,
    ) {
        Box(Modifier.size(36.dp).clip(CircleShape).background(Ink.strong), contentAlignment = Alignment.Center) {
            Text(session.displayName.trim().take(1).uppercase().ifBlank { "?" }, style = ts(14.sp, FontWeight.W700), color = Ink.onStrong)
        }
    }
}

private data class Tab(val route: Any, val label: String, val icon: ImageVector, val count: (NavCounts) -> Int = { 0 })

private val TABS = listOf(
    Tab(HomeRoute, "Home", Lucide.icon(Lucide.HOME)),
    Tab(InboxRoute, "Inbox", Lucide.icon(Lucide.SPARKLES)) { it.inbox },
    Tab(CaptureRoute, "Erfassen", Lucide.icon(Lucide.CAMERA)),
    Tab(UnplacedRoute, "Ohne Ort", Lucide.icon(Lucide.MAP_PIN_OFF)) { it.unplaced },
    Tab(CheckedOutRoute, "Entnommen", Lucide.icon(Lucide.PACKAGE_OPEN)) { it.checkedOut },
)

/** The tab a back stack belongs to: its topmost tab root (Home is always at the bottom). */
private fun tabOf(stack: List<NavBackStackEntry>): Tab =
    stack.asReversed().firstNotNullOfOrNull { e -> TABS.firstOrNull { e.destination.hasRoute(it.route::class) } } ?: TABS[0]

@Composable
fun InventaRoot(vm: AppViewModel = hiltViewModel()) {
    val session by vm.session.collectAsStateWithLifecycle()
    val catalog by vm.catalog.snapshot.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    val immersive = remember { mutableStateOf(false) }

    CompositionLocalProvider(
        LocalAppVm provides vm,
        LocalSnackbar provides snackbar,
        LocalServerUrl provides session.serverUrl,
        LocalCatalog provides catalog,
        LocalImmersive provides immersive,
    ) {
        if (!session.loggedIn) {
            LoginScreen()
            return@CompositionLocalProvider
        }
        val nav = rememberNavController()
        LaunchedEffect(Unit) {
            vm.events.collect { e ->
                when (e) {
                    is AppEvent.OpenLocation -> nav.openLocationInHome(e.id)
                    is AppEvent.Message -> snackbar.showSnackbar(e.text)
                }
            }
        }
        val backStack by nav.currentBackStackEntryAsState()
        val dest = backStack?.destination
        val stack by nav.currentBackStack.collectAsStateWithLifecycle()
        val currentTab = tabOf(stack)
        val counts by vm.navCounts.collectAsStateWithLifecycle()
        val fullScreen = dest?.hasRoute<MoveRoute>() == true || dest?.hasRoute<PhotoViewerRoute>() == true ||
            dest?.hasRoute<AddPhotosRoute>() == true
        val showNav = !immersive.value && !fullScreen

        Scaffold(
            containerColor = Ink.bg,
            // Screens handle status/navigation bar insets themselves; only the bottom bar pads the content.
            contentWindowInsets = WindowInsets(0, 0, 0, 0),
            snackbarHost = {
                // Full-screen phases: above the camera controls, like the prototype's toast.
                SnackbarHost(snackbar, modifier = if (showNav) Modifier else Modifier.navigationBarsPadding()
                    .padding(bottom = if (immersive.value) 168.dp else 0.dp)) { data ->
                    Snackbar(data, shape = RoundedCornerShape(14.dp), containerColor = Color(0xFF12181C), contentColor = Color.White,
                        actionColor = Color(0xFF67E8F9))
                }
            },
            bottomBar = {
                if (showNav) {
                    val border = Ink.navBorder
                    NavigationBar(
                        containerColor = Ink.card,
                        tonalElevation = 0.dp,
                        modifier = Modifier.drawBehind { drawLine(border, Offset(0f, 0f), Offset(size.width, 0f), 1.dp.toPx()) },
                    ) {
                        for (tab in TABS) {
                            val selected = tab == currentTab
                            val count = tab.count(counts)
                            NavigationBarItem(
                                selected = selected,
                                onClick = {
                                    // Re-selecting a tab goes back to its top level.
                                    if (selected) nav.popBackStack(tab.route, inclusive = false)
                                    else nav.switchTab(tab.route)
                                },
                                label = {
                                    Text(tab.label, style = ts(12.sp, if (selected) FontWeight.W700 else FontWeight.W500), maxLines = 1,
                                        softWrap = false)
                                },
                                icon = {
                                    BadgedBox(badge = {
                                        if (count > 0) {
                                            val (bg, fg) = when (tab.route) {
                                                InboxRoute -> Ink.accent to Color.White
                                                CheckedOutRoute -> Ink.warnBg to Ink.warnInk
                                                else -> Ink.chip to Ink.onChip
                                            }
                                            Badge(containerColor = bg, contentColor = fg) { Text(if (count > 99) "99+" else "$count") }
                                        }
                                    }) {
                                        Icon(tab.icon, contentDescription = null, modifier = Modifier.size(22.dp))
                                    }
                                },
                                modifier = Modifier.semantics {
                                    if (count > 0) stateDescription = "$count"
                                },
                                colors = NavigationBarItemDefaults.colors(
                                    selectedIconColor = Ink.onTonal, unselectedIconColor = Ink.ink2,
                                    selectedTextColor = Ink.ink, unselectedTextColor = Ink.ink,
                                    indicatorColor = Ink.selected,
                                ),
                            )
                        }
                    }
                }
            },
        ) { padding ->
            Column(Modifier.fillMaxSize().background(Ink.bg)) {
                NavHost(nav, startDestination = HomeRoute, modifier = Modifier.fillMaxWidth().weight(1f)
                    .padding(bottom = padding.calculateBottomPadding())) {
                    composable<HomeRoute> { HomeScreen(nav) }
                    composable<LocationRoute> { LocationScreen(nav) }
                    composable<ItemRoute> { ItemScreen(nav, it.toRoute<ItemRoute>().id) }
                    composable<CaptureRoute> { CaptureScreen(nav) }
                    composable<MoveRoute> { val r = it.toRoute<MoveRoute>(); MoveScreen(nav, r.kind, r.id) }
                    composable<SettingsRoute> { SettingsScreen(nav) }
                    composable<InboxRoute> { InboxScreen(nav) }
                    composable<UnplacedRoute> { ItemListScreen(nav, "unplaced") }
                    composable<CheckedOutRoute> { ItemListScreen(nav, "checked_out") }
                    composable<PhotoViewerRoute> { val r = it.toRoute<PhotoViewerRoute>(); PhotoViewerScreen(nav, r.itemId, r.index) }
                    composable<AddPhotosRoute> { AddPhotosScreen(nav, it.toRoute<AddPhotosRoute>().itemId) }
                    composable<AdminRoute> { AdminScreen(nav, it.toRoute<AdminRoute>().section) }
                }
            }
        }
    }
}
