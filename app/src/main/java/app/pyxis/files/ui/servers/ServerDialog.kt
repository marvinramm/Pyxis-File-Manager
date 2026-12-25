package app.pyxis.files.ui.servers

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Lan
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import app.pyxis.files.Graph
import app.pyxis.files.R
import app.pyxis.files.smb.NetworkScanner
import app.pyxis.files.smb.SmbServer
import app.pyxis.files.smb.WakeOnLan
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private sealed interface TestResult {
    data object Running : TestResult
    data class Ok(val shares: List<String>) : TestResult
    data class Failed(val message: String) : TestResult
}

/** Full-screen editor for an SMB server, with a live connection test. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ServerDialog(initial: SmbServer, onDismiss: () -> Unit) {
    val isNew = Graph.servers.get(initial.id) == null
    var name by remember { mutableStateOf(initial.name) }
    var host by remember { mutableStateOf(initial.host) }
    var port by remember { mutableStateOf(initial.port.toString()) }
    var share by remember { mutableStateOf(initial.share) }
    var guest by remember { mutableStateOf(initial.guest) }
    var user by remember { mutableStateOf(initial.username) }
    var password by remember { mutableStateOf(initial.password) }
    var domain by remember { mutableStateOf(initial.domain) }
    var encrypt by remember { mutableStateOf(initial.encrypt) }
    var mac by remember { mutableStateOf(initial.mac) }
    var macHint by remember { mutableStateOf<Int?>(null) }
    val macValid = mac.isBlank() || WakeOnLan.parseMac(mac) != null
    var showPassword by remember { mutableStateOf(false) }
    var test by remember { mutableStateOf<TestResult?>(null) }
    val scope = rememberCoroutineScope()

    fun current() = initial.copy(
        name = name.trim(), host = host.trim().removePrefix("smb://").removePrefix("\\\\").trimEnd('/', '\\'),
        port = port.toIntOrNull() ?: 445, share = share.trim().trim('/', '\\'),
        guest = guest, username = if (guest) "" else user.trim(), password = if (guest) "" else password,
        domain = domain.trim(), encrypt = encrypt, mac = WakeOnLan.parseMac(mac)?.let { WakeOnLan.format(it) } ?: "",
    )
    val valid = host.isNotBlank() && (port.toIntOrNull() ?: 0) in 1..65535 && macValid

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        Scaffold(
            topBar = {
                TopAppBar(
                    title = { Text(stringResource(if (isNew) R.string.add_server else R.string.edit_server)) },
                    navigationIcon = { IconButton(onClick = onDismiss) { Icon(Icons.Rounded.Close, stringResource(R.string.cancel)) } },
                    actions = {
                        TextButton(enabled = valid, onClick = {
                            val s = current()
                            Graph.servers.save(s)
                            Graph.smbPool.invalidate(s.id)
                            onDismiss()
                        }) { Text(stringResource(R.string.save)) }
                    },
                )
            },
        ) { padding ->
            Column(
                Modifier.fillMaxSize().padding(padding).imePadding().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                OutlinedTextField(host, { host = it }, label = { Text(stringResource(R.string.host)) }, placeholder = { Text("192.168.1.10 / nas.local") },
                    singleLine = true, modifier = Modifier.fillMaxWidth(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri))
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    OutlinedTextField(name, { name = it }, label = { Text(stringResource(R.string.display_name)) }, singleLine = true, modifier = Modifier.weight(1f))
                    OutlinedTextField(port, { port = it.filter(Char::isDigit).take(5) }, label = { Text(stringResource(R.string.port)) }, singleLine = true,
                        modifier = Modifier.width(96.dp), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
                }
                OutlinedTextField(share, { share = it }, label = { Text(stringResource(R.string.share_optional)) },
                    supportingText = { Text(stringResource(R.string.share_hint)) }, singleLine = true, modifier = Modifier.fillMaxWidth())

                SwitchRow(stringResource(R.string.guest_login), stringResource(R.string.guest_login_hint), guest) { guest = it }
                if (!guest) {
                    OutlinedTextField(user, { user = it }, label = { Text(stringResource(R.string.username)) }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(
                        password, { password = it }, label = { Text(stringResource(R.string.password)) }, singleLine = true,
                        visualTransformation = if (showPassword) VisualTransformation.None else PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                        trailingIcon = {
                            IconButton(onClick = { showPassword = !showPassword }) {
                                Icon(if (showPassword) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility, null)
                            }
                        },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(domain, { domain = it }, label = { Text(stringResource(R.string.domain_optional)) }, singleLine = true, modifier = Modifier.fillMaxWidth())
                }
                SwitchRow(stringResource(R.string.encrypt), stringResource(R.string.encrypt_hint), encrypt) { encrypt = it }
                OutlinedTextField(
                    mac, { mac = it; macHint = null }, label = { Text(stringResource(R.string.mac_address)) }, placeholder = { Text("AA:BB:CC:DD:EE:FF") },
                    supportingText = { Text(stringResource(if (!macValid) R.string.mac_invalid else macHint ?: R.string.mac_hint)) },
                    isError = !macValid, singleLine = true, modifier = Modifier.fillMaxWidth(),
                    trailingIcon = {
                        TextButton(enabled = host.isNotBlank(), onClick = {
                            scope.launch {
                                val found = withContext(Dispatchers.IO) {
                                    runCatching { NetworkScanner.macAddress(java.net.InetAddress.getByName(current().host)) }.getOrNull()
                                }
                                if (found != null) mac = WakeOnLan.format(found)
                                macHint = if (found == null) R.string.mac_not_found else null
                            }
                        }) { Text(stringResource(R.string.mac_detect)) }
                    },
                )

                OutlinedButton(
                    enabled = valid && test != TestResult.Running,
                    onClick = {
                        test = TestResult.Running
                        scope.launch {
                            val s = current()
                            test = withContext(Dispatchers.IO) {
                                // Test with a temporary id so a running session isn't replaced.
                                val tmp = s.copy(id = "test-" + s.id)
                                try {
                                    runCatching { TestResult.Ok(Graph.smbPool.test(tmp).map { it.name }) }
                                } finally {
                                    Graph.smbPool.invalidate(tmp.id)
                                }.getOrElse { TestResult.Failed(it.message ?: it.javaClass.simpleName) }
                            }
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    if (test == TestResult.Running) {
                        CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                        Spacer(Modifier.width(10.dp))
                    }
                    Text(stringResource(R.string.test_connection))
                }
                when (val t = test) {
                    is TestResult.Ok -> ResultCard(
                        true,
                        if (t.shares.isEmpty()) stringResource(R.string.test_ok)
                        else stringResource(R.string.test_ok_shares, t.shares.joinToString(", ")),
                    )
                    is TestResult.Failed -> ResultCard(false, t.message)
                    else -> Unit
                }
                Spacer(Modifier.height(24.dp))
            }
        }
    }
}

@Composable
private fun ResultCard(ok: Boolean, text: String) {
    Surface(
        color = if (ok) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.errorContainer,
        shape = MaterialTheme.shapes.medium,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(if (ok) Icons.Rounded.CheckCircle else Icons.Rounded.ErrorOutline, null)
            Spacer(Modifier.width(12.dp))
            Text(text, style = MaterialTheme.typography.bodyMedium)
        }
    }
}

@Composable
fun SwitchRow(title: String, subtitle: String?, checked: Boolean, enabled: Boolean = true, onChange: (Boolean) -> Unit) {
    ListItem(
        headlineContent = { Text(title) },
        supportingContent = subtitle?.let { { Text(it) } },
        trailingContent = { Switch(checked, onChange, enabled = enabled) },
        colors = ListItemDefaults.colors(containerColor = androidx.compose.ui.graphics.Color.Transparent),
        modifier = Modifier.fillMaxWidth(),
    )
}

/** Bottom sheet that sweeps the local network for SMB servers. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DiscoverSheet(onDismiss: () -> Unit, onPick: (host: String, name: String?) -> Unit) {
    val context = LocalContext.current
    val found = remember { mutableStateListOf<NetworkScanner.Host>() }
    var scanning by remember { mutableStateOf(true) }
    LaunchedEffect(Unit) {
        val main = android.os.Handler(android.os.Looper.getMainLooper())
        NetworkScanner.scan(context) { h -> main.post { found += h } }
        scanning = false
    }
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.padding(horizontal = 20.dp).padding(bottom = 24.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.discover_title), style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
                if (scanning) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
            }
            Text(
                stringResource(if (scanning) R.string.discover_scanning else R.string.discover_done),
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(12.dp))
            LazyColumn {
                items(found.sortedBy { it.address.split('.').last().toIntOrNull() ?: 0 }, key = { it.address }) { h ->
                    ListItem(
                        headlineContent = { Text(h.name ?: h.address) },
                        supportingContent = { Text(h.address) },
                        leadingContent = { Icon(Icons.Rounded.Lan, null, tint = MaterialTheme.colorScheme.primary) },
                        trailingContent = { Button(onClick = { onPick(h.address, h.name) }) { Text(stringResource(R.string.add)) } },
                        colors = ListItemDefaults.colors(containerColor = androidx.compose.ui.graphics.Color.Transparent),
                    )
                }
            }
            if (!scanning && found.isEmpty()) {
                Text(stringResource(R.string.discover_none), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(vertical = 16.dp))
            }
        }
    }
}
