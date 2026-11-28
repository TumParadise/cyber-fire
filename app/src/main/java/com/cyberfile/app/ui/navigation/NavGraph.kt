package com.cyberfile.app.ui.navigation

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.NavType
import androidx.navigation.compose.composable
import androidx.navigation.navArgument
import com.cyberfile.app.domain.model.FileCategory
import com.cyberfile.app.ui.analyzer.AnalyzerScreen
import com.cyberfile.app.ui.files.FilesScreen
import com.cyberfile.app.ui.files.FilesViewModel
import com.cyberfile.app.ui.home.HomeScreen
import com.cyberfile.app.ui.search.SearchMode
import com.cyberfile.app.ui.search.SearchScreen
import com.cyberfile.app.ui.settings.SettingsScreen

/** Switches bottom-nav tab, keeping each tab's state. */
fun NavHostController.navigateToTab(route: String) {
    navigate(route) {
        popUpTo(graph.findStartDestination().id) { saveState = true }
        launchSingleTop = true
        restoreState = true
    }
}

@Composable
fun CyberFileNavGraph(
    navController: NavHostController,
    filesViewModel: FilesViewModel,
    modifier: Modifier = Modifier
) {
    /** Leaves the current full-screen page and shows [folder] in the Files tab. */
    val showInFiles: (String) -> Unit = { folder ->
        navController.popBackStack()
        filesViewModel.openFolder(folder)
        navController.navigateToTab(BottomNavItem.Files.route)
    }

    NavHost(
        navController = navController,
        startDestination = BottomNavItem.Home.route,
        modifier = modifier
    ) {
        composable(BottomNavItem.Home.route) {
            HomeScreen(
                onOpenFolder = { path ->
                    filesViewModel.openFolder(path)
                    navController.navigateToTab(BottomNavItem.Files.route)
                },
                onSearch = { navController.navigate(SearchRoute.build(SearchMode.SEARCH)) },
                onOpenCategory = { category: FileCategory ->
                    navController.navigate(SearchRoute.build(SearchMode.CATEGORY, category))
                },
                onOpenRecent = { navController.navigate(SearchRoute.build(SearchMode.RECENT)) },
                onOpenAnalyzer = { navController.navigate(ANALYZER_ROUTE) }
            )
        }
        composable(BottomNavItem.Files.route) {
            FilesScreen(
                viewModel = filesViewModel,
                onSearch = { folder ->
                    navController.navigate(SearchRoute.build(SearchMode.SEARCH, path = folder))
                }
            )
        }
        composable(BottomNavItem.Settings.route) { SettingsScreen() }
        composable(
            route = SearchRoute.PATTERN,
            arguments = listOf(
                navArgument("mode") { type = NavType.StringType },
                navArgument("category") {
                    type = NavType.StringType
                    defaultValue = ""
                },
                navArgument("path") {
                    type = NavType.StringType
                    defaultValue = ""
                }
            )
        ) {
            SearchScreen(
                onBack = { navController.popBackStack() },
                onOpenLocation = showInFiles
            )
        }
        composable(ANALYZER_ROUTE) {
            AnalyzerScreen(
                onBack = { navController.popBackStack() },
                onOpenLocation = showInFiles
            )
        }
    }
}
