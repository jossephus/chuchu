package com.jossephus.chuchu.ui.screens.Settings

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import com.jossephus.chuchu.R
import com.jossephus.chuchu.ui.screens.SessionBrowser.SessionPickerStyle
import com.jossephus.chuchu.ui.screens.Terminal.TerminalTabMode
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties
import com.jossephus.chuchu.data.repository.SettingsRepository
import com.jossephus.chuchu.ui.components.ChuButton
import com.jossephus.chuchu.ui.components.ChuButtonVariant
import com.jossephus.chuchu.ui.components.ChuCard
import com.jossephus.chuchu.ui.components.ChuSegmentedControl
import com.jossephus.chuchu.ui.components.ChuText
import com.jossephus.chuchu.ui.components.ChuSwitch
import com.jossephus.chuchu.ui.components.ChuTextField
import com.jossephus.chuchu.ui.terminal.AccessoryKeyItem
import com.jossephus.chuchu.ui.terminal.BuiltinCommand
import com.jossephus.chuchu.ui.terminal.BuiltinShortcutStore
import com.jossephus.chuchu.ui.terminal.KeyboardAccessoryBar
import com.jossephus.chuchu.ui.terminal.ModifierState
import com.jossephus.chuchu.ui.terminal.ResolvedAccessoryEntry
import com.jossephus.chuchu.ui.terminal.TerminalAccessoryLayoutStore
import com.jossephus.chuchu.ui.terminal.TerminalCustomKeyGroup
import com.jossephus.chuchu.ui.theme.ChuColors
import com.jossephus.chuchu.ui.theme.ChuTypography
import kotlin.math.roundToInt

@Composable
internal fun TerminalSettings(
    currentAccessoryLayoutIds: List<String>,
    onEditAccessoryLayout: () -> Unit,
    accessoryBarSingleRow: Boolean,
    onAccessoryBarSingleRowChanged: (Boolean) -> Unit,
    accessoryBarOnlyWithKeyboard: Boolean = false,
    onAccessoryBarOnlyWithKeyboardChanged: (Boolean) -> Unit = {},
    accessoryOneShotModifiers: Boolean = false,
    onAccessoryOneShotModifiersChanged: (Boolean) -> Unit = {},
    currentTerminalFontSize: Float = 14f,
    onTerminalFontSizeChanged: (Float) -> Unit = {},
    currentTerminalCustomKeyGroups: List<TerminalCustomKeyGroup>,
    onEditCustomActions: () -> Unit,
    showCustomActionsFab: Boolean,
    onShowCustomActionsFabChanged: (Boolean) -> Unit,
    builtinShortcuts: Map<String, String> = emptyMap(),
    onEditChuchuCommands: () -> Unit = {},
    currentTabMode: TerminalTabMode = TerminalTabMode.Classic,
    onTabModeChanged: (TerminalTabMode) -> Unit = {},
    currentSessionPickerStyle: SessionPickerStyle = SessionPickerStyle.Panel,
    onSessionPickerStyleChanged: (SessionPickerStyle) -> Unit = {},
    localShellEnabled: Boolean = false,
    onLocalShellEnabledChanged: (Boolean) -> Unit = {},
    keepScreenAwake: Boolean = false,
    onKeepScreenAwakeChanged: (Boolean) -> Unit = {},
    hideStatusBar: Boolean = false,
    onHideStatusBarChanged: (Boolean) -> Unit = {},
    hideScreenContents: Boolean = false,
    onHideScreenContentsChanged: (Boolean) -> Unit = {},
    disableAutocorrect: Boolean = false,
    onDisableAutocorrectChanged: (Boolean) -> Unit = {},
    remoteClipboardWriteEnabled: Boolean = false,
    onRemoteClipboardWriteEnabledChanged: (Boolean) -> Unit = {},
) {
    val colors = ChuColors.current
    val typography = ChuTypography.current
    var tabModeExpanded by remember { mutableStateOf(false) }
    var tabModeAnchorBounds by remember { mutableStateOf<Rect?>(null) }
    var tabModeContainerBounds by remember { mutableStateOf<Rect?>(null) }
    val selectedEntries = remember(currentAccessoryLayoutIds) {
        TerminalAccessoryLayoutStore.resolveSelectedLayout(currentAccessoryLayoutIds)
    }
    val density = LocalDensity.current

    Row(verticalAlignment = Alignment.CenterVertically) {
        ChuText("── ", style = typography.labelSmall, color = colors.textMuted)
        ChuText(stringResource(R.string.settings_terminal_header), style = typography.labelSmall, color = colors.textMuted)
        ChuText(" ", style = typography.labelSmall, color = colors.textMuted)
        Box(modifier = Modifier.height(1.dp).background(colors.textMuted).fillMaxWidth())
    }
    Spacer(modifier = Modifier.height(12.dp))

    Column(
        verticalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier.onGloballyPositioned { coordinates ->
            tabModeContainerBounds = coordinates.boundsInWindow()
        },
    ) {
        // Font size selector
        ChuCard(modifier = Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier.padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    ChuText(stringResource(R.string.settings_font_size), style = typography.label)
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        ChuButton(
                            onClick = {
                                onTerminalFontSizeChanged(
                                    (currentTerminalFontSize.roundToInt() - 1)
                                        .coerceAtLeast(SettingsRepository.MIN_TERMINAL_FONT_SIZE.toInt())
                                        .toFloat(),
                                )
                            },
                            variant = ChuButtonVariant.Outlined,
                            bracketed = true,
                            enabled = currentTerminalFontSize.roundToInt() > SettingsRepository.MIN_TERMINAL_FONT_SIZE.toInt(),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                        ) {
                            ChuText("-", style = typography.label)
                        }
                        ChuTextField(
                            value = "${currentTerminalFontSize.toInt()}",
                            onValueChange = { value ->
                                val digits = value.filter { it.isDigit() }
                                if (digits.isNotEmpty()) {
                                val parsed = digits.toIntOrNull() ?: SettingsRepository.MIN_TERMINAL_FONT_SIZE.toInt()
                                onTerminalFontSizeChanged(
                                    parsed.coerceIn(
                                        SettingsRepository.MIN_TERMINAL_FONT_SIZE.toInt(),
                                        SettingsRepository.MAX_TERMINAL_FONT_SIZE.toInt(),
                                    ).toFloat(),
                                )
                                }
                            },
                            label = "",
                            showLabel = false,
                            singleLine = true,
                            modifier = Modifier.width(64.dp),
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            autoFocus = false,
                            textAlign = TextAlign.Center,
                        )
                        ChuButton(
                            onClick = {
                                onTerminalFontSizeChanged(
                                    (currentTerminalFontSize.roundToInt() + 1)
                                        .coerceAtMost(SettingsRepository.MAX_TERMINAL_FONT_SIZE.toInt())
                                        .toFloat(),
                                )
                            },
                            variant = ChuButtonVariant.Outlined,
                            bracketed = true,
                            enabled = currentTerminalFontSize.roundToInt() < SettingsRepository.MAX_TERMINAL_FONT_SIZE.toInt(),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                        ) {
                            ChuText("+", style = typography.label)
                        }
                    }
                }
            }
        }

        // Tab interface selector
        ChuCard(modifier = Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier.padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    ChuText(stringResource(R.string.settings_tab_interface), style = typography.label)
                    Box(contentAlignment = Alignment.TopEnd) {
                        ChuButton(
                            onClick = { tabModeExpanded = !tabModeExpanded },
                            variant = ChuButtonVariant.Outlined,
                            bracketed = true,
                            modifier = Modifier.onGloballyPositioned { coordinates ->
                                tabModeAnchorBounds = coordinates.boundsInWindow()
                            },
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                        ) {
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                ChuText(
                                    tabModeLabel(currentTabMode),
                                    style = typography.label,
                                    color = colors.textPrimary,
                                )
                                ChuText(
                                    if (tabModeExpanded) "▲" else "▼",
                                    style = typography.labelSmall,
                                    color = colors.textMuted,
                                )
                            }
                        }
                    }
                }
            }
        }

        ChuCard(modifier = Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier.padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                ChuText(stringResource(R.string.settings_session_picker), style = typography.label)
                ChuText(
                    stringResource(R.string.settings_session_picker_hint),
                    style = typography.bodySmall,
                    color = colors.textMuted,
                )
                ChuSegmentedControl(
                    options = SessionPickerStyle.entries,
                    labels =
                        mapOf(
                            SessionPickerStyle.Panel to stringResource(R.string.settings_session_picker_panel),
                            SessionPickerStyle.Browser to stringResource(R.string.settings_session_picker_browser),
                        ),
                    selected = currentSessionPickerStyle,
                    onSelect = onSessionPickerStyleChanged,
                )
            }
        }

        if (tabModeExpanded) {
            val anchorBounds = tabModeAnchorBounds
            val containerBounds = tabModeContainerBounds
            if (anchorBounds != null && containerBounds != null) {
                Popup(
                    alignment = Alignment.TopStart,
                    offset = with(density) {
                        IntOffset(
                            x = (anchorBounds.left - containerBounds.left).roundToInt(),
                            y = (anchorBounds.bottom - containerBounds.top).roundToInt() + 2.dp.roundToPx(),
                        )
                    },
                    onDismissRequest = { tabModeExpanded = false },
                    properties = PopupProperties(focusable = true),
                ) {
                    Column(
                        modifier = Modifier
                            .widthIn(min = with(density) { anchorBounds.width.toDp() })
                            .clip(RoundedCornerShape(16.dp))
                            .background(colors.surface)
                            .border(1.dp, colors.border.copy(alpha = 0.7f), RoundedCornerShape(16.dp))
                            .padding(vertical = 6.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        TerminalTabMode.entries.forEach { mode ->
                            val isSelected = mode == currentTabMode
                            Row(
                                modifier = Modifier
                                    .clickable {
                                        onTabModeChanged(mode)
                                        tabModeExpanded = false
                                    }
                                    .padding(horizontal = 14.dp, vertical = 10.dp),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                ChuText(
                                    if (isSelected) "✓" else " ",
                                    style = typography.label,
                                    color = if (isSelected) colors.textPrimary else colors.textMuted,
                                )
                                ChuText(
                                    tabModeLabel(mode),
                                    style = typography.label,
                                    color = colors.textPrimary,
                                )
                            }
                        }
                    }
                }
            }
        }

        ChuCard(modifier = Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier.padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        ChuText(stringResource(R.string.settings_accessory_keys), style = typography.label)
                        ChuText(
                            if (selectedEntries.isEmpty()) {
                                stringResource(R.string.settings_no_keys_enabled)
                            } else {
                                pluralStringResource(
                                    R.plurals.settings_keys_enabled,
                                    selectedEntries.size,
                                    selectedEntries.size,
                                )
                            },
                            style = typography.body,
                            color = colors.textMuted,
                        )
                    }

                    ChuButton(
                        onClick = onEditAccessoryLayout,
                        variant = ChuButtonVariant.Outlined,
                        bracketed = true,
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                    ) {
                        ChuText(stringResource(R.string.action_customize), style = typography.label)
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        ChuText(stringResource(R.string.settings_single_row_bar), style = typography.label)
                        ChuText(
                            stringResource(R.string.settings_single_row_bar_hint),
                            style = typography.bodySmall,
                            color = colors.textMuted,
                        )
                    }
                    ChuSwitch(
                        checked = accessoryBarSingleRow,
                        onCheckedChange = onAccessoryBarSingleRowChanged,
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        ChuText(stringResource(R.string.settings_bar_only_with_keyboard), style = typography.label)
                        ChuText(
                            stringResource(R.string.settings_bar_only_with_keyboard_hint),
                            style = typography.bodySmall,
                            color = colors.textMuted,
                        )
                    }
                    ChuSwitch(
                        checked = accessoryBarOnlyWithKeyboard,
                        onCheckedChange = onAccessoryBarOnlyWithKeyboardChanged,
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        ChuText(stringResource(R.string.settings_one_shot_modifiers), style = typography.label)
                        ChuText(
                            stringResource(R.string.settings_one_shot_modifiers_hint),
                            style = typography.bodySmall,
                            color = colors.textMuted,
                        )
                    }
                    ChuSwitch(
                        checked = accessoryOneShotModifiers,
                        onCheckedChange = onAccessoryOneShotModifiersChanged,
                    )
                }

                if (selectedEntries.isEmpty()) {
                    ChuText(
                        stringResource(R.string.settings_choose_keys_hint),
                        style = typography.body,
                        color = colors.textSecondary,
                    )
                } else {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(colors.surfaceVariant),
                    ) {
                        KeyboardAccessoryBar(
                            entries = selectedEntries,
                            modifierState = ModifierState(),
                            onAction = {},
                            useSingleRow = accessoryBarSingleRow,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
            }
        }

        ChuCard(modifier = Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier.padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        ChuText(stringResource(R.string.settings_custom_actions), style = typography.label)
                        val actionCount = currentTerminalCustomKeyGroups.sumOf { it.actions.size }
                        ChuText(
                            if (actionCount == 0) {
                                stringResource(R.string.settings_no_custom_actions)
                            } else {
                                pluralStringResource(
                                    R.plurals.settings_actions_count,
                                    actionCount,
                                    actionCount,
                                )
                            },
                            style = typography.body,
                            color = colors.textMuted,
                        )
                    }

                    ChuButton(
                        onClick = onEditCustomActions,
                        variant = ChuButtonVariant.Outlined,
                        bracketed = true,
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                    ) {
                        ChuText(stringResource(R.string.action_customize), style = typography.label)
                    }
                }

                ChuText(
                    stringResource(R.string.settings_create_quick_keys),
                    style = typography.body,
                    color = colors.textSecondary,
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        ChuText(stringResource(R.string.settings_show_actions_button), style = typography.label)
                        ChuText(
                            stringResource(R.string.settings_show_actions_button_hint),
                            style = typography.bodySmall,
                            color = colors.textMuted,
                        )
                    }
                    ChuSwitch(
                        checked = showCustomActionsFab,
                        onCheckedChange = onShowCustomActionsFabChanged,
                    )
                }
            }
        }

        ChuCard(modifier = Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier.padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        ChuText(stringResource(R.string.settings_chuchu_commands), style = typography.label)
                        val boundCount = builtinShortcuts.count { it.value.isNotEmpty() }
                        ChuText(
                            if (boundCount == 0) {
                                stringResource(R.string.settings_no_shortcuts)
                            } else {
                                pluralStringResource(
                                    R.plurals.settings_shortcuts_count,
                                    boundCount,
                                    boundCount,
                                )
                            },
                            style = typography.body,
                            color = colors.textMuted,
                        )
                    }

                    ChuButton(
                        onClick = onEditChuchuCommands,
                        variant = ChuButtonVariant.Outlined,
                        bracketed = true,
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                    ) {
                        ChuText(stringResource(R.string.action_customize), style = typography.label)
                    }
                }

                ChuText(
                    stringResource(R.string.settings_assign_shortcuts_hint),
                    style = typography.body,
                    color = colors.textSecondary,
                )
            }
        }

        ChuCard(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = 48.dp)
                    .padding(12.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    ChuText(stringResource(R.string.settings_enable_local_shell), style = typography.label)
                    ChuText(
                        stringResource(R.string.settings_enable_local_shell_hint),
                        style = typography.bodySmall,
                        color = colors.textMuted,
                    )
                }
                ChuSwitch(
                    checked = localShellEnabled,
                    onCheckedChange = onLocalShellEnabledChanged,
                )
            }
        }

        ChuCard(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = 48.dp)
                    .padding(12.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    ChuText(stringResource(R.string.settings_allow_remote_clipboard), style = typography.label)
                    ChuText(
                        stringResource(R.string.settings_allow_remote_clipboard_hint),
                        style = typography.bodySmall,
                        color = colors.textMuted,
                    )
                }
                ChuSwitch(
                    checked = remoteClipboardWriteEnabled,
                    onCheckedChange = onRemoteClipboardWriteEnabledChanged,
                )
            }
        }

        ChuCard(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = 48.dp)
                    .padding(12.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    ChuText(stringResource(R.string.settings_keep_screen_awake), style = typography.label)
                    ChuText(
                        stringResource(R.string.settings_keep_screen_awake_hint),
                        style = typography.bodySmall,
                        color = colors.textMuted,
                    )
                }
                ChuSwitch(
                    checked = keepScreenAwake,
                    onCheckedChange = onKeepScreenAwakeChanged,
                )
            }
        }

        ChuCard(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = 48.dp)
                    .padding(12.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    ChuText(stringResource(R.string.settings_hide_status_bar), style = typography.label)
                    ChuText(
                        stringResource(R.string.settings_hide_status_bar_hint),
                        style = typography.bodySmall,
                        color = colors.textMuted,
                    )
                }
                ChuSwitch(
                    checked = hideStatusBar,
                    onCheckedChange = onHideStatusBarChanged,
                )
            }
        }

        ChuCard(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = 48.dp)
                    .padding(12.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    ChuText(stringResource(R.string.settings_hide_screen_contents), style = typography.label)
                    ChuText(
                        stringResource(R.string.settings_hide_screen_contents_hint),
                        style = typography.bodySmall,
                        color = colors.textMuted,
                    )
                }
                ChuSwitch(
                    checked = hideScreenContents,
                    onCheckedChange = onHideScreenContentsChanged,
                )
            }
        }

        DisableAutocorrectSetting(
            checked = disableAutocorrect,
            onCheckedChange = onDisableAutocorrectChanged,
        )
    }
}

@Composable
private fun DisableAutocorrectSetting(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    val colors = ChuColors.current
    val typography = ChuTypography.current

    ChuCard(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = 48.dp)
                    .padding(12.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                ChuText(stringResource(R.string.settings_disable_autocorrect), style = typography.label)
                ChuText(
                    stringResource(R.string.settings_disable_autocorrect_hint),
                    style = typography.bodySmall,
                    color = colors.textMuted,
                )
            }
            ChuSwitch(
                checked = checked,
                onCheckedChange = onCheckedChange,
            )
        }
    }
}

@Composable
internal fun ChuchuCommandsEditorSheet(
    visible: Boolean,
    builtinShortcuts: Map<String, String>,
    onSave: (Map<String, String>) -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = ChuColors.current
    val typography = ChuTypography.current
    var draft by remember(builtinShortcuts, visible) { mutableStateOf(builtinShortcuts) }

    fun setKey(command: BuiltinCommand, updated: String) {
        // Lowercase to match runtime key matching, so the conflict check below catches
        // case-variant duplicates.
        val key = updated.takeLast(1).lowercase()
        val newShortcuts = draft.toMutableMap()
        if (key.isNotEmpty()) {
            // Keep each key bound to a single command: clear any other command
            // currently using this key.
            newShortcuts.entries
                .filter { it.value == key && it.key != command.id }
                .forEach { newShortcuts[it.key] = "" }
        }
        newShortcuts[command.id] = key
        draft = newShortcuts
    }

    Box(modifier = Modifier.fillMaxSize()) {
        AnimatedVisibility(
            visible = visible,
            enter = fadeIn(),
            exit = fadeOut(),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(colors.background.copy(alpha = 0.72f))
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = onDismiss,
                    ),
            )
        }

        AnimatedVisibility(
            visible = visible,
            enter = slideInVertically { it },
            exit = slideOutVertically { it },
            modifier = Modifier.align(Alignment.BottomCenter),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(colors.surfaceVariant)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = {},
                    )
                    .windowInsetsPadding(WindowInsets.safeDrawing)
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.Top,
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        ChuText(stringResource(R.string.settings_chuchu_commands), style = typography.headline)
                        ChuText(
                            stringResource(R.string.settings_commands_editor_hint),
                            style = typography.body,
                            color = colors.textSecondary,
                        )
                    }

                    ChuButton(
                        onClick = onDismiss,
                        variant = ChuButtonVariant.Ghost,
                        bracketed = true,
                        borderColor = colors.textMuted,
                        contentPadding = PaddingValues(6.dp),
                    ) {
                        ChuText("x", style = typography.label, color = colors.textMuted)
                    }
                }

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    BuiltinCommand.entries.forEach { command ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                ChuText(stringResource(command.labelRes), style = typography.label)
                                ChuText(
                                    stringResource(command.descriptionRes),
                                    style = typography.bodySmall,
                                    color = colors.textMuted,
                                )
                            }
                            ChuTextField(
                                value = draft[command.id] ?: "",
                                onValueChange = { setKey(command, it) },
                                label = stringResource(command.labelRes),
                                showLabel = false,
                                placeholder = stringResource(R.string.settings_commands_key_placeholder),
                                singleLine = true,
                                autoFocus = false,
                                modifier = Modifier.width(64.dp),
                            )
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    ChuButton(
                        onClick = { draft = BuiltinShortcutStore.defaults },
                        variant = ChuButtonVariant.Outlined,
                        bracketed = true,
                        modifier = Modifier.weight(1f),
                    ) {
                        ChuText(stringResource(R.string.action_reset), style = typography.label)
                    }

                    ChuButton(
                        onClick = { onSave(draft) },
                        bracketed = true,
                        modifier = Modifier.weight(1f),
                    ) {
                        ChuText(stringResource(R.string.action_save), style = typography.label, color = colors.onAccent)
                    }
                }
            }
        }
    }
}

@Composable
private fun tabModeLabel(mode: TerminalTabMode): String = when (mode) {
    TerminalTabMode.Classic -> stringResource(R.string.settings_tab_mode_palette)
    TerminalTabMode.Strip -> stringResource(R.string.settings_tab_mode_strip)
}



@Composable
internal fun AccessoryLayoutEditorSheet(
    visible: Boolean,
    selectedIds: List<String>,
    onSave: (List<String>) -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = ChuColors.current
    val typography = ChuTypography.current
    val density = LocalDensity.current
    val reorderStepPx = with(density) { 40.dp.toPx() }
    val allEntries = remember { TerminalAccessoryLayoutStore.allCatalogEntries() }
    var draftSelectedIds by remember(selectedIds, visible) {
        mutableStateOf(TerminalAccessoryLayoutStore.normalizeIds(selectedIds))
    }
    var customEntryIds by remember(selectedIds, visible) {
        mutableStateOf(
            TerminalAccessoryLayoutStore.normalizeIds(selectedIds)
                .filter { id -> allEntries.none { it.id == id } },
        )
    }
    var customCharacter by remember(selectedIds, visible) { mutableStateOf("") }
    val customItem = TerminalAccessoryLayoutStore.customCharacterItem(customCharacter)
    val customAlreadySelected = customItem != null && customItem.id in draftSelectedIds
    val chooserEntries = remember(allEntries, customEntryIds) {
        allEntries + TerminalAccessoryLayoutStore.resolveSelectedLayout(customEntryIds)
    }
    var previewDraggingId by remember { mutableStateOf<String?>(null) }
    var previewDragRemainderPx by remember { mutableFloatStateOf(0f) }
    var previewDragOffsetPx by remember { mutableFloatStateOf(0f) }

    val selectedEntries = remember(draftSelectedIds) {
        TerminalAccessoryLayoutStore.resolveSelectedLayout(draftSelectedIds)
    }

    fun toggleEntry(entry: ResolvedAccessoryEntry) {
        draftSelectedIds = if (entry.id in draftSelectedIds) {
            draftSelectedIds.filterNot { it == entry.id }
        } else {
            draftSelectedIds + entry.id
        }
    }

    fun moveSelectedItem(itemId: String, direction: Int): Boolean {
        val index = draftSelectedIds.indexOf(itemId)
        if (index < 0) return false
        val target = (index + direction).coerceIn(0, draftSelectedIds.lastIndex)
        if (target == index) return false
        val updated = draftSelectedIds.toMutableList()
        updated.removeAt(index)
        updated.add(target, itemId)
        draftSelectedIds = updated
        return true
    }

    Box(modifier = Modifier.fillMaxSize()) {
        AnimatedVisibility(
            visible = visible,
            enter = fadeIn(),
            exit = fadeOut(),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(colors.background.copy(alpha = 0.72f))
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = onDismiss,
                    ),
            )
        }

        AnimatedVisibility(
            visible = visible,
            enter = slideInVertically { it },
            exit = slideOutVertically { it },
            modifier = Modifier.align(Alignment.BottomCenter),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .fillMaxHeight(0.82f)
                    .background(colors.surfaceVariant)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = {},
                    )
                    .windowInsetsPadding(WindowInsets.safeDrawing)
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.Top,
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        ChuText(stringResource(R.string.settings_accessory_keys), style = typography.headline)
                        ChuText(
                            stringResource(R.string.settings_choose_keys_hint_short),
                            style = typography.body,
                            color = colors.textSecondary,
                        )
                    }

                    ChuButton(
                        onClick = onDismiss,
                        variant = ChuButtonVariant.Ghost,
                        bracketed = true,
                        borderColor = colors.textMuted,
                        contentPadding = PaddingValues(6.dp),
                    ) {
                        ChuText("x", style = typography.label, color = colors.textMuted)
                    }
                }

                ChuCard(modifier = Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            ChuText(stringResource(R.string.settings_accessory_preview), style = typography.label)
                            ChuText(
                                if (selectedEntries.isEmpty()) "0" else selectedEntries.size.toString(),
                                style = typography.labelSmall,
                                color = colors.textMuted,
                            )
                        }

                        if (selectedEntries.isEmpty()) {
                            ChuText(
                                stringResource(R.string.settings_no_accessory_keys_selected),
                                style = typography.body,
                                color = colors.textMuted,
                            )
                        } else {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            selectedEntries.forEach { item ->
                                key(item.id) {
                                    val isDragging = previewDraggingId == item.id
                                    PreviewKeyChip(
                                        entry = item,
                                        dragging = isDragging,
                                        modifier = Modifier.pointerInput(item.id) {
                                            detectDragGesturesAfterLongPress(
                                                onDragStart = {
                                                    previewDraggingId = item.id
                                                    previewDragRemainderPx = 0f
                                                    previewDragOffsetPx = 0f
                                                },
                                                onDragEnd = {
                                                    previewDraggingId = null
                                                    previewDragRemainderPx = 0f
                                                    previewDragOffsetPx = 0f
                                                },
                                                onDragCancel = {
                                                    previewDraggingId = null
                                                    previewDragRemainderPx = 0f
                                                    previewDragOffsetPx = 0f
                                                },
                                                onDrag = { change, dragAmount ->
                                                    change.consume()
                                                    previewDragRemainderPx += dragAmount.x
                                                    previewDragOffsetPx += dragAmount.x
                                                    if (previewDragRemainderPx >= reorderStepPx) {
                                                        val stepCount = (previewDragRemainderPx / reorderStepPx).toInt()
                                                        repeat(stepCount) {
                                                            if (!moveSelectedItem(item.id, 1)) return@repeat
                                                            previewDragRemainderPx -= reorderStepPx
                                                            previewDragOffsetPx -= reorderStepPx
                                                        }
                                                    } else if (previewDragRemainderPx <= -reorderStepPx) {
                                                        val stepCount = (-previewDragRemainderPx / reorderStepPx).toInt()
                                                        repeat(stepCount) {
                                                            if (!moveSelectedItem(item.id, -1)) return@repeat
                                                            previewDragRemainderPx += reorderStepPx
                                                            previewDragOffsetPx += reorderStepPx
                                                        }
                                                    }
                                                },
                                            )
                                        },
                                        dragOffsetPx = if (isDragging) previewDragOffsetPx else 0f,
                                    )
                                }
                            }
                        }

                        ChuText(
                            stringResource(R.string.settings_accessory_drag_hint),
                            style = typography.body,
                            color = colors.textMuted,
                        )
                    }
                }
                }

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    ChuTextField(
                        value = customCharacter,
                        onValueChange = { customCharacter = it },
                        label = stringResource(R.string.settings_accessory_custom_character),
                        placeholder = stringResource(R.string.settings_accessory_custom_character_placeholder),
                        singleLine = true,
                        autoFocus = false,
                        keyboardOptions = KeyboardOptions(
                            capitalization = KeyboardCapitalization.None,
                            autoCorrectEnabled = false,
                            keyboardType = KeyboardType.Text,
                        ),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    ChuText(
                        stringResource(
                            when {
                                customCharacter.isNotEmpty() && customItem == null ->
                                    R.string.settings_accessory_custom_character_error
                                customAlreadySelected ->
                                    R.string.settings_accessory_custom_character_duplicate
                                else -> R.string.settings_accessory_custom_character_hint
                            },
                        ),
                        style = typography.bodySmall,
                        color = colors.textMuted,
                    )
                    ChuButton(
                        onClick = {
                            customItem?.let { item ->
                                if (item.id !in draftSelectedIds) {
                                    draftSelectedIds = draftSelectedIds + item.id
                                    if (allEntries.none { it.id == item.id } && item.id !in customEntryIds) {
                                        customEntryIds = customEntryIds + item.id
                                    }
                                    customCharacter = ""
                                }
                            }
                        },
                        enabled = customItem != null && !customAlreadySelected,
                        bracketed = true,
                    ) {
                        ChuText(
                            stringResource(R.string.settings_accessory_custom_character_add),
                            style = typography.label,
                            color = colors.onAccent,
                        )
                    }
                    chooserEntries.forEach { item ->
                        val selected = item.id in draftSelectedIds
                        AccessoryChooserRow(
                            entry = item,
                            selected = selected,
                            onClick = { toggleEntry(item) },
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    ChuButton(
                        onClick = { draftSelectedIds = TerminalAccessoryLayoutStore.defaultLayoutIds() },
                        variant = ChuButtonVariant.Outlined,
                        bracketed = true,
                        modifier = Modifier.weight(1f),
                    ) {
                        ChuText(stringResource(R.string.action_reset), style = typography.label)
                    }

                    ChuButton(
                        onClick = { onSave(draftSelectedIds) },
                        bracketed = true,
                        modifier = Modifier.weight(1f),
                    ) {
                        ChuText(stringResource(R.string.action_save), style = typography.label, color = colors.onAccent)
                    }
                }
            }
        }
    }
}

@Composable
private fun PreviewKeyChip(
    entry: ResolvedAccessoryEntry,
    dragging: Boolean,
    dragOffsetPx: Float,
    modifier: Modifier = Modifier,
) {
    val colors = ChuColors.current
    val typography = ChuTypography.current

    Box(
        modifier = modifier
            .offset { IntOffset(x = dragOffsetPx.roundToInt(), y = 0) }
            .background(if (dragging) colors.accent.copy(alpha = 0.2f) else colors.surfaceVariant)
            .padding(horizontal = 10.dp, vertical = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            ChuText(
                text = entry.label,
                style = typography.label,
                color = if (dragging) colors.accent else colors.textPrimary,
            )
            if (entry is ResolvedAccessoryEntry.Group) {
                ChuText(
                    text = "▾",
                    style = typography.labelSmall,
                    color = if (dragging) colors.accent else colors.textMuted,
                    modifier = Modifier.padding(start = 4.dp),
                )
            }
        }
    }
}

@Composable
private fun AccessoryChooserRow(
    entry: ResolvedAccessoryEntry,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val colors = ChuColors.current
    val typography = ChuTypography.current
    val group = entry as? ResolvedAccessoryEntry.Group
    val childCount = group?.group?.children?.size ?: 0
    val description =
        if (group != null) {
            if (childCount > 0) {
                stringResource(R.string.settings_accessory_group_desc, childCount)
            } else {
                stringResource(R.string.settings_accessory_group)
            }
        } else {
            stringResource(R.string.settings_accessory_key)
        }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(if (selected) colors.surface else colors.surfaceVariant)
            .clickable(onClick = onClick)
            .padding(10.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .width(34.dp)
                .height(34.dp)
                .background(if (selected) colors.accent.copy(alpha = 0.18f) else colors.surface),
            contentAlignment = Alignment.Center,
        ) {
            ChuText(
                text = if (selected) "●" else "+",
                style = typography.label,
                color = if (selected) colors.accent else colors.textMuted,
            )
        }

        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            ChuText(
                text = entry.label,
                style = typography.label,
                color = colors.textPrimary,
            )
            ChuText(
                text = description,
                style = typography.labelSmall,
                color = colors.textMuted,
            )
        }
    }
}
