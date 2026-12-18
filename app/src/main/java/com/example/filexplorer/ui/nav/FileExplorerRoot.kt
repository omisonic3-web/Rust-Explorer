package com.example.filexplorer.ui.nav

import android.net.Uri
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.material3.adaptive.navigationsuite.NavigationSuiteScaffold
import androidx.compose.material3.adaptive.navigationsuite.NavigationSuiteType
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.example.filexplorer.data.prefs.AppPreferences
import com.example.filexplorer.data.prefs.AppSettings
import com.example.filexplorer.domain.model.BrowseTarget
import com.example.filexplorer.ui.browser.BrowserScreen
import com.example.filexplorer.ui.components.LocalSnackbar
import com.example.filexplorer.ui.dashboard.DashboardScreen
import com.example.filexplorer.ui.insights.InsightsScreen
import com.example.filexplorer.ui.ops.OperationHost
import com.example.filexplorer.ui.search.SearchScreen
import com.example.filexplorer.ui.settings.SettingsScreen
import com.example.filexplorer.ui.theme.FileExplorerTheme
import com.example.filexplorer.ui.viewer.ImageViewerScreen
import com.example.filexplorer.ui.viewer.TextEditorScreen
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import javax.inject.Inject

enum class Tab(val label: String, val icon: androidx.compose.ui.graphics.vector.ImageVector) {
    HOME("Home", Icons.Default.Home), FILES("Browse", Icons.Default.Folder), SEARCH("Search", Icons.Default.Search),
    CLEAN("Storage", Icons.Default.CleaningServices), SETTINGS("Settings", Icons.Default.Settings),
}

@HiltViewModel
class MainViewModel @Inject constructor(prefs: AppPreferences) : ViewModel() {
    val settings: StateFlow<AppSettings> = prefs.settings.stateIn(viewModelScope, SharingStarted.Eagerly, AppSettings())
    val tab = MutableStateFlow(Tab.HOME)
    val pendingBrowse = MutableStateFlow<BrowseTarget?>(null)
    val currentFolder = MutableStateFlow<String?>(null)

    fun browse(t: BrowseTarget) { pendingBrowse.value = t; tab.value = Tab.FILES }
}

@Composable
fun FileExplorerRoot(main: MainViewModel = hiltViewModel()) {
    val settings by main.settings.collectAsStateWithLifecycle()
    FileExplorerTheme(settings.theme, settings.dynamicColor, settings.density) {
        Surface(Modifier.fillMaxSize()) { PermissionGate { AppNav(main) } }
    }
}

@Composable
private fun AppNav(main: MainViewModel) {
    val nav = rememberNavController()
    val snackbar = remember { SnackbarHostState() }
    val route by nav.currentBackStackEntryAsState()
    val onMain = route?.destination?.route == "main"
    CompositionLocalProvider(LocalSnackbar provides snackbar) {
        Box(Modifier.fillMaxSize()) {
            NavHost(nav, "main",
                enterTransition = { fadeIn(tween(220)) + slideInHorizontally(tween(260)) { it / 6 } },
                exitTransition = { fadeOut(tween(160)) },
                popEnterTransition = { fadeIn(tween(220)) },
                popExitTransition = { fadeOut(tween(160)) + slideOutHorizontally(tween(260)) { it / 6 } },
            ) {
                composable("main") {
                    MainShell(main,
                        onOpenImage = { nav.navigate("image?path=${Uri.encode(it)}") },
                        onOpenText = { nav.navigate("text?path=${Uri.encode(it)}") })
                }
                composable("image?path={path}", listOf(navArgument("path") { type = NavType.StringType })) {
                    ImageViewerScreen(it.arguments?.getString("path").orEmpty(), onBack = { nav.popBackStack() })
                }
                composable("text?path={path}", listOf(navArgument("path") { type = NavType.StringType })) {
                    TextEditorScreen(it.arguments?.getString("path").orEmpty(), onBack = { nav.popBackStack() })
                }
            }
            SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).padding(bottom = if (onMain) 88.dp else 0.dp).navigationBarsPadding())
        }
    }
}

@Composable
private fun MainShell(main: MainViewModel, onOpenImage: (String) -> Unit, onOpenText: (String) -> Unit) {
    val tab by main.tab.collectAsStateWithLifecycle()
    val pending by main.pendingBrowse.collectAsStateWithLifecycle()
    val folder by main.currentFolder.collectAsStateWithLifecycle()
    val wide = LocalConfiguration.current.screenWidthDp >= 1000   // large tablet / unfolded foldable: permanent drawer

    NavigationSuiteScaffold(
        navigationSuiteItems = {
            Tab.values().forEach { t ->
                item(
                    selected = tab == t,
                    onClick = { main.tab.value = t },
                    icon = { Icon(t.icon, contentDescription = null) },
                    label = { Text(t.label) },
                    alwaysShowLabel = true,
                )
            }
        },
        layoutType = if (wide) NavigationSuiteType.NavigationDrawer else
            androidx.compose.material3.adaptive.navigationsuite.NavigationSuiteScaffoldDefaults.calculateFromAdaptiveInfo(
                androidx.compose.material3.adaptive.currentWindowAdaptiveInfo()),
    ) {
        Box(Modifier.fillMaxSize()) {
            Crossfade(targetState = tab, label = "tab") { current -> when (current) {
                Tab.HOME -> DashboardScreen(onBrowse = main::browse)
                Tab.FILES -> BrowserScreen(pending, onTargetConsumed = { main.pendingBrowse.value = null }, onOpenImage = onOpenImage, onOpenText = onOpenText,
                    onFolderChanged = { main.currentFolder.value = it })
                Tab.SEARCH -> SearchScreen(folder, onOpenFolder = { main.browse(BrowseTarget.Folder(it)) })
                Tab.CLEAN -> InsightsScreen()
                Tab.SETTINGS -> SettingsScreen()
            } }
            OperationHost(Modifier.align(Alignment.BottomCenter))
        }
    }
}
