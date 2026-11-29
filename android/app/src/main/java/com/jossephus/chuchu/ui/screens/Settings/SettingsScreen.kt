package com.jossephus.chuchu.ui.screens.Settings

import androidx.activity.compose.BackHandler
import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.jossephus.chuchu.R
import com.jossephus.chuchu.ui.components.ChuButton
import com.jossephus.chuchu.ui.components.ChuButtonVariant
import com.jossephus.chuchu.ui.components.ChuSwitch
import com.jossephus.chuchu.ui.components.ChuText
import com.jossephus.chuchu.ui.screens.Keys.KeysContent
import com.jossephus.chuchu.ui.screens.Keys.KeysViewModel
import com.jossephus.chuchu.ui.screens.SessionBrowser.SessionPickerStyle
import com.jossephus.chuchu.ui.screens.Terminal.TerminalTabMode
import com.jossephus.chuchu.ui.terminal.TerminalCustomKeyGroup
import com.jossephus.chuchu.ui.theme.ChuColors
import com.jossephus.chuchu.ui.theme.ChuTypography
import com.jossephus.chuchu.ui.theme.ThemeMode

enum class SettingsCategory(@StringRes val labelRes: Int) {
    General(R.string.settings_category_general),
    Terminal(R.string.settings_category_terminal),
    Keys(R.string.settings_category_keys),
}

@Composable
fun SettingsScreen(
    currentTheme: String,
    currentFont: String,
    appLockEnabled: Boolean,
    requireAuthOnConnect: Boolean,
    installTerminfoOnServers: Boolean,
    localShellEnabled: Boolean,
    keepScreenAwake: Boolean,
    hideStatusBar: Boolean,
    hideScreenContents: Boolean,
    disableAutocorrect: Boolean,
    remoteClipboardWriteEnabled: Boolean,
    currentAccessoryLayoutIds: List<String>,
    accessoryBarSingleRow: Boolean,
    accessoryBarOnlyWithKeyboard: Boolean,
    currentTerminalCustomKeyGroups: List<TerminalCustomKeyGroup>,
    showCustomActionsFab: Boolean,
    onShowCustomActionsFabChanged: (Boolean) -> Unit,
    builtinShortcuts: Map<String, String> = emptyMap(),
    onBuiltinShortcutsChanged: (Map<String, String>) -> Unit = {},
    currentTabMode: TerminalTabMode = TerminalTabMode.Classic,
    onTabModeChanged: (TerminalTabMode) -> Unit = {},
    currentSessionPickerStyle: SessionPickerStyle = SessionPickerStyle.Panel,
    onSessionPickerStyleChanged: (SessionPickerStyle) -> Unit = {},
    themeMode: ThemeMode,
    lightThemeName: String,
    onThemeSelected: (String) -> Unit,
    onThemeModeChanged: (ThemeMode) -> Unit,
    onLightThemeSelected: (String) -> Unit,
    onFontSelected: (String) -> Unit,
    onAppLockEnabledChanged: (Boolean) -> Unit,
    onRequireAuthOnConnectChanged: (Boolean) -> Unit,
    onInstallTerminfoOnServersChanged: (Boolean) -> Unit,
    onLocalShellEnabledChanged: (Boolean) -> Unit,
    onKeepScreenAwakeChanged: (Boolean) -> Unit,
    onHideStatusBarChanged: (Boolean) -> Unit,
    onHideScreenContentsChanged: (Boolean) -> Unit,
    onDisableAutocorrectChanged: (Boolean) -> Unit,
    onRemoteClipboardWriteEnabledChanged: (Boolean) -> Unit,
    onAccessoryLayoutChanged: (List<String>) -> Unit,
    onAccessoryBarSingleRowChanged: (Boolean) -> Unit,
    onAccessoryBarOnlyWithKeyboardChanged: (Boolean) -> Unit,
    currentTerminalFontSize: Float = 14f,
    onTerminalFontSizeChanged: (Float) -> Unit = {},
    onTerminalCustomActionsChanged: (List<TerminalCustomKeyGroup>) -> Unit,
    backupViewModel: SettingsBackupViewModel? = null,
    keysViewModel: KeysViewModel,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = ChuColors.current
    val typography = ChuTypography.current
    var selectedCategory by remember { mutableStateOf(SettingsCategory.General) }
    var showAccessoryEditor by remember { mutableStateOf(false) }
    var showCustomActionEditor by remember { mutableStateOf(false) }
    var showChuchuCommandsEditor by remember { mutableStateOf(false) }
    var showBackupSheet by remember { mutableStateOf(false) }

    BackHandler(enabled = true) {
        when {
            showBackupSheet -> {
                backupViewModel?.dismissSheet()
                showBackupSheet = false
            }
            showCustomActionEditor -> showCustomActionEditor = false
            showChuchuCommandsEditor -> showChuchuCommandsEditor = false
            showAccessoryEditor -> showAccessoryEditor = false
            else -> onBack()
        }
    }

    Box(modifier = modifier.fillMaxSize().background(colors.background)) {
        Column(
            modifier =
                Modifier.fillMaxSize()
                    .windowInsetsPadding(WindowInsets.safeDrawing)
                    .imePadding(),
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        ChuText("$ ", style = typography.headline, color = colors.textMuted)
                        ChuText(stringResource(R.string.settings_title), style = typography.headline)
                    }
                    ChuButton(
                        onClick = onBack,
                        variant = ChuButtonVariant.Ghost,
                        bracketed = true,
                        borderColor = colors.textMuted,
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                    ) {
                        ChuText("x", style = typography.label, color = colors.textMuted)
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    SettingsCategory.entries.forEach { category ->
                        val isSelected = category == selectedCategory
                        ChuButton(
                            onClick = { selectedCategory = category },
                            variant = ChuButtonVariant.Outlined,
                            borderColor = if (isSelected) colors.accent else colors.border,
                            backgroundColor =
                                if (isSelected) colors.accent.copy(alpha = 0.12f) else null,
                            modifier = Modifier.weight(1f),
                        ) {
                            ChuText(
                                stringResource(category.labelRes),
                                style = typography.label,
                                color = if (isSelected) colors.accent else colors.textSecondary,
                            )
                        }
                    }
                }
            }

            // A category is a fresh page: sharing the state would open the next one scrolled to
            // wherever the previous one was left.
            val contentState = key(selectedCategory) { rememberLazyListState() }
            LazyColumn(
                modifier = Modifier.weight(1f).padding(horizontal = 16.dp),
                state = contentState,
                contentPadding = PaddingValues(bottom = 16.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                item {
                    when (selectedCategory) {
                        SettingsCategory.General ->
                            GeneralSettings(
                                currentTheme = currentTheme,
                                currentFont = currentFont,
                                onThemeSelected = onThemeSelected,
                                onThemeModeChanged = onThemeModeChanged,
                                themeMode = themeMode,
                                lightThemeName = lightThemeName,
                                onLightThemeSelected = onLightThemeSelected,
                                onFontSelected = onFontSelected,
                                appLockEnabled = appLockEnabled,
                                requireAuthOnConnect = requireAuthOnConnect,
                                onAppLockEnabledChanged = onAppLockEnabledChanged,
                                onRequireAuthOnConnectChanged = onRequireAuthOnConnectChanged,
                                onOpenBackup = { showBackupSheet = true },
                                installTerminfoOnServers = installTerminfoOnServers,
                                onInstallTerminfoOnServersChanged = onInstallTerminfoOnServersChanged,
                            )
                        SettingsCategory.Terminal ->
                            TerminalSettings(
                                currentAccessoryLayoutIds = currentAccessoryLayoutIds,
                                onEditAccessoryLayout = { showAccessoryEditor = true },
                                accessoryBarSingleRow = accessoryBarSingleRow,
                                onAccessoryBarSingleRowChanged = onAccessoryBarSingleRowChanged,
                                accessoryBarOnlyWithKeyboard = accessoryBarOnlyWithKeyboard,
                                onAccessoryBarOnlyWithKeyboardChanged = onAccessoryBarOnlyWithKeyboardChanged,
                                currentTerminalFontSize = currentTerminalFontSize,
                                onTerminalFontSizeChanged = onTerminalFontSizeChanged,
                                currentTerminalCustomKeyGroups = currentTerminalCustomKeyGroups,
                                onEditCustomActions = { showCustomActionEditor = true },
                                showCustomActionsFab = showCustomActionsFab,
                                onShowCustomActionsFabChanged = onShowCustomActionsFabChanged,
                                builtinShortcuts = builtinShortcuts,
                                onEditChuchuCommands = { showChuchuCommandsEditor = true },
                                currentTabMode = currentTabMode,
                                onTabModeChanged = onTabModeChanged,
                                currentSessionPickerStyle = currentSessionPickerStyle,
                                onSessionPickerStyleChanged = onSessionPickerStyleChanged,
                                localShellEnabled = localShellEnabled,
                                onLocalShellEnabledChanged = onLocalShellEnabledChanged,
                                keepScreenAwake = keepScreenAwake,
                                onKeepScreenAwakeChanged = onKeepScreenAwakeChanged,
                                hideStatusBar = hideStatusBar,
                                onHideStatusBarChanged = onHideStatusBarChanged,
                                hideScreenContents = hideScreenContents,
                                onHideScreenContentsChanged = onHideScreenContentsChanged,
                                disableAutocorrect = disableAutocorrect,
                                onDisableAutocorrectChanged = onDisableAutocorrectChanged,
                                remoteClipboardWriteEnabled = remoteClipboardWriteEnabled,
                                onRemoteClipboardWriteEnabledChanged = onRemoteClipboardWriteEnabledChanged,
                            )
                        SettingsCategory.Keys -> KeysContent(vm = keysViewModel)
                    }
                }
            }
        }

        AccessoryLayoutEditorSheet(
            visible = showAccessoryEditor,
            selectedIds = currentAccessoryLayoutIds,
            onSave = {
                onAccessoryLayoutChanged(it)
                showAccessoryEditor = false
            },
            onDismiss = { showAccessoryEditor = false },
        )

        TerminalCustomActionsEditorSheet(
            visible = showCustomActionEditor,
            initialGroups = currentTerminalCustomKeyGroups,
            onSave = onTerminalCustomActionsChanged,
            onDismiss = { showCustomActionEditor = false },
        )

        ChuchuCommandsEditorSheet(
            visible = showChuchuCommandsEditor,
            builtinShortcuts = builtinShortcuts,
            onSave = {
                onBuiltinShortcutsChanged(it)
                showChuchuCommandsEditor = false
            },
            onDismiss = { showChuchuCommandsEditor = false },
        )

        if (backupViewModel != null) {
            SshBackupSheet(
                visible = showBackupSheet,
                viewModel = backupViewModel,
                onDismiss = { showBackupSheet = false },
            )
        }
    }
}

@Composable
private fun GeneralSettings(
    currentTheme: String,
    currentFont: String,
    onThemeSelected: (String) -> Unit,
    onThemeModeChanged: (ThemeMode) -> Unit,
    themeMode: ThemeMode,
    lightThemeName: String,
    onLightThemeSelected: (String) -> Unit,
    onFontSelected: (String) -> Unit,
    appLockEnabled: Boolean,
    requireAuthOnConnect: Boolean,
    onAppLockEnabledChanged: (Boolean) -> Unit,
    onRequireAuthOnConnectChanged: (Boolean) -> Unit,
    onOpenBackup: () -> Unit = {},
    installTerminfoOnServers: Boolean = true,
    onInstallTerminfoOnServersChanged: (Boolean) -> Unit = {},
) {
    val typography = ChuTypography.current
    val colors = ChuColors.current
    ThemeSelectorSection(
        darkThemeName = currentTheme,
        onDarkThemeSelected = onThemeSelected,
        lightThemeName = lightThemeName,
        onLightThemeSelected = onLightThemeSelected,
        themeMode = themeMode,
        onThemeModeChanged = onThemeModeChanged,
    )
    Spacer(modifier = Modifier.height(16.dp))
    FontSelectorSection(currentFont = currentFont, onFontSelected = onFontSelected)
    Spacer(modifier = Modifier.height(16.dp))
    Row(verticalAlignment = Alignment.CenterVertically) {
        ChuText("── ", style = typography.labelSmall, color = colors.textMuted)
        ChuText(
            stringResource(R.string.settings_security_header),
            style = typography.labelSmall,
            color = colors.textMuted,
        )
        ChuText(" ", style = typography.labelSmall, color = colors.textMuted)
        Box(modifier = Modifier.height(1.dp).background(colors.textMuted).fillMaxWidth())
    }
    Spacer(modifier = Modifier.height(12.dp))
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ChuText(stringResource(R.string.settings_lock_app_on_open), style = typography.label)
        ChuSwitch(checked = appLockEnabled, onCheckedChange = onAppLockEnabledChanged)
    }
    Spacer(modifier = Modifier.height(20.dp))
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ChuText(
            stringResource(R.string.settings_verify_before_connect),
            style = typography.label,
        )
        ChuSwitch(checked = requireAuthOnConnect, onCheckedChange = onRequireAuthOnConnectChanged)
    }
    Spacer(modifier = Modifier.height(4.dp))
    ChuText(
        stringResource(R.string.settings_verify_before_connect_hint),
        style = typography.bodySmall,
        color = colors.textMuted,
    )
    Spacer(modifier = Modifier.height(16.dp))
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ChuText(stringResource(R.string.settings_backup_title), style = typography.label)
        ChuButton(
            onClick = onOpenBackup,
            variant = ChuButtonVariant.Outlined,
            bracketed = true,
            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
        ) {
            ChuText(stringResource(R.string.action_manage), style = typography.label)
        }
    }
    Spacer(modifier = Modifier.height(4.dp))
    ChuText(
        stringResource(R.string.settings_backup_hint),
        style = typography.bodySmall,
        color = colors.textMuted,
    )
    Spacer(modifier = Modifier.height(16.dp))
    Row(verticalAlignment = Alignment.CenterVertically) {
        ChuText("── ", style = typography.labelSmall, color = colors.textMuted)
        ChuText(
            stringResource(R.string.settings_servers_header),
            style = typography.labelSmall,
            color = colors.textMuted,
        )
        ChuText(" ", style = typography.labelSmall, color = colors.textMuted)
        Box(modifier = Modifier.height(1.dp).background(colors.textMuted).fillMaxWidth())
    }
    Spacer(modifier = Modifier.height(12.dp))
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ChuText(stringResource(R.string.settings_install_terminfo), style = typography.label)
        ChuSwitch(checked = installTerminfoOnServers, onCheckedChange = onInstallTerminfoOnServersChanged)
    }
    Spacer(modifier = Modifier.height(4.dp))
    ChuText(
        stringResource(R.string.settings_install_terminfo_hint),
        style = typography.bodySmall,
        color = colors.textMuted,
    )
}
