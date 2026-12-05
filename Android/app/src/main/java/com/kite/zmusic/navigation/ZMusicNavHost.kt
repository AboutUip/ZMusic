package com.kite.zmusic.navigation

import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.kite.zmusic.ZMusicApplication
import com.kite.zmusic.data.NcmConnectivityClient
import com.kite.zmusic.data.PublicInternetProbe
import com.kite.zmusic.data.ServerConfigRepository
import com.kite.zmusic.data.StartupGate
import com.kite.zmusic.data.hasNetworkLink
import com.kite.zmusic.data.resolveStartupGate
import com.kite.zmusic.ui.login.LoginScreen
import com.kite.zmusic.ui.main.MainPlaceholderScreen
import com.kite.zmusic.ui.server.ServerConfigScreen
import com.kite.zmusic.ui.splash.SplashScreen
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay

private object Routes {
    const val Splash = "splash"
    const val ServerConfig = "server_config"
    const val MainPlaceholder = "main_placeholder"
    const val Login = "login"
}

@Composable
fun ZMusicNavHost(modifier: Modifier = Modifier) {
    val navController = rememberNavController()
    val context = LocalContext.current
    val appContext = context.applicationContext
    val app = appContext as ZMusicApplication
    val sessionRepository = remember { app.sessionRepository }
    val serverConfigRepository = remember { ServerConfigRepository(appContext) }

    NavHost(
        navController = navController,
        startDestination = Routes.Splash,
        modifier = modifier,
    ) {
        composable(Routes.Splash) {
            SplashScreen(
                checkReady = {
                    val decision = try {
                        serverConfigRepository.applyToRuntime()
                        resolveStartupGate(
                            linkUp = { appContext.hasNetworkLink() },
                            probe = { NcmConnectivityClient.forStartup().probe() },
                            hasPublicInternet = { PublicInternetProbe.reachable() },
                        )
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        StartupGate.EnterOffline
                    }
                    when (decision) {
                        StartupGate.ServerConfig -> Unit
                        StartupGate.EnterOffline -> app.networkMode.holdOfflineNoInternet()
                        StartupGate.EnterApp -> if (appContext.hasNetworkLink()) {
                            app.networkMode.noteMusicServerReachable()
                            runCatching { app.sessionWarmup.prefetch() }
                        } else {
                            app.networkMode.snapOffline()
                        }
                    }
                    app.pluginEngine.awaitReady()
                    decision != StartupGate.ServerConfig
                },
                pluginWaitNames = app.pluginEngine.splashPendingNames,
                pluginReady = { app.pluginEngine.isReady() },
                accelerate = remember { app.splashAccelStore.current() },
                onFinished = { connected ->
                    app.appUpdateCoordinator.markSplashFinished()
                    val dest = if (connected) Routes.MainPlaceholder else Routes.ServerConfig
                    navController.navigate(dest) {
                        popUpTo(Routes.Splash) { inclusive = true }
                        launchSingleTop = true
                    }
                },
            )
        }
        composable(
            route = Routes.ServerConfig,
            enterTransition = {
                fadeIn(animationSpec = tween(380)) + slideInVertically(
                    animationSpec = tween(380),
                    initialOffsetY = { it / 12 },
                )
            },
            exitTransition = {
                fadeOut(animationSpec = tween(280)) + slideOutVertically(
                    animationSpec = tween(280),
                    targetOffsetY = { it / 16 },
                )
            },
        ) {
            LaunchedEffect(Unit) {
                var leaving = false
                app.networkMode.state.collect {
                    if (leaving) return@collect
                    if (appContext.hasNetworkLink()) return@collect
                    delay(800)
                    if (appContext.hasNetworkLink()) return@collect
                    leaving = true
                    app.networkMode.snapOffline()
                    navController.navigate(Routes.MainPlaceholder) {
                        popUpTo(Routes.ServerConfig) { inclusive = true }
                        launchSingleTop = true
                    }
                }
            }
            ServerConfigScreen(
                serverConfigRepository = serverConfigRepository,
                onConfigured = {
                    navController.navigate(Routes.MainPlaceholder) {
                        popUpTo(Routes.ServerConfig) { inclusive = true }
                        launchSingleTop = true
                    }
                },
            )
        }
        composable(
            route = Routes.MainPlaceholder,
            enterTransition = {
                fadeIn(animationSpec = tween(420)) + slideInVertically(
                    animationSpec = tween(420),
                    initialOffsetY = { it / 10 },
                )
            },
            popEnterTransition = {
                fadeIn(animationSpec = tween(280)) + scaleIn(
                    initialScale = 0.94f,
                    animationSpec = tween(280),
                )
            },
        ) {
            MainPlaceholderScreen(
                sessionRepository = sessionRepository,
                onRequireLogin = {
                    navController.navigate(Routes.Login) {
                        launchSingleTop = true
                    }
                },
            )
        }
        composable(
            route = Routes.Login,
            enterTransition = {
                fadeIn(animationSpec = tween(380)) + slideInVertically(
                    animationSpec = tween(380),
                    initialOffsetY = { it / 12 },
                )
            },
            exitTransition = {
                fadeOut(animationSpec = tween(280)) + slideOutVertically(
                    animationSpec = tween(280),
                    targetOffsetY = { it / 16 },
                )
            },
            popExitTransition = {
                fadeOut(animationSpec = tween(220)) + slideOutHorizontally(
                    animationSpec = tween(280),
                    targetOffsetX = { it },
                )
            },
        ) {
            LoginScreen(
                sessionRepository = sessionRepository,
                onLoggedIn = {
                    navController.navigate(Routes.MainPlaceholder) {
                        popUpTo(Routes.Login) { inclusive = true }
                        launchSingleTop = true
                    }
                },
            )
        }
    }
}
