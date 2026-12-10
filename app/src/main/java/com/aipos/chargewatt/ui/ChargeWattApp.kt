package com.aipos.chargewatt.ui

import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationDrawerItemDefaults
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.adaptive.navigationsuite.NavigationSuiteDefaults
import androidx.compose.material3.adaptive.navigationsuite.NavigationSuiteScaffold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.aipos.chargewatt.ui.health.HealthRoute
import com.aipos.chargewatt.ui.history.HistoryRoute
import com.aipos.chargewatt.ui.history.SessionDetailRoute
import com.aipos.chargewatt.ui.meter.MeterRoute
import com.aipos.chargewatt.ui.navigation.HealthRoute as HealthDest
import com.aipos.chargewatt.ui.navigation.HistoryRoute as HistoryDest
import com.aipos.chargewatt.ui.navigation.MeterRoute as MeterDest
import com.aipos.chargewatt.ui.navigation.SessionDetailRoute as SessionDetailDest
import com.aipos.chargewatt.ui.navigation.SettingsRoute as SettingsDest
import com.aipos.chargewatt.ui.navigation.TopLevelDestination
import com.aipos.chargewatt.ui.settings.SettingsRoute

@Composable
fun ChargeWattApp(
    modifier: Modifier = Modifier,
) {
    val navController = rememberNavController()
    val snackbarHostState = remember { SnackbarHostState() }
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentDestination = backStackEntry?.destination
    val colorScheme = MaterialTheme.colorScheme

    val suiteItemColors = NavigationSuiteDefaults.itemColors(
        navigationBarItemColors = NavigationBarItemDefaults.colors(
            selectedIconColor = colorScheme.onPrimaryContainer,
            selectedTextColor = colorScheme.onSurface,
            indicatorColor = colorScheme.primaryContainer,
            unselectedIconColor = colorScheme.onSurfaceVariant,
            unselectedTextColor = colorScheme.onSurfaceVariant,
        ),
        navigationRailItemColors = NavigationRailItemDefaults.colors(
            selectedIconColor = colorScheme.onPrimaryContainer,
            selectedTextColor = colorScheme.onSurface,
            indicatorColor = colorScheme.primaryContainer,
            unselectedIconColor = colorScheme.onSurfaceVariant,
            unselectedTextColor = colorScheme.onSurfaceVariant,
        ),
        navigationDrawerItemColors = NavigationDrawerItemDefaults.colors(
            selectedContainerColor = colorScheme.primaryContainer,
            selectedIconColor = colorScheme.onPrimaryContainer,
            selectedTextColor = colorScheme.onPrimaryContainer,
            unselectedIconColor = colorScheme.onSurfaceVariant,
            unselectedTextColor = colorScheme.onSurfaceVariant,
        ),
    )

    val suiteColors = NavigationSuiteDefaults.colors(
        navigationBarContainerColor = colorScheme.surfaceContainer,
        navigationBarContentColor = colorScheme.onSurface,
        navigationRailContainerColor = colorScheme.surfaceContainer,
        navigationRailContentColor = colorScheme.onSurface,
        navigationDrawerContainerColor = colorScheme.surfaceContainer,
        navigationDrawerContentColor = colorScheme.onSurface,
    )

    NavigationSuiteScaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = colorScheme.surface,
        contentColor = colorScheme.onSurface,
        navigationSuiteColors = suiteColors,
        navigationSuiteItems = {
            TopLevelDestination.entries.forEach { dest ->
                val isSelected = when (dest) {
                    TopLevelDestination.METER -> currentDestination?.hasRoute<MeterDest>() == true
                    TopLevelDestination.HISTORY ->
                        currentDestination?.hasRoute<HistoryDest>() == true ||
                            currentDestination?.hasRoute<SessionDetailDest>() == true
                    TopLevelDestination.HEALTH -> currentDestination?.hasRoute<HealthDest>() == true
                    TopLevelDestination.SETTINGS -> currentDestination?.hasRoute<SettingsDest>() == true
                }
                item(
                    selected = isSelected,
                    onClick = {
                        navController.navigate(dest.route) {
                            popUpTo(navController.graph.findStartDestination().id) {
                                saveState = true
                            }
                            launchSingleTop = true
                            restoreState = true
                        }
                    },
                    icon = {
                        Icon(
                            painter = painterResource(
                                if (isSelected) dest.filledIconRes else dest.outlinedIconRes
                            ),
                            contentDescription = null,
                        )
                    },
                    label = {
                        Text(
                            text = stringResource(dest.labelRes),
                            style = MaterialTheme.typography.labelMedium,
                        )
                    },
                    colors = suiteItemColors,
                )
            }
        },
    ) {
        Scaffold(
            modifier = Modifier.fillMaxSize(),
            containerColor = colorScheme.surface,
            snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
            contentWindowInsets = WindowInsets(0, 0, 0, 0),
        ) { innerPadding ->
            NavHost(
                navController = navController,
                startDestination = MeterDest,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
            ) {
                composable<MeterDest> {
                    MeterRoute(snackbarHostState = snackbarHostState)
                }
                composable<HistoryDest> {
                    HistoryRoute(
                        onOpenSession = { sessionId ->
                            navController.navigate(SessionDetailDest(sessionId))
                        },
                        onNavigateToMeter = {
                            navController.navigate(MeterDest) {
                                popUpTo(navController.graph.findStartDestination().id) {
                                    saveState = true
                                }
                                launchSingleTop = true
                                restoreState = true
                            }
                        },
                    )
                }
                composable<SessionDetailDest> {
                    SessionDetailRoute(
                        snackbarHostState = snackbarHostState,
                        onNavigateBack = { navController.popBackStack() },
                    )
                }
                composable<HealthDest> {
                    HealthRoute()
                }
                composable<SettingsDest> {
                    SettingsRoute()
                }
            }
        }
    }
}

