package de.techkev.inventa.ui

import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.fillMaxSize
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
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.staticCompositionLocalOf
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
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavGraphBuilder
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
import de.techkev.inventa.ui.trash.TrashScreen
import de.techkev.inventa.ui.theme.Ink
import de.techkev.inventa.ui.theme.ts

val LocalAppVm = compositionLocalOf<AppViewModel> { error("no AppViewModel") }
val LocalSnackbar = compositionLocalOf { SnackbarHostState() }

/** Set by full-screen phases (camera, history) to hide the bottom navigation. */
val LocalImmersive = compositionLocalOf<MutableState<Boolean>> { mutableStateOf(false) }

val LocalNav = staticCompositionLocalOf<NavHostController?> { null }

/**
 * True while the calling screen is the top of the back stack. Sheets and other
 * extra windows of a screen use it to step aside while a screen opened from
 * them (photo viewer, move) is on top: a window left open there would swallow
 * the system back gesture meant for that screen.
 */
@Composable
fun isTopScreen(): Boolean {
    val nav = LocalNav.current ?: return true
    val entry = LocalLifecycleOwner.current as? NavBackStackEntry ?: return true
    // Start with the real top entry: a screen composed for a predictive back preview must not
    // count as top for even one frame, or its sheet window opens and cancels the gesture.
    val top by nav.currentBackStackEntryFlow.collectAsState(nav.currentBackStackEntry)
    return top?.id == entry.id
}

// --- motion -------------------------------------------------------------------------
// Forward: the new screen slides in from the right over the old one, which drifts a
// little to the left. Back is the mirror image, left to right: the top screen slides
// out to the right, the one below comes back from the left. The predictive back
// gesture scrubs through the same transition, so the screen follows the finger.
// Tabs fade through.

private const val NAV_MS = 320
private val Emphasized = CubicBezierEasing(0.2f, 0f, 0f, 1f)

private fun <T> navTween(ms: Int = NAV_MS, delay: Int = 0) = tween<T>(ms, delay, Emphasized)

private val pushIn = slideInHorizontally(navTween()) { it / 4 } + fadeIn(navTween(NAV_MS / 2))
private val pushOut = slideOutHorizontally(navTween()) { -it / 10 } + fadeOut(navTween(), targetAlpha = 0.6f)
private val popIn = slideInHorizontally(navTween()) { -it / 10 } + fadeIn(navTween(), initialAlpha = 0.6f)
private val popOut = slideOutHorizontally(navTween()) { it }
// The back gesture already reports eased progress; linear keeps the screen under the finger.
private val gestureIn = slideInHorizontally(tween(NAV_MS, easing = LinearEasing)) { -it / 10 } +
    fadeIn(tween(NAV_MS, easing = LinearEasing), initialAlpha = 0.6f)
private val gestureOut = slideOutHorizontally(tween(NAV_MS, easing = LinearEasing)) { it }
private val tabIn = fadeIn(tween(210, 90, LinearOutSlowInEasing)) + scaleIn(tween(210, 90, LinearOutSlowInEasing), initialScale = 0.96f)
private val tabOut = fadeOut(tween(90, easing = FastOutLinearInEasing))

/** Entry the last bottom-navigation tab switch led to; that change fades instead of sliding. */
internal object TabMotion {
    var entryId: String? = null
}

private fun AnimatedContentTransitionScope<NavBackStackEntry>.isTabSwitch() = targetState.id == TabMotion.entryId

/** Height kept free for the bottom bar below normal screens. */
private val LocalBarSpace = compositionLocalOf { 0.dp }

/**
 * Every screen gets an opaque background (screens overlap while they move). Normal
 * screens keep the space of the bottom bar free, full-screen ones go under it.
 */
private inline fun <reified T : Any> NavGraphBuilder.screen(
    fullScreen: Boolean = false,
    noinline content: @Composable (NavBackStackEntry) -> Unit,
) = composable<T> { entry ->
    Box(
        Modifier.fillMaxSize().background(Ink.bg)
            .padding(bottom = if (fullScreen) 0.dp else LocalBarSpace.current),
    ) { content(entry) }
}

/** Sync cloud + profile avatar; top right on the main screens. */
@Composable
fun TopBarActions(nav: NavHostController) {
    val vm = LocalAppVm.current
    val state by vm.syncStatus.state.collectAsStateWithLifecycle()
    val pending by vm.pending.collectAsStateWithLifecycle()
    val session by vm.session.collectAsStateWithLifecycle()
    SyncIndicator(state, pending, vm::syncNow)
    Box(
        Modifier.size(48.dp).clip(CircleShape).clickable(role = Role.Button) { nav.navigate(SettingsRoute) { launchSingleTop = true } }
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
        CompositionLocalProvider(LocalNav provides nav) { MainScaffold(vm, nav, snackbar, immersive) }
    }
}

@Composable
private fun MainScaffold(vm: AppViewModel, nav: NavHostController, snackbar: SnackbarHostState, immersive: MutableState<Boolean>) {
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
            // Slides instead of popping in and out; the screens keep their size meanwhile (see `screen`).
            AnimatedVisibility(showNav, enter = slideInVertically(navTween()) { it }, exit = slideOutVertically(navTween()) { it }) {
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
    ) { _ ->
        // Full height for every screen; the bottom bar space is reserved per screen, so the
        // layout does not jump while the bar slides in or out.
        val barSpace = if (immersive.value) 0.dp
        else 80.dp + WindowInsets.systemBars.only(WindowInsetsSides.Bottom).asPaddingValues().calculateBottomPadding()
        CompositionLocalProvider(LocalBarSpace provides barSpace) {
            NavHost(
                nav, startDestination = HomeRoute, modifier = Modifier.fillMaxSize().background(Ink.bg),
                enterTransition = { if (isTabSwitch()) tabIn else pushIn },
                exitTransition = { if (isTabSwitch()) tabOut else pushOut },
                popEnterTransition = { popIn },
                popExitTransition = { popOut },
                // Without these the library shrinks the screen during the back gesture instead.
                predictivePopEnterTransition = { gestureIn },
                predictivePopExitTransition = { gestureOut },
            ) {
                screen<HomeRoute> { HomeScreen(nav) }
                screen<LocationRoute> { LocationScreen(nav) }
                screen<ItemRoute> { ItemScreen(nav, it.toRoute<ItemRoute>().id) }
                screen<CaptureRoute> { CaptureScreen(nav) }
                screen<MoveRoute>(fullScreen = true) { val r = it.toRoute<MoveRoute>(); MoveScreen(nav, r.kind, r.id) }
                screen<SettingsRoute> { SettingsScreen(nav) }
                screen<TrashRoute> { TrashScreen(nav) }
                screen<InboxRoute> { InboxScreen(nav) }
                screen<UnplacedRoute> { ItemListScreen(nav, "unplaced") }
                screen<CheckedOutRoute> { ItemListScreen(nav, "checked_out") }
                screen<PhotoViewerRoute>(fullScreen = true) { val r = it.toRoute<PhotoViewerRoute>(); PhotoViewerScreen(nav, r.itemId, r.index) }
                screen<AddPhotosRoute>(fullScreen = true) { AddPhotosScreen(nav, it.toRoute<AddPhotosRoute>().itemId) }
                screen<AdminRoute> { AdminScreen(nav, it.toRoute<AdminRoute>().section) }
            }
        }
    }
}
