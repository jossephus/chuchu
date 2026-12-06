package com.jossephus.chuchu.ui

import android.app.Application
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.jossephus.chuchu.R
import com.jossephus.chuchu.data.repository.SettingsRepository
import com.jossephus.chuchu.plugin.PluginManager
import com.jossephus.chuchu.service.terminal.TerminalSessionRepository
import com.jossephus.chuchu.ui.screens.AddServer.AddServerScreen
import com.jossephus.chuchu.ui.screens.AddServer.AddServerViewModel
import com.jossephus.chuchu.ui.screens.Keys.KeysViewModel
import com.jossephus.chuchu.ui.screens.ServerList.ServerListScreen
import com.jossephus.chuchu.ui.screens.ServerList.ServerListViewModel
import com.jossephus.chuchu.ui.screens.SessionBrowser.SessionBrowserScreen
import com.jossephus.chuchu.ui.screens.SessionBrowser.SessionBrowserViewModel
import com.jossephus.chuchu.ui.screens.SessionBrowser.SessionPickerStyle
import com.jossephus.chuchu.ui.screens.SessionBrowser.opensSessionBrowser
import com.jossephus.chuchu.ui.screens.Settings.SettingsBackupViewModel
import com.jossephus.chuchu.ui.screens.Settings.SettingsScreen
import com.jossephus.chuchu.ui.screens.Terminal.TerminalScreen
import com.jossephus.chuchu.ui.screens.Terminal.TerminalViewModel
import com.jossephus.chuchu.ui.security.VerificationResult
import com.jossephus.chuchu.ui.security.requireUserVerification

@Composable
fun ApplicationNavController() {
    val navController = rememberNavController()
    val context = LocalContext.current
    val application = context.applicationContext as Application
    val lifecycleOwner = LocalLifecycleOwner.current
    var appUnlocked by rememberSaveable { mutableStateOf(false) }
    var unlockPromptRequested by rememberSaveable { mutableStateOf(false) }
    var appLockBlockedUntilToggle by rememberSaveable { mutableStateOf(false) }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { source, event ->
            if (event == Lifecycle.Event.ON_STOP) {
                val isConfigChange =
                    (source as? android.app.Activity)?.isChangingConfigurations == true
                if (!isConfigChange) {
                    appUnlocked = false
                    unlockPromptRequested = false
                    appLockBlockedUntilToggle = false
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val sessionRepository = remember(application) { TerminalSessionRepository.getInstance(application) }
    val tabToShow by sessionRepository.tabToShow.collectAsStateWithLifecycle()
    LaunchedEffect(tabToShow) {
        val tab = tabToShow ?: return@LaunchedEffect
        sessionRepository.tabShown()
        val hostId = tab.spec.hostId
        val current = navController.currentBackStackEntry
        val showing =
            if (hostId == null) {
                current?.destination?.route == "terminal/local"
            } else {
                current?.destination?.route?.startsWith("terminal/{id}") == true && current.arguments?.getLong("id") == hostId
            }
        if (!showing) {
            navController.navigate(if (hostId == null) "terminal/local" else "terminal/$hostId") {
                popUpTo("servers")
            }
        }
    }

    NavHost(navController = navController, startDestination = "servers") {
        composable("servers") {
            val vm: ServerListViewModel =
                viewModel(factory = ServerListViewModel.factory(application))
            val settingsRepo = SettingsRepository.getInstance(application)
            val requireAuthOnConnect by
                settingsRepo.requireAuthOnConnect.collectAsStateWithLifecycle()
            val localShellEnabled by settingsRepo.localShellEnabled.collectAsStateWithLifecycle()
            val sessionPickerStyle by settingsRepo.sessionPickerStyle.collectAsStateWithLifecycle()
            val hosts by vm.hosts.collectAsStateWithLifecycle()
            val searchQuery by vm.search.collectAsStateWithLifecycle()
            ServerListScreen(
                hosts = hosts,
                searchQuery = searchQuery,
                onSearchChange = vm::updateSearchQuery,
                onAddServer = { navController.navigate("servers/add") },
                localShellEnabled = localShellEnabled,
                onOpenLocalShell = localShell@{
                        if (!localShellEnabled) return@localShell
                        if (!requireAuthOnConnect) {
                            navController.navigate("terminal/local")
                        } else {
                            requireUserVerification(
                                context = context,
                                title = context.getString(R.string.verification_local_shell_title),
                                subtitle = context.getString(R.string.verification_local_shell_subtitle),
                            ) { result ->
                                if (result == VerificationResult.Success) {
                                    navController.navigate("terminal/local")
                                }
                            }
                        }
                    },
                onEditServer = { id -> navController.navigate("servers/edit/$id") },
                onCopyServer = { id -> navController.navigate("servers/copy/$id") },
                onConnectServer = { id ->
                    val host = hosts.firstOrNull { it.id == id }
                    val hostRequiresAuth = host?.requireAuthOnConnect == true
                    val mustVerify = requireAuthOnConnect || hostRequiresAuth
                    val route =
                        if (host != null && host.opensSessionBrowser(sessionPickerStyle, PluginManager.getInstance(context))) "sessions/$id" else "terminal/$id"
                    if (!mustVerify) {
                        navController.navigate(route)
                    } else {
                        requireUserVerification(
                            context = context,
                            title = context.getString(R.string.verification_connect_title),
                            subtitle = context.getString(R.string.verification_connect_subtitle),
                        ) { result ->
                            if (result == VerificationResult.Success) {
                                navController.navigate(route)
                            }
                        }
                    }
                },
                onDeleteServer = vm::deleteServer,
                onOpenSettings = { navController.navigate("settings") },
            )
        }
        composable("settings") {
            val settingsRepo = SettingsRepository.getInstance(application)
            val backupViewModel: SettingsBackupViewModel =
                viewModel(factory = SettingsBackupViewModel.factory(application))
            val keysViewModel: KeysViewModel =
                viewModel(factory = KeysViewModel.factory(application))
            val themeName by settingsRepo.themeName.collectAsStateWithLifecycle()
            val fontName by settingsRepo.fontName.collectAsStateWithLifecycle()
            val appLockEnabled by settingsRepo.appLockEnabled.collectAsStateWithLifecycle()
            val requireAuthOnConnect by
                settingsRepo.requireAuthOnConnect.collectAsStateWithLifecycle()
            val accessoryLayoutIds by settingsRepo.accessoryLayoutIds.collectAsStateWithLifecycle()
            val accessoryBarSingleRow by
                settingsRepo.accessoryBarSingleRow.collectAsStateWithLifecycle()
            val accessoryBarOnlyWithKeyboard by
                settingsRepo.accessoryBarOnlyWithKeyboard.collectAsStateWithLifecycle()
            val accessoryOneShotModifiers by
                settingsRepo.accessoryOneShotModifiers.collectAsStateWithLifecycle()
            val customKeyGroups by
                settingsRepo.terminalCustomKeyGroups.collectAsStateWithLifecycle()
            val showCustomActionsFab by
                settingsRepo.showCustomActionsFab.collectAsStateWithLifecycle()
            val builtinShortcuts by settingsRepo.builtinShortcuts.collectAsStateWithLifecycle()
            val tabMode by settingsRepo.terminalTabMode.collectAsStateWithLifecycle()
            val sessionPickerStyle by settingsRepo.sessionPickerStyle.collectAsStateWithLifecycle()
            val localShellEnabled by settingsRepo.localShellEnabled.collectAsStateWithLifecycle()
            val keepScreenAwake by settingsRepo.keepScreenAwake.collectAsStateWithLifecycle()
            val hideStatusBar by settingsRepo.hideStatusBar.collectAsStateWithLifecycle()
            val hideScreenContents by settingsRepo.hideScreenContents.collectAsStateWithLifecycle()
            val disableAutocorrect by settingsRepo.disableAutocorrect.collectAsStateWithLifecycle()
            val remoteClipboardWriteEnabled by
                settingsRepo.remoteClipboardWriteEnabled.collectAsStateWithLifecycle()
            val themeMode by settingsRepo.themeMode.collectAsStateWithLifecycle()
            val terminalFontSize by settingsRepo.terminalFontSize.collectAsStateWithLifecycle()
            val lightThemeName by settingsRepo.lightThemeName.collectAsStateWithLifecycle()
            SettingsScreen(
                currentTheme = themeName,
                currentFont = fontName,
                appLockEnabled = appLockEnabled,
                requireAuthOnConnect = requireAuthOnConnect,
                localShellEnabled = localShellEnabled,
                keepScreenAwake = keepScreenAwake,
                hideStatusBar = hideStatusBar,
                hideScreenContents = hideScreenContents,
                disableAutocorrect = disableAutocorrect,
                remoteClipboardWriteEnabled = remoteClipboardWriteEnabled,
                currentAccessoryLayoutIds = accessoryLayoutIds,
                accessoryBarSingleRow = accessoryBarSingleRow,
                accessoryBarOnlyWithKeyboard = accessoryBarOnlyWithKeyboard,
                accessoryOneShotModifiers = accessoryOneShotModifiers,
                currentTerminalCustomKeyGroups = customKeyGroups,
                showCustomActionsFab = showCustomActionsFab,
                onShowCustomActionsFabChanged = settingsRepo::setShowCustomActionsFab,
                builtinShortcuts = builtinShortcuts,
                onBuiltinShortcutsChanged = settingsRepo::setBuiltinShortcuts,
                currentTabMode = tabMode,
                onTabModeChanged = settingsRepo::setTerminalTabMode,
                currentSessionPickerStyle = sessionPickerStyle,
                onSessionPickerStyleChanged = settingsRepo::setSessionPickerStyle,
                themeMode = themeMode,
                lightThemeName = lightThemeName,
                onThemeSelected = settingsRepo::setTheme,
                onThemeModeChanged = settingsRepo::setThemeMode,
                onLightThemeSelected = settingsRepo::setLightTheme,
                onFontSelected = settingsRepo::setFont,
                onAppLockEnabledChanged = settingsRepo::setAppLockEnabled,
                onRequireAuthOnConnectChanged = settingsRepo::setRequireAuthOnConnect,
                onLocalShellEnabledChanged = settingsRepo::setLocalShellEnabled,
                onKeepScreenAwakeChanged = settingsRepo::setKeepScreenAwake,
                onHideStatusBarChanged = settingsRepo::setHideStatusBar,
                onHideScreenContentsChanged = settingsRepo::setHideScreenContents,
                onDisableAutocorrectChanged = settingsRepo::setDisableAutocorrect,
                onRemoteClipboardWriteEnabledChanged = settingsRepo::setRemoteClipboardWriteEnabled,
                onAccessoryLayoutChanged = settingsRepo::setAccessoryLayoutIds,
                onAccessoryBarSingleRowChanged = settingsRepo::setAccessoryBarSingleRow,
                onAccessoryBarOnlyWithKeyboardChanged = settingsRepo::setAccessoryBarOnlyWithKeyboard,
                onAccessoryOneShotModifiersChanged = settingsRepo::setAccessoryOneShotModifiers,
                currentTerminalFontSize = terminalFontSize,
                onTerminalFontSizeChanged = settingsRepo::setTerminalFontSize,
                onTerminalCustomActionsChanged = settingsRepo::setTerminalCustomKeyGroups,
                backupViewModel = backupViewModel,
                keysViewModel = keysViewModel,
                onBack = {
                    val currentRoute = navController.currentBackStackEntry?.destination?.route
                    if (currentRoute == "settings") {
                        navController.popBackStack()
                    }
                },
            )
        }
        composable("servers/add") { backStackEntry ->
            val vm: AddServerViewModel =
                viewModel(factory = AddServerViewModel.factory(application, null))
            ServerFormRoute(vm, backStackEntry, navController)
        }
        composable(
            route = "servers/copy/{id}",
            arguments = listOf(navArgument("id") { type = NavType.LongType }),
        ) { backStackEntry ->
            val id = backStackEntry.arguments?.getLong("id")
            val vm: AddServerViewModel =
                viewModel(factory = AddServerViewModel.factory(application, null, copyFromHostId = id))
            AddServerScreen(vm = vm, onBack = { navController.popBackStack() })
        }
        composable(
            route = "servers/edit/{id}",
            arguments = listOf(navArgument("id") { type = NavType.LongType }),
        ) { backStackEntry ->
            val id = backStackEntry.arguments?.getLong("id")
            val vm: AddServerViewModel =
                viewModel(factory = AddServerViewModel.factory(application, id))
            ServerFormRoute(vm, backStackEntry, navController)
        }
        composable("servers/add-jump") {
            val vm: AddServerViewModel =
                viewModel(factory = AddServerViewModel.factory(application, null))
            AddServerScreen(
                vm = vm,
                onBack = { navController.popBackStack() },
                isJumpServer = true,
                onSaved = { savedId ->
                    navController.previousBackStackEntry
                        ?.savedStateHandle
                        ?.set(NEW_JUMP_HOST_ID, savedId)
                    navController.popBackStack()
                },
            )
        }
        composable("terminal/local") {
            val settingsRepo = SettingsRepository.getInstance(application)
            val localShellEnabled by settingsRepo.localShellEnabled.collectAsStateWithLifecycle()
            if (localShellEnabled) {
                val vm: TerminalViewModel =
                    viewModel(factory = TerminalViewModel.factory(application))
                TerminalScreen(
                    vm = vm,
                    hostId = null,
                    openLocalShell = true,
                    onOpenSettings = { navController.navigate("settings") },
                    onBack = { navController.popBackStack() },
                )
            } else {
                LaunchedEffect(Unit) {
                    val popped = navController.popBackStack("servers", inclusive = false)
                    if (!popped) {
                        navController.navigate("servers") { launchSingleTop = true }
                    }
                }
            }
        }
        composable(
            route = "sessions/{id}",
            arguments = listOf(navArgument("id") { type = NavType.LongType }),
        ) { backStackEntry ->
            val id = backStackEntry.arguments?.getLong("id") ?: return@composable
            val vm: SessionBrowserViewModel = viewModel(factory = SessionBrowserViewModel.factory(application, id))
            SessionBrowserScreen(
                vm = vm,
                onOpen = { target, create ->
                    navController.navigate("terminal/$id?target=${Uri.encode(target)}&create=$create")
                },
                onBack = { navController.popBackStack() },
            )
        }
        composable(
            route = "terminal/{id}?target={target}&create={create}",
            arguments =
                listOf(
                    navArgument("id") { type = NavType.LongType },
                    navArgument("target") { type = NavType.StringType; nullable = true; defaultValue = null },
                    navArgument("create") { type = NavType.BoolType; defaultValue = false },
                ),
        ) { backStackEntry ->
            val id = backStackEntry.arguments?.getLong("id")
            val vm: TerminalViewModel = viewModel(factory = TerminalViewModel.factory(application))
            val openTarget = backStackEntry.arguments?.getString("target")
            val back: () -> Unit = {
                if (navController.currentBackStackEntry?.id == backStackEntry.id) {
                    navController.popBackStack()
                    id?.let(TerminalSessionRepository.getInstance(application)::leaveHost)
                }
            }
            BackHandler(enabled = openTarget != null, onBack = back)
            TerminalScreen(
                vm = vm,
                hostId = id,
                openTarget = openTarget,
                createTarget = backStackEntry.arguments?.getBoolean("create") == true,
                onOpenSettings = { navController.navigate("settings") },
                onBack = back,
            )
        }
    }

    val settingsRepo = SettingsRepository.getInstance(application)
    val appLockEnabled by settingsRepo.appLockEnabled.collectAsStateWithLifecycle()
    if (!appLockEnabled) {
        appUnlocked = false
        unlockPromptRequested = false
        appLockBlockedUntilToggle = false
    }
    LaunchedEffect(appLockEnabled, appUnlocked, unlockPromptRequested, appLockBlockedUntilToggle) {
        if (
            appLockEnabled && !appUnlocked && !unlockPromptRequested && !appLockBlockedUntilToggle
        ) {
            unlockPromptRequested = true
            requireUserVerification(
                context = context,
                title = context.getString(R.string.verification_unlock_title),
                subtitle = context.getString(R.string.verification_unlock_subtitle),
            ) { result ->
                appUnlocked = result == VerificationResult.Success
                if (result != VerificationResult.Success) {
                    appLockBlockedUntilToggle = true
                }
                unlockPromptRequested = false
            }
        }
    }
}

private const val NEW_JUMP_HOST_ID = "newJumpHostId"

@Composable
private fun ServerFormRoute(
    vm: AddServerViewModel,
    backStackEntry: NavBackStackEntry,
    navController: NavHostController,
) {
    val newJumpHostId by
        backStackEntry.savedStateHandle
            .getStateFlow<Long?>(NEW_JUMP_HOST_ID, null)
            .collectAsStateWithLifecycle()
    LaunchedEffect(newJumpHostId) {
        val id = newJumpHostId ?: return@LaunchedEffect
        vm.updateJumpHost(id)
        backStackEntry.savedStateHandle[NEW_JUMP_HOST_ID] = null
    }
    AddServerScreen(
        vm = vm,
        onBack = { navController.popBackStack() },
        onAddJumpServer = { navController.navigate("servers/add-jump") },
    )
}
