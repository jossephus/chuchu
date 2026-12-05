package com.jossephus.chuchu.ui.screens.Settings

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.jossephus.chuchu.R
import com.jossephus.chuchu.service.ssh.TailscaleStatusChecker
import com.jossephus.chuchu.service.tailnet.TailnetManager
import com.jossephus.chuchu.service.tailnet.TailnetPhase
import com.jossephus.chuchu.service.tailnet.TailnetState
import com.jossephus.chuchu.ui.components.ChuButton
import com.jossephus.chuchu.ui.components.ChuButtonVariant
import com.jossephus.chuchu.ui.components.ChuText
import com.jossephus.chuchu.ui.theme.ChuColors
import com.jossephus.chuchu.ui.theme.ChuTypography
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

@Composable
fun TailnetSettingsSection() {
    val context = LocalContext.current
    val manager = remember { TailnetManager.getInstance(context) }
    val state by manager.state.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    var openedUrl by remember { mutableStateOf<String?>(null) }
    val typography = ChuTypography.current

    LaunchedEffect(state.authUrl) {
        val url = state.authUrl
        if (url != null && url != openedUrl) {
            openedUrl = url
            openUrl(context, url)
        }
    }

    TailnetHeader()
    Spacer(modifier = Modifier.height(12.dp))
    ChuText(statusText(state), style = typography.label, color = statusColor(state))
    Spacer(modifier = Modifier.height(8.dp))
    TailnetActions(
        state = state,
        onStart = { scope.launch(Dispatchers.IO) { manager.start() } },
        onOpenLogin = { state.authUrl?.let { openUrl(context, it) } },
        onStop = { scope.launch(Dispatchers.IO) { manager.stop() } },
        onSignOut = { scope.launch(Dispatchers.IO) { manager.signOut() } },
    )
}

/**
 * Inline sign-in for forms whose host is on a tailnet. Shown only while the built-in tailnet is
 * signed out (a signed-in node starts on demand when the host is dialled) and the Tailscale app's
 * VPN isn't already routing tailnet traffic. Once shown it stays, so the user sees the sign-in
 * finish.
 */
@Composable
fun TailnetSignInPrompt(enabled: Boolean) {
    val context = LocalContext.current
    val manager = remember { TailnetManager.getInstance(context) }
    val state by manager.state.collectAsStateWithLifecycle()
    val vpnActive = remember { TailscaleStatusChecker(context).isActive() }
    val scope = rememberCoroutineScope()
    var shown by remember { mutableStateOf(false) }
    var requested by remember { mutableStateOf(false) }
    var openedUrl by remember { mutableStateOf<String?>(null) }

    if (enabled && !shown && !state.signedIn && !vpnActive && manager.isAvailable()) shown = true
    if (!shown) return

    // Open the login page only for a sign-in started here, not for one Settings is driving.
    LaunchedEffect(requested, state.authUrl) {
        val url = state.authUrl
        if (requested && url != null && url != openedUrl) {
            openedUrl = url
            openUrl(context, url)
        }
    }

    val typography = ChuTypography.current
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val text =
            if (state.phase == TailnetPhase.Stopped && !state.signedIn) {
                stringResource(R.string.add_server_tailnet_not_signed_in)
            } else {
                statusText(state)
            }
        ChuText(text, style = typography.label, color = statusColor(state), modifier = Modifier.weight(1f))
        when (state.phase) {
            TailnetPhase.Stopped, TailnetPhase.Failed ->
                if (!state.signedIn) {
                    TailnetButton(R.string.settings_tailnet_sign_in) {
                        requested = true
                        scope.launch(Dispatchers.IO) { manager.start() }
                    }
                }
            TailnetPhase.NeedsLogin ->
                TailnetButton(R.string.settings_tailnet_open_login) { state.authUrl?.let { openUrl(context, it) } }
            TailnetPhase.Starting, TailnetPhase.Running -> Unit
        }
    }
}

@Composable
private fun TailnetHeader() {
    val typography = ChuTypography.current
    val colors = ChuColors.current
    Row(verticalAlignment = Alignment.CenterVertically) {
        ChuText("── ", style = typography.labelSmall, color = colors.textMuted)
        ChuText(
            stringResource(R.string.settings_tailnet_header),
            style = typography.labelSmall,
            color = colors.textMuted,
        )
        ChuText(" ", style = typography.labelSmall, color = colors.textMuted)
        Box(modifier = Modifier.height(1.dp).background(colors.textMuted).fillMaxWidth())
    }
}

@Composable
private fun TailnetActions(
    state: TailnetState,
    onStart: () -> Unit,
    onOpenLogin: () -> Unit,
    onStop: () -> Unit,
    onSignOut: () -> Unit,
) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        when (state.phase) {
            TailnetPhase.Stopped, TailnetPhase.Failed ->
                TailnetButton(
                    if (state.signedIn) R.string.settings_tailnet_connect else R.string.settings_tailnet_sign_in,
                    onStart,
                )
            TailnetPhase.Starting -> TailnetButton(R.string.action_cancel, onStop)
            TailnetPhase.NeedsLogin -> TailnetButton(R.string.settings_tailnet_open_login, onOpenLogin)
            TailnetPhase.Running -> TailnetButton(R.string.settings_tailnet_disconnect, onStop)
        }
        if (state.signedIn) TailnetButton(R.string.settings_tailnet_sign_out, onSignOut)
    }
}

@Composable
private fun TailnetButton(label: Int, onClick: () -> Unit) {
    ChuButton(
        onClick = onClick,
        variant = ChuButtonVariant.Outlined,
        bracketed = true,
        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
    ) {
        ChuText(stringResource(label), style = ChuTypography.current.label)
    }
}

@Composable
private fun statusText(state: TailnetState): String =
    when (state.phase) {
        TailnetPhase.Stopped ->
            stringResource(
                if (state.signedIn) R.string.settings_tailnet_status_off else R.string.settings_tailnet_status_signed_out,
            )
        TailnetPhase.Starting -> stringResource(R.string.settings_tailnet_status_starting)
        TailnetPhase.NeedsLogin -> stringResource(R.string.settings_tailnet_status_needs_login)
        TailnetPhase.Running ->
            stringResource(R.string.settings_tailnet_status_connected, state.hostname)
        TailnetPhase.Failed -> state.error ?: stringResource(R.string.settings_tailnet_status_failed)
    }

@Composable
private fun statusColor(state: TailnetState) =
    when (state.phase) {
        TailnetPhase.Running -> ChuColors.current.accent
        TailnetPhase.Failed -> ChuColors.current.error
        else -> ChuColors.current.textMuted
    }

private fun openUrl(context: Context, url: String) {
    runCatching {
        context.startActivity(
            Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        )
    }
}
