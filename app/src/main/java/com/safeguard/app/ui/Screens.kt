package com.safeguard.app.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.safeguard.app.security.PinManager
import com.safeguard.app.security.SecureStore
import com.safeguard.app.security.StrictMode
import com.safeguard.app.admin.DeviceOwner
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.ui.text.font.FontFamily
import com.safeguard.app.vpn.Blocklist
import com.safeguard.app.vpn.Stats
import java.text.DateFormat
import java.util.Date

private enum class Tab(val label: String, val icon: ImageVector) {
    Home("Home", Icons.Filled.Home),
    Setup("Setup", Icons.Filled.Checklist),
    Settings("Settings", Icons.Filled.Settings)
}

@Composable
fun AppRoot(refreshKey: Int, actions: UiActions) {
    var hasPin by remember { mutableStateOf(PinManager.hasPin()) }
    if (!hasPin) {
        SetPinScreen(onDone = { hasPin = true })
        return
    }
    val ctx = LocalContext.current
    val status = remember(refreshKey) { SystemStatus.read(ctx) }
    var tab by remember { mutableStateOf(Tab.Home) }
    var settingsAuthed by remember { mutableStateOf(false) }
    var askPin by remember { mutableStateOf(false) }

    Scaffold(bottomBar = {
        NavigationBar {
            Tab.entries.forEach { t ->
                NavigationBarItem(
                    selected = tab == t,
                    onClick = {
                        if (t == Tab.Settings && !settingsAuthed) askPin = true
                        else {
                            if (t != Tab.Settings) settingsAuthed = false
                            tab = t
                        }
                    },
                    icon = { Icon(t.icon, null) },
                    label = { Text(t.label) }
                )
            }
        }
    }) { pad ->
        Box(Modifier.padding(pad).fillMaxSize()) {
            when (tab) {
                Tab.Home -> HomeScreen(status, actions) { tab = Tab.Setup }
                Tab.Setup -> SetupScreen(status, actions)
                Tab.Settings -> SettingsScreen(status, actions)
            }
        }
    }
    if (askPin) {
        PinDialog(
            title = "Enter PIN to open settings",
            onDismiss = { askPin = false },
            onSuccess = { askPin = false; settingsAuthed = true; tab = Tab.Settings }
        )
    }
}

@Composable
private fun SetPinScreen(onDone: () -> Unit) {
    var pin by remember { mutableStateOf("") }
    var confirm by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    Column(
        Modifier.fillMaxSize().padding(24.dp).verticalScroll(rememberScrollState()),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Icon(Icons.Filled.Shield, null, tint = Green, modifier = Modifier.size(96.dp))
        Spacer(Modifier.height(16.dp))
        Text("Welcome to SafeGuard", fontSize = 26.sp, fontWeight = FontWeight.Bold)
        Text(
            "Create a 6-digit PIN. It is needed to change settings, stop protection or uninstall.",
            textAlign = TextAlign.Center, modifier = Modifier.padding(vertical = 12.dp)
        )
        PinField(pin, "New PIN") { pin = it }
        Spacer(Modifier.height(8.dp))
        PinField(confirm, "Confirm PIN") { confirm = it }
        error?.let { Text(it, color = Red, modifier = Modifier.padding(top = 8.dp)) }
        Spacer(Modifier.height(16.dp))
        Button(onClick = {
            when {
                !PinManager.isValidFormat(pin) -> error = "PIN must be exactly 6 digits"
                pin != confirm -> error = "PINs do not match"
                else -> { PinManager.setPin(pin); onDone() }
            }
        }, modifier = Modifier.fillMaxWidth()) { Text("Save PIN") }
    }
}

@Composable
private fun PinField(value: String, label: String, onChange: (String) -> Unit) {
    OutlinedTextField(
        value = value,
        onValueChange = { v -> onChange(v.filter { it.isDigit() }.take(6)) },
        label = { Text(label) },
        singleLine = true,
        visualTransformation = PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
        modifier = Modifier.fillMaxWidth()
    )
}

@Composable
fun PinDialog(title: String, onDismiss: () -> Unit, onSuccess: () -> Unit) {
    var pin by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    val locked = PinManager.lockedUntil()
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column {
                if (locked > 0) {
                    Text("Too many wrong attempts. Locked until ${time(locked)}.", color = Red)
                } else {
                    PinField(pin, "PIN") { pin = it }
                }
                error?.let { Text(it, color = Red, modifier = Modifier.padding(top = 8.dp)) }
            }
        },
        confirmButton = {
            if (locked == 0L) TextButton(onClick = {
                when (val r = PinManager.verify(pin)) {
                    is PinManager.Result.Ok -> onSuccess()
                    is PinManager.Result.Wrong -> { error = "Wrong PIN. ${r.attemptsLeft} attempts left."; pin = "" }
                    is PinManager.Result.Locked -> error = "Locked until ${time(r.untilMs)}"
                }
            }) { Text("OK") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

private fun time(ms: Long) = DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(ms))

@Composable
private fun HomeScreen(status: Status, actions: UiActions, openSetup: () -> Unit) {
    val blocked by Stats.today.collectAsState()
    Column(
        Modifier.fillMaxSize().padding(24.dp).verticalScroll(rememberScrollState()),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Spacer(Modifier.height(24.dp))
        val ok = status.protected
        Icon(
            if (ok) Icons.Filled.VerifiedUser else Icons.Filled.Warning, null,
            tint = if (ok) Green else Red, modifier = Modifier.size(160.dp)
        )
        Text(
            if (ok) "Protected" else "Not protected",
            fontSize = 32.sp, fontWeight = FontWeight.Bold, color = if (ok) Green else Red
        )
        if (status.strict) {
            Spacer(Modifier.height(12.dp))
            Card(
                Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)
            ) {
                Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Filled.Lock, null)
                    Spacer(Modifier.width(12.dp))
                    Text(
                        "Strict mode: ${StrictMode.formatLeft(status.strictLeftMs)} left. Protection cannot be stopped.",
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        }
        Spacer(Modifier.height(24.dp))
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Text("$blocked", fontSize = 44.sp, fontWeight = FontWeight.Bold)
                Text("blocked requests today")
            }
        }
        Spacer(Modifier.height(16.dp))
        if (!status.vpn) {
            Button(onClick = actions::startVpn, modifier = Modifier.fillMaxWidth()) {
                Text("Turn on protection")
            }
        }
        if (!status.allDone) {
            OutlinedButton(onClick = openSetup, modifier = Modifier.fillMaxWidth()) {
                Text("Finish setup checklist")
            }
        }
        Spacer(Modifier.height(16.dp))
        Text(
            "Filter: DNS blocklist + CleanBrowsing Family DNS + forced SafeSearch + browser address bar check.",
            style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.Center
        )
    }
}

@Composable
private fun SetupScreen(status: Status, actions: UiActions) {
    Column(Modifier.fillMaxSize().padding(16.dp).verticalScroll(rememberScrollState())) {
        Text("Setup checklist", fontSize = 24.sp, fontWeight = FontWeight.Bold)
        Text("Finish every step so SafeGuard cannot be switched off easily.", Modifier.padding(bottom = 12.dp))
        CheckItem("VPN filter on", "Starts the local DNS filter.", status.vpn, "Turn on") { actions.startVpn() }
        CheckItem(
            "Always-on VPN + Block connections without VPN",
            "Settings > Network > VPN > SafeGuard (gear icon) > turn on \"Always-on VPN\" and \"Block connections without VPN\"." +
                if (!status.alwaysOnDetectable) " (Android 9 and older cannot detect this: tap Mark done after.)" else "",
            status.alwaysOn, "Open VPN settings"
        ) { actions.openVpnSettings(!status.alwaysOn) }
        if (!status.alwaysOnDetectable && !status.alwaysOn) {
            TextButton(onClick = { SecureStore.alwaysOnConfirmed = true; actions.refresh() }) { Text("Mark done") }
        }
        CheckItem(
            "Accessibility service on",
            "Settings > Accessibility > Installed apps > SafeGuard > On. On Android 13+, if it is greyed out: App info > ⋮ > Allow restricted settings.",
            status.accessibility, "Open Accessibility"
        ) { actions.openAccessibility(!status.accessibility) }
        CheckItem(
            "Device admin on", "Stops uninstalling without the PIN.",
            status.admin, "Activate"
        ) { actions.requestAdmin(!status.admin) }
        CheckItem(
            "Battery optimization off", "Stops Android from killing SafeGuard in the background.",
            status.battery, "Allow"
        ) { actions.openBattery(!status.battery) }
        DeviceOwnerCard(status.deviceOwner)
        Spacer(Modifier.height(12.dp))
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp)) {
                Text("Also recommended", fontWeight = FontWeight.Bold)
                Text("• Settings > Network > Private DNS: set Off or Automatic. A custom Private DNS host bypasses the filter.")
                Text("• Samsung/Xiaomi: also set SafeGuard battery to \"Unrestricted\" and lock the app in Recents.")
                Text("• In Chrome: Settings > Privacy > Use secure DNS: Off.")
            }
        }
    }
}

@Composable
private fun CheckItem(title: String, help: String, done: Boolean, button: String, onClick: () -> Unit) {
    Card(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
        Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(
                if (done) Icons.Filled.CheckCircle else Icons.Filled.RadioButtonUnchecked, null,
                tint = if (done) Green else MaterialTheme.colorScheme.outline, modifier = Modifier.size(32.dp)
            )
            Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                Text(title, fontWeight = FontWeight.SemiBold)
                Text(help, style = MaterialTheme.typography.bodySmall)
            }
            if (!done) FilledTonalButton(onClick = onClick) { Text(button) }
        }
    }
}

@Composable
private fun SettingsScreen(status: Status, actions: UiActions) {
    val ctx = LocalContext.current
    var tick by remember { mutableIntStateOf(0) }
    Column(Modifier.fillMaxSize().padding(16.dp).verticalScroll(rememberScrollState())) {
        Text("Settings", fontSize = 24.sp, fontWeight = FontWeight.Bold)

        StrictSection(status, actions)

        Section("Protection") {
            if (status.strict) {
                Text("Strict mode is on. Protection cannot be stopped until it ends.")
            } else if (status.vpn) {
                OutlinedButton(onClick = actions::stopVpn, modifier = Modifier.fillMaxWidth()) {
                    Text("Stop protection", color = Red)
                }
            } else {
                Button(onClick = actions::startVpn, modifier = Modifier.fillMaxWidth()) { Text("Start protection") }
            }
        }

        if (status.strict) Section("Temporary unlock") {
            Text("Not available during strict mode.")
        } else Section("Temporary unlock") {
            key(tick) {
                val unlocked = PinManager.isUnlocked()
                Text(
                    if (unlocked) "Unlocked until ${time(PinManager.unlockedUntil())}. App info, uninstall and VPN settings are reachable."
                    else "Locked. Protected settings screens are blocked."
                )
                Row {
                    Button(onClick = { PinManager.unlockFor(PinManager.UNLOCK_MS); tick++ }) { Text("Unlock 5 min") }
                    Spacer(Modifier.width(8.dp))
                    if (unlocked) OutlinedButton(onClick = { PinManager.lockNow(); tick++ }) { Text("Lock now") }
                }
            }
        }

        EditableList(
            title = "Custom blocked domains",
            hint = "example.com",
            items = { SecureStore.customDomains },
            save = { SecureStore.customDomains = it; Blocklist.reloadCustom() },
            canRemove = !status.strict,
            normalize = { it.trim().lowercase().removePrefix("http://").removePrefix("https://").substringBefore('/') },
            valid = { it.contains('.') && !it.contains(' ') }
        )
        EditableList(
            title = "Custom blocked keywords",
            hint = "keyword",
            items = { SecureStore.customKeywords },
            save = { SecureStore.customKeywords = it; Blocklist.reloadKeywords(ctx) },
            canRemove = !status.strict,
            normalize = { it.trim().lowercase() },
            valid = { it.length >= 3 }
        )
        ChangePin()
        if (status.deviceOwner && !status.strict) {
            Section("Device Owner") {
                Text("Removing Device Owner turns off the uninstall, safe mode and factory reset blocks.")
                OutlinedButton(onClick = {
                    DeviceOwner.remove(ctx); actions.refresh()
                }) { Text("Remove Device Owner", color = Red) }
            }
        }
    }
}

@Composable
private fun StrictSection(status: Status, actions: UiActions) {
    val ctx = LocalContext.current
    var days by remember { mutableStateOf("5") }
    var confirm by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    Section("Strict mode") {
        if (status.strict) {
            Text("ON: ${StrictMode.formatLeft(status.strictLeftMs)} left", fontWeight = FontWeight.Bold, color = Green)
            Text(
                "Until it ends, nobody can stop protection, unlock settings or remove blocked items, even with the PIN." +
                    if (status.deviceOwner) " Uninstall, safe mode, factory reset, USB debugging and VPN changes are blocked by Device Owner." else ""
            )
            return@Section
        }
        Text("Lock protection for a number of days. There is NO way to end it early, not even with the PIN.")
        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = days,
                onValueChange = { v -> days = v.filter { it.isDigit() }.take(3) },
                label = { Text("Days (1-${StrictMode.MAX_DAYS})") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                modifier = Modifier.weight(1f)
            )
            Spacer(Modifier.width(8.dp))
            Button(onClick = {
                val d = days.toIntOrNull()
                error = when {
                    d == null || d !in 1..StrictMode.MAX_DAYS -> "Enter 1 to ${StrictMode.MAX_DAYS} days"
                    !status.vpn -> "Turn on protection first"
                    !status.accessibility -> "Turn on the Accessibility service first"
                    else -> { confirm = true; null }
                }
            }) { Text("Start") }
        }
        error?.let { Text(it, color = Red) }
        if (!status.deviceOwner) {
            Text(
                "Tip: without Device Owner, safe mode and factory reset can still remove SafeGuard. See the Setup tab.",
                style = MaterialTheme.typography.bodySmall
            )
        }
    }
    if (confirm) {
        val d = days.toIntOrNull() ?: 0
        AlertDialog(
            onDismissRequest = { confirm = false },
            title = { Text("Start strict mode for $d days?") },
            text = { Text("You cannot stop protection, unlock or uninstall SafeGuard for $d days. This cannot be undone.") },
            confirmButton = {
                TextButton(onClick = {
                    confirm = false
                    StrictMode.start(ctx, d)
                    actions.refresh()
                }) { Text("Start strict mode", color = Red) }
            },
            dismissButton = { TextButton(onClick = { confirm = false }) { Text("Cancel") } }
        )
    }
}

@Composable
private fun DeviceOwnerCard(isOwner: Boolean) {
    Card(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
        Column(Modifier.padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    if (isOwner) Icons.Filled.CheckCircle else Icons.Filled.RadioButtonUnchecked, null,
                    tint = if (isOwner) Green else MaterialTheme.colorScheme.outline, modifier = Modifier.size(32.dp)
                )
                Spacer(Modifier.width(12.dp))
                Text("Device Owner (optional, strongest)", fontWeight = FontWeight.SemiBold)
            }
            if (isOwner) {
                Text("Active. Always-on VPN is forced. During strict mode, uninstall, safe mode, factory reset, USB debugging and VPN changes are blocked.")
            } else {
                Text(
                    "Needs a computer with ADB, once. The phone must have NO accounts (remove Google/Samsung accounts first, add them back after).\n" +
                        "1. Settings > About phone > tap Build number 7 times.\n" +
                        "2. Developer options > USB debugging on. Connect USB.\n" +
                        "3. On the computer run:",
                    style = MaterialTheme.typography.bodySmall
                )
                SelectionContainer {
                    Text(DeviceOwner.ADB_COMMAND, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall)
                }
                Text(
                    "4. Add accounts back. Turn USB debugging off.",
                    style = MaterialTheme.typography.bodySmall
                )
            }
        }
    }
}

@Composable
private fun Section(title: String, content: @Composable ColumnScope.() -> Unit) {
    Card(Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(title, fontWeight = FontWeight.Bold, fontSize = 18.sp)
            content()
        }
    }
}

@Composable
private fun EditableList(
    title: String,
    hint: String,
    items: () -> Set<String>,
    save: (Set<String>) -> Unit,
    canRemove: Boolean,
    normalize: (String) -> String,
    valid: (String) -> Boolean
) {
    var list by remember { mutableStateOf(items().sorted()) }
    var input by remember { mutableStateOf("") }
    Section(title) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = input, onValueChange = { input = it }, singleLine = true,
                placeholder = { Text(hint) }, modifier = Modifier.weight(1f)
            )
            Spacer(Modifier.width(8.dp))
            Button(onClick = {
                val v = normalize(input)
                if (valid(v)) {
                    val s = list.toMutableSet().apply { add(v) }
                    save(s); list = s.sorted(); input = ""
                }
            }) { Text("Add") }
        }
        if (list.isEmpty()) Text("None yet", style = MaterialTheme.typography.bodySmall)
        list.forEach { item ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(item, Modifier.weight(1f))
                if (canRemove) IconButton(onClick = {
                    val s = list.toMutableSet().apply { remove(item) }
                    save(s); list = s.sorted()
                }) { Icon(Icons.Filled.Delete, "Remove") }
            }
        }
    }
}

@Composable
private fun ChangePin() {
    var old by remember { mutableStateOf("") }
    var new1 by remember { mutableStateOf("") }
    var new2 by remember { mutableStateOf("") }
    var msg by remember { mutableStateOf<String?>(null) }
    Section("Change PIN") {
        PinField(old, "Current PIN") { old = it }
        PinField(new1, "New PIN") { new1 = it }
        PinField(new2, "Confirm new PIN") { new2 = it }
        msg?.let { Text(it) }
        Button(onClick = {
            msg = when {
                !PinManager.isValidFormat(new1) -> "New PIN must be 6 digits"
                new1 != new2 -> "New PINs do not match"
                else -> when (val r = PinManager.verify(old)) {
                    is PinManager.Result.Ok -> { PinManager.setPin(new1); old = ""; new1 = ""; new2 = ""; "PIN changed" }
                    is PinManager.Result.Wrong -> "Wrong current PIN. ${r.attemptsLeft} attempts left."
                    is PinManager.Result.Locked -> "Locked until ${time(r.untilMs)}"
                }
            }
        }) { Text("Change PIN") }
    }
}
