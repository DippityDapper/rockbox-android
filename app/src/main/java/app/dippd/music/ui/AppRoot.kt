package app.dippd.music.ui

import android.os.SystemClock
import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.LibraryMusic
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextOverflow
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import app.dippd.music.AppContainer
import app.dippd.music.plugins.HostEvent
import app.dippd.music.plugins.Registered
import app.dippd.music.ui.common.BrowseNav
import app.dippd.music.ui.common.LocalBrowseNav
import app.dippd.music.ui.common.LocalShowMessage
import app.dippd.music.ui.common.LocalSongMenu
import app.dippd.music.ui.common.TrackMenuSheet
import app.dippd.music.ui.common.UiMessage
import app.dippd.music.ui.connections.ConnectionSetupHost
import app.dippd.music.ui.connections.ConnectionsScreen
import app.dippd.music.ui.home.HomeScreen
import app.dippd.music.ui.home.NoticeTarget
import app.dippd.music.ui.library.CollectionScreen
import app.dippd.music.ui.library.LibraryScreen
import app.dippd.music.ui.player.MiniPlayer
import app.dippd.music.ui.player.NowPlayingScreen
import app.dippd.music.ui.player.QueueScreen
import app.dippd.music.ui.plugins.PluginDetailsScreen
import app.dippd.music.ui.plugins.PluginScreenHost
import app.dippd.music.ui.plugins.PluginSettingsHost
import app.dippd.music.ui.plugins.PluginsScreen
import app.dippd.music.ui.plugins.SlotLists
import app.dippd.music.ui.plugins.rememberContributions
import app.dippd.music.ui.search.SearchScreen
import app.dippd.music.ui.settings.AboutScreen
import app.dippd.music.ui.settings.UpdatesScreen
import app.dippd.music.ui.settings.EqualizerScreen
import app.dippd.music.ui.settings.ListeningScreen
import app.dippd.music.ui.settings.SettingsScreen
import app.dippd.music.ui.stats.StatsScreen
import app.dippd.music.ui.sync.SyncScreen
import app.dippd.rockbox.sdk.HostUi
import app.dippd.rockbox.sdk.ItemId
import app.dippd.rockbox.sdk.ScreenLink
import app.dippd.rockbox.sdk.ShareHandler
import app.dippd.rockbox.sdk.Track
import app.dippd.rockbox.sdk.ui.ArtworkModels
import app.dippd.rockbox.sdk.ui.LocalAnimationsEnabled
import app.dippd.rockbox.sdk.ui.LocalArtworkModels
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject

@Serializable object HomeRoute
@Serializable object SearchRoute
@Serializable object LibraryRoute
@Serializable data class ItemRoute(val id: String, val title: String)
@Serializable object NowPlayingRoute
@Serializable object QueueRoute
@Serializable object EqualizerRoute
@Serializable object StatsRoute
@Serializable object SettingsRoute
@Serializable object ConnectionsRoute
@Serializable data class ConnectionSetupRoute(val type: String, val connectionId: String? = null)
@Serializable object SyncRoute
@Serializable object ListeningRoute
@Serializable object AboutRoute
@Serializable object UpdatesRoute
@Serializable object PluginsRoute
@Serializable object MoreRoute
@Serializable data class PluginScreenRoute(val pluginId: String, val screen: String, val args: String = "{}")
@Serializable data class PluginSettingsRoute(val pluginId: String, val page: String)
@Serializable data class PluginDetailsRoute(val id: String)

private data class Tab(val label: String, val icon: ImageVector, val route: Any, val key: String = label)

@Composable
fun AppRoot(container: AppContainer) {
    val artwork = remember { ArtworkModels { art, size -> container.artworkUri(art, size) } }
    CompositionLocalProvider(LocalArtworkModels provides artwork) { MainScreen(container) }
}

@Composable
private fun MainScreen(container: AppContainer) {
    val nav = rememberNavController()
    val openScreen: (ScreenLink) -> Unit = { nav.navigate(PluginScreenRoute(it.pluginId, it.screen, it.args.toString())) }
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    var menuTrack by remember { mutableStateOf<Track?>(null) }
    var shareChoices by remember { mutableStateOf<Pair<String, List<Registered<ShareHandler>>>?>(null) }

    val showMessage: (UiMessage) -> Unit = { msg ->
        scope.launch {
            val result = snackbar.showSnackbar(msg.text, actionLabel = msg.actionLabel, withDismissAction = msg.actionLabel == null)
            if (result == SnackbarResult.ActionPerformed) msg.onAction?.invoke()
        }
    }
    val browse = remember(nav) {
        BrowseNav(
            openItem = { id, title -> nav.navigate(ItemRoute(id.toString(), title)) },
            back = { nav.popBackStack() },
        )
    }
    val hostUi = remember {
        object : HostUi {
            override fun showMessage(text: String) = showMessage(UiMessage(text))
            override fun open(screen: String, args: JsonObject) = Unit
        }
    }

    fun handleShare(text: String) {
        val handlers = container.plugins.shareHandlers().filter { runCatching { it.value.accepts(text) }.getOrDefault(false) }
        when (handlers.size) {
            0 -> showMessage(UiMessage("Can't open this link. Turn on a plugin like Quarry."))
            1 -> scope.launch { container.plugins.guarded(handlers[0].pluginId) { handlers[0].value.handle(text, container.plugins.contextFor(handlers[0].pluginId)?.ui ?: hostUi) } }
            else -> shareChoices = text to handlers
        }
    }

    val openUpdates by container.openUpdates.collectAsStateWithLifecycle()
    LaunchedEffect(openUpdates) {
        if (openUpdates) {
            container.openUpdates.value = false
            nav.navigate(UpdatesRoute)
        }
    }
    val shared by container.sharedText.collectAsStateWithLifecycle()
    val ready by container.plugins.ready.collectAsStateWithLifecycle()
    LaunchedEffect(shared, ready) {
        val text = shared
        if (text != null && ready) {
            container.sharedText.value = null
            handleShare(text)
        }
    }
    LaunchedEffect(Unit) {
        container.plugins.events.collect { event ->
            when (event) {
                is HostEvent.Message -> showMessage(UiMessage(event.text))
                is HostEvent.Open -> nav.navigate(PluginScreenRoute(event.pluginId, event.screen, event.args.toString()))
                is HostEvent.OpenItem -> nav.navigate(ItemRoute(event.id.toString(), ""))
                is HostEvent.Removed -> {
                    while (nav.currentBackStackEntry?.belongsTo(event.pluginId) == true) {
                        if (!nav.popBackStack()) break
                    }
                }
            }
        }
    }

    val pluginNav = with(SlotLists) { rememberContributions().navEntries() }
    val tabs = buildList {
        add(Tab("Home", Icons.Default.Home, HomeRoute))
        add(Tab("Search", Icons.Default.Search, SearchRoute))
        add(Tab("Library", Icons.Default.LibraryMusic, LibraryRoute))
        pluginNav.forEach { (c, entry) -> add(Tab(entry.label, entry.icon, PluginScreenRoute(c.pluginId, entry.screen), "plugin:${c.pluginId}:${entry.screen}")) }
    }
    val moreTab = Tab("More", Icons.Default.MoreHoriz, MoreRoute)
    val overflow = if (tabs.size > MAX_TABS) tabs.drop(MAX_TABS - 1) else emptyList()
    val visibleTabs = if (overflow.isEmpty()) tabs else tabs.take(MAX_TABS - 1) + moreTab
    val backStack by nav.currentBackStackEntryAsState()
    val destination = backStack?.destination
    var currentTabKey by rememberSaveable { mutableStateOf("Home") }
    val animations = LocalAnimationsEnabled.current
    val motion = remember { NavMotion() }
    LaunchedEffect(destination) {
        (tabs + moreTab).firstOrNull { it.route !is PluginScreenRoute && destination?.hasRoute(it.route::class) == true }?.let { currentTabKey = it.key }
    }
    val currentTab = visibleTabs.firstOrNull { it.key == currentTabKey } ?: moreTab.takeIf { overflow.any { it.key == currentTabKey } }
    val fullScreen = destination?.hasRoute(NowPlayingRoute::class) == true || destination?.hasRoute(QueueRoute::class) == true ||
        destination?.hasRoute(ConnectionSetupRoute::class) == true

    CompositionLocalProvider(
        LocalShowMessage provides showMessage,
        LocalBrowseNav provides browse,
        LocalSongMenu provides { t: Track -> menuTrack = t },
    ) {
        Scaffold(
            snackbarHost = { SnackbarHost(snackbar) },
            contentWindowInsets = WindowInsets(0, 0, 0, 0),
            bottomBar = {
                if (!fullScreen) {
                    Column {
                        MiniPlayer(onOpen = { nav.navigate(NowPlayingRoute) }, onOpenScreen = openScreen)
                        NavigationBar {
                            visibleTabs.forEach { tab ->
                                NavigationBarItem(
                                    selected = tab == currentTab,
                                    onClick = {
                                        motion.tabSwitchAt = SystemClock.uptimeMillis()
                                        if (tab == currentTab) nav.backToTabRoot(tab.route) else nav.switchTab(tab.route, currentTab?.route)
                                        currentTabKey = tab.key
                                    },
                                    icon = { Icon(tab.icon, null) },
                                    label = { Text(tab.label, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                )
                            }
                        }
                    }
                }
            },
        ) { padding ->
            NavHost(
                nav,
                startDestination = HomeRoute,
                modifier = Modifier.padding(padding).consumeWindowInsets(padding),
                enterTransition = {
                    when {
                        !animations -> EnterTransition.None
                        motion.isTabSwitch() -> fadeIn(tween(FADE_IN_MS, delayMillis = FADE_OUT_MS))
                        targetState.isSheet() -> slideInVertically(tween(SLIDE_MS)) { it }
                        else -> slideInHorizontally(tween(SLIDE_MS)) { it }
                    }
                },
                exitTransition = {
                    when {
                        !animations -> ExitTransition.None
                        motion.isTabSwitch() -> fadeOut(tween(FADE_OUT_MS))
                        targetState.isSheet() -> ExitTransition.KeepUntilTransitionsFinished
                        else -> slideOutHorizontally(tween(SLIDE_MS)) { -it / 4 }
                    }
                },
                popEnterTransition = { popEnter(animations, motion) },
                popExitTransition = { popExit(animations, motion) },
                predictivePopEnterTransition = { popEnter(animations, motion) },
                predictivePopExitTransition = { popExit(animations, motion) },
            ) {
                composable<HomeRoute> {
                    HomeScreen(
                        onStats = { nav.navigate(StatsRoute) },
                        onSettings = { nav.navigate(SettingsRoute) },
                        onConnections = { nav.navigate(ConnectionsRoute) },
                        onUpdates = { nav.navigate(UpdatesRoute) },
                        onNotice = { target ->
                            when (target) {
                                is NoticeTarget.Setup -> nav.navigate(ConnectionSetupRoute(target.type, target.connectionId))
                                is NoticeTarget.PluginDetails -> nav.navigate(PluginDetailsRoute(target.routeId))
                                is NoticeTarget.PluginScreen -> nav.navigate(PluginScreenRoute(target.pluginId, target.screen, target.args.toString()))
                                NoticeTarget.Plugins -> nav.navigate(PluginsRoute)
                                NoticeTarget.Servers -> nav.navigate(ConnectionsRoute)
                                is NoticeTarget.SetPluginEnabled, is NoticeTarget.Dismiss -> Unit
                            }
                        },
                    )
                }
                composable<SearchRoute> { SearchScreen() }
                composable<MoreRoute> {
                    MoreScreen(overflow.map { it.label to it.icon }) { i ->
                        overflow.getOrNull(i)?.let { tab ->
                            nav.navigate(tab.route)
                            currentTabKey = tab.key
                        }
                    }
                }
                composable<LibraryRoute> { LibraryScreen(onSettings = { nav.navigate(SettingsRoute) }) }
                composable<ItemRoute> { entry ->
                    val r = entry.toRoute<ItemRoute>()
                    val id = ItemId.parse(r.id)
                    if (id != null) CollectionScreen(id, r.title)
                }
                composable<NowPlayingRoute> {
                    NowPlayingScreen(onBack = { nav.popBackStack() }, onQueue = { nav.navigate(QueueRoute) }, onSongMenu = { menuTrack = it }, onOpenScreen = openScreen)
                }
                composable<QueueRoute> { QueueScreen(onBack = { nav.popBackStack() }) }
                composable<EqualizerRoute> { EqualizerScreen(onBack = { nav.popBackStack() }) }
                composable<StatsRoute> { StatsScreen(onSources = { nav.navigate(ListeningRoute) }, onSignIn = { type, id -> nav.navigate(ConnectionSetupRoute(type, id)) }) }
                composable<SettingsRoute> {
                    SettingsScreen(
                        onBack = { nav.popBackStack() },
                        onConnections = { nav.navigate(ConnectionsRoute) },
                        onPlugins = { nav.navigate(PluginsRoute) },
                        onSync = { nav.navigate(SyncRoute) },
                        onListening = { nav.navigate(ListeningRoute) },
                        onEqualizer = { nav.navigate(EqualizerRoute) },
                        onAbout = { nav.navigate(AboutRoute) },
                        onUpdates = { nav.navigate(UpdatesRoute) },
                        onPluginSettings = { pluginId, page -> nav.navigate(PluginSettingsRoute(pluginId, page)) },
                    )
                }
                composable<ListeningRoute> { ListeningScreen(onBack = { nav.popBackStack() }) }
                composable<ConnectionsRoute> {
                    ConnectionsScreen(
                        onBack = { nav.popBackStack() },
                        onSetup = { type, id -> nav.navigate(ConnectionSetupRoute(type, id)) },
                        onPlugins = { nav.navigate(PluginsRoute) },
                    )
                }
                composable<ConnectionSetupRoute> { entry ->
                    val r = entry.toRoute<ConnectionSetupRoute>()
                    ConnectionSetupHost(r.type, r.connectionId, onDone = { nav.popBackStack() })
                }
                composable<SyncRoute> { SyncScreen(onBack = { nav.popBackStack() }) }
                composable<AboutRoute> { AboutScreen(onBack = { nav.popBackStack() }) }
                composable<UpdatesRoute> { UpdatesScreen(onBack = { nav.popBackStack() }) }
                composable<PluginsRoute> {
                    PluginsScreen(onBack = { nav.popBackStack() }, onOpen = { nav.navigate(PluginDetailsRoute(it)) })
                }
                composable<PluginDetailsRoute> { entry ->
                    PluginDetailsScreen(
                        id = entry.toRoute<PluginDetailsRoute>().id,
                        onBack = { nav.popBackStack() },
                        onOpenSettings = { pluginId, page -> nav.navigate(PluginSettingsRoute(pluginId, page)) },
                    )
                }
                composable<PluginScreenRoute> { entry ->
                    val r = entry.toRoute<PluginScreenRoute>()
                    PluginScreenHost(r.pluginId, r.screen, r.args, onBack = { nav.popBackStack() })
                }
                composable<PluginSettingsRoute> { entry ->
                    val r = entry.toRoute<PluginSettingsRoute>()
                    PluginSettingsHost(r.pluginId, r.page, onBack = { nav.popBackStack() })
                }
            }
        }

        menuTrack?.let { t -> TrackMenuSheet(t, onDismiss = { menuTrack = null }) }
        shareChoices?.let { (text, handlers) ->
            AlertDialog(
                onDismissRequest = { shareChoices = null },
                title = { Text("Open link with") },
                text = {
                    Column {
                        handlers.forEach { h ->
                            ListItem(
                                headlineContent = { Text(h.value.label) },
                                supportingContent = { Text(container.plugins.pluginName(h.pluginId)) },
                                modifier = Modifier.clickable {
                                    shareChoices = null
                                    scope.launch { container.plugins.guarded(h.pluginId) { h.value.handle(text, container.plugins.contextFor(h.pluginId)?.ui ?: hostUi) } }
                                },
                            )
                        }
                    }
                },
                confirmButton = { TextButton(onClick = { shareChoices = null }) { Text("Cancel") } },
            )
        }
    }
}

private const val MAX_TABS = 5
private const val SLIDE_MS = 300
private const val FADE_OUT_MS = 90
private const val FADE_IN_MS = 210
private const val TAB_SWITCH_WINDOW_MS = 600L

private fun AnimatedContentTransitionScope<NavBackStackEntry>.popEnter(animations: Boolean, motion: NavMotion): EnterTransition = when {
    !animations -> EnterTransition.None
    motion.isTabSwitch() -> fadeIn(tween(FADE_IN_MS, delayMillis = FADE_OUT_MS))
    initialState.isSheet() -> EnterTransition.None
    else -> slideInHorizontally(tween(SLIDE_MS)) { -it / 4 }
}

private fun AnimatedContentTransitionScope<NavBackStackEntry>.popExit(animations: Boolean, motion: NavMotion): ExitTransition = when {
    !animations -> ExitTransition.None
    motion.isTabSwitch() -> fadeOut(tween(FADE_OUT_MS))
    initialState.isSheet() -> slideOutVertically(tween(SLIDE_MS)) { it }
    else -> slideOutHorizontally(tween(SLIDE_MS)) { it }
}

private class NavMotion {
    var tabSwitchAt = 0L

    fun isTabSwitch(): Boolean = SystemClock.uptimeMillis() - tabSwitchAt < TAB_SWITCH_WINDOW_MS
}

private fun NavBackStackEntry.belongsTo(pluginId: String): Boolean = when {
    destination.hasRoute(PluginScreenRoute::class) -> toRoute<PluginScreenRoute>().pluginId == pluginId
    destination.hasRoute(PluginSettingsRoute::class) -> toRoute<PluginSettingsRoute>().pluginId == pluginId
    else -> false
}

private fun NavBackStackEntry.isSheet(): Boolean =
    destination.hasRoute(NowPlayingRoute::class) || destination.hasRoute(QueueRoute::class)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MoreScreen(entries: List<Pair<String, ImageVector>>, onOpen: (Int) -> Unit) {
    Scaffold(topBar = { TopAppBar(title = { Text("More") }) }) { padding ->
        LazyColumn(Modifier.padding(padding)) {
            itemsIndexed(entries) { i, (label, icon) ->
                ListItem(
                    modifier = Modifier.clickable { onOpen(i) },
                    leadingContent = { Icon(icon, null) },
                    headlineContent = { Text(label) },
                )
            }
        }
    }
}

private fun NavHostController.backToTabRoot(route: Any) {
    if (!popBackStack(route, inclusive = false)) {
        navigate(route) {
            popUpTo(graph.findStartDestination().id)
            launchSingleTop = true
        }
    }
}

private fun NavHostController.switchTab(route: Any, leaving: Any?) {
    val plugin = route is PluginScreenRoute
    navigate(route) {
        popUpTo(graph.findStartDestination().id) { saveState = leaving !is PluginScreenRoute }
        launchSingleTop = !plugin
        restoreState = !plugin
    }
}
