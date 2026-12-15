package io.github.bropines.tailscaled.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Hub
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.core.content.edit
import io.github.bropines.tailscaled.R
import io.github.bropines.tailscaled.core.AccountManager
import io.github.bropines.tailscaled.core.GlobalSettings
import io.github.bropines.tailscaled.core.HandoverPhase
import io.github.bropines.tailscaled.core.JoinLink
import io.github.bropines.tailscaled.core.KeyHandover
import io.github.bropines.tailscaled.core.ProfileHostinfo
import io.github.bropines.tailscaled.core.maskAuthKey
import io.github.bropines.tailscaled.core.wrapContextWithLocale
import io.github.bropines.tailscaled.ui.theme.TailSocksTheme

/**
 * Joining a tailnet from a `tailsocks://join` link (core/JoinLink.kt): what the
 * link asks, and nothing done until the person taps Join. The phone keeps an
 * account that is already signed in and joins as a new account; one that never
 * signed in is used as it is, and a fresh install skips its onboarding.
 */
class JoinActivity : ComponentActivity() {
    companion object {
        private const val EXTRA_LINK = "link"

        fun intent(context: Context, uri: Uri): Intent =
            Intent(context, JoinActivity::class.java).putExtra(EXTRA_LINK, uri.toString())
    }

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(wrapContextWithLocale(newBase))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val parsed = JoinLink.parse(intent.getStringExtra(EXTRA_LINK).orEmpty())
        setContent {
            TailSocksTheme {
                JoinScreen(parsed, onClose = { finish() }, onOpenApp = {
                    startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP))
                    finish()
                })
            }
        }
    }
}

/** Whether the active account is signed in somewhere already: joining then adds an account beside it. */
private fun needsNewAccount(context: Context): Boolean {
    val active = AccountManager.getActiveAccount(context)
    return AccountManager.facts(context, active.id).registered
}

private fun startJoin(context: Context, request: JoinLink.Request, newAccount: Boolean) {
    if (newAccount) {
        val acc = AccountManager.addAccount(context, request.serverHost)
        // As "Add account" does: a fresh state, and the real OS reported from the first start.
        AccountManager.profilePrefs(context, acc.id).edit(commit = true) { putBoolean("do_reset", true) }
        ProfileHostinfo.setHonest(context, acc.id, true)
        AccountManager.setActiveAccount(context, acc.id)
    }
    // A link can arrive before the onboarding was ever finished; joining is setup enough.
    context.getSharedPreferences("app_prefs", Context.MODE_PRIVATE).edit { putBoolean("first_start_done", true) }
    KeyHandover.join(context, request.key, request.server)
}

@Composable
private fun JoinScreen(parsed: JoinLink.Parsed, onClose: () -> Unit, onOpenApp: () -> Unit) {
    val context = androidx.compose.ui.platform.LocalContext.current
    var started by rememberSaveable { mutableStateOf(false) }
    val phase by KeyHandover.phase.collectAsState()

    // A console that hosts TailSocks becomes where the app checks for updates, once the
    // device is signed in to its tailnet: a link that fails to join changes nothing.
    LaunchedEffect(started, phase) {
        val updates = (parsed as? JoinLink.Parsed.Ok)?.request?.updates
        if (started && phase == HandoverPhase.SIGNED_IN && updates != null) {
            GlobalSettings.setUpdateSource(context, updates)
        }
    }

    Scaffold(topBar = { AppTopBar(title = stringResource(R.string.join_title), onBack = onClose) }) { padding ->
        Column(
            modifier = Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            when {
                parsed is JoinLink.Parsed.Invalid -> Outcome(
                    icon = Icons.Default.ErrorOutline,
                    title = stringResource(R.string.join_invalid_title),
                    body = stringResource(invalidReason(parsed.problem)),
                    action = stringResource(R.string.join_close), onAction = onClose,
                )
                !started -> Confirm((parsed as JoinLink.Parsed.Ok).request, onClose) { newAccount ->
                    startJoin(context, parsed.request, newAccount)
                    started = true
                }
                phase == HandoverPhase.SIGNED_IN -> Outcome(
                    icon = Icons.Default.CheckCircle,
                    title = stringResource(R.string.join_done_title),
                    body = stringResource(R.string.join_done_body, (parsed as JoinLink.Parsed.Ok).request.serverHost),
                    action = stringResource(R.string.join_open_app), onAction = onOpenApp,
                )
                phase == HandoverPhase.FAILED -> Outcome(
                    icon = Icons.Default.ErrorOutline,
                    title = stringResource(R.string.join_failed_title),
                    body = stringResource(R.string.join_failed_body),
                    action = stringResource(R.string.join_open_app), onAction = onOpenApp,
                )
                else -> Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    CircularProgressIndicator(modifier = Modifier.size(28.dp))
                    Text(stringResource(R.string.join_signing_in), style = MaterialTheme.typography.bodyLarge)
                }
            }
        }
    }
}

@Composable
private fun Confirm(request: JoinLink.Request, onCancel: () -> Unit, onJoin: (newAccount: Boolean) -> Unit) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val newAccount = rememberSaveable { needsNewAccount(context) }
    ElevatedCard(shape = MaterialTheme.shapes.large, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Icon(Icons.Default.Hub, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(32.dp))
            Text(stringResource(R.string.join_server_label), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(request.serverHost, style = MaterialTheme.typography.titleLarge)
            Text(request.server, style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(4.dp))
            Text(stringResource(R.string.join_key_label, maskAuthKey(request.key)), style = MaterialTheme.typography.bodyMedium)
            request.updatesHost?.let { host ->
                Text(stringResource(R.string.join_updates_from, host), style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
    Text(
        stringResource(if (newAccount) R.string.join_as_new_account else R.string.join_as_this_account),
        style = MaterialTheme.typography.bodyMedium,
    )
    Text(
        stringResource(R.string.join_warning),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.End)) {
        OutlinedButton(onClick = onCancel, shape = MaterialTheme.shapes.medium) { Text(stringResource(R.string.join_cancel)) }
        Button(onClick = { onJoin(newAccount) }, shape = MaterialTheme.shapes.medium) { Text(stringResource(R.string.join_confirm)) }
    }
}

@Composable
private fun Outcome(icon: androidx.compose.ui.graphics.vector.ImageVector, title: String, body: String, action: String, onAction: () -> Unit) {
    Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(40.dp))
    Text(title, style = MaterialTheme.typography.titleLarge)
    Text(body, style = MaterialTheme.typography.bodyMedium)
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
        Button(onClick = onAction, shape = MaterialTheme.shapes.medium) { Text(action) }
    }
}

private fun invalidReason(problem: JoinLink.Problem): Int = when (problem) {
    JoinLink.Problem.NOT_A_JOIN_LINK -> R.string.join_invalid_link
    JoinLink.Problem.MISSING_SERVER, JoinLink.Problem.BAD_SERVER -> R.string.join_invalid_server
    JoinLink.Problem.MISSING_KEY, JoinLink.Problem.BAD_KEY -> R.string.join_invalid_key
}
