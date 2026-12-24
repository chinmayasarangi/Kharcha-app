package com.kharcha.app.ui.screens

import android.app.Activity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CloudDone
import androidx.compose.material.icons.filled.CloudOff
import com.kharcha.app.ui.ios.AlertDialog
import com.kharcha.app.ui.ios.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import com.kharcha.app.ui.ios.OutlinedButton
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavHostController
import com.kharcha.app.ui.ios.OutlinedTextField
import androidx.compose.runtime.LaunchedEffect
import com.kharcha.app.sync.AuthOutcome
import com.kharcha.app.sync.Device
import com.kharcha.app.sync.JoinStatus
import com.kharcha.app.sync.Membership
import kotlinx.coroutines.delay
import com.kharcha.app.sync.FolderStore
import com.kharcha.app.sync.GoogleAuth
import com.kharcha.app.sync.SyncManager
import com.kharcha.app.ui.MainViewModel
import com.kharcha.app.ui.components.ScreenScaffold
import com.kharcha.app.ui.components.SectionCard
import com.kharcha.app.util.Fmt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun SyncScreen(vm: MainViewModel, nav: NavHostController) {
    val context = LocalContext.current
    val state by vm.app.syncState.ui.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var confirmDisconnect by remember { mutableStateOf(false) }
    var removing by remember { mutableStateOf<Device?>(null) }
    val lookup by vm.lookup.collectAsStateWithLifecycle()
    val myPerson = lookup.people.firstOrNull { it.uid == lookup.me }
    var myName by remember(myPerson?.uid) { mutableStateOf(myPerson?.name.orEmpty()) }
    val folderMode = state.enabled && state.folderUri != null
    val waiting = folderMode && state.joinStatus != JoinStatus.MEMBER

    fun run(block: suspend () -> String?) {
        scope.launch {
            busy = true
            val err = block()
            busy = false
            snackbar.showSnackbar(err ?: "Done")
        }
    }

    // While waiting for approval, check every 15 seconds, only as long as this screen is open.
    LaunchedEffect(waiting, state.joinStatus) {
        while (waiting && state.joinStatus == JoinStatus.WAITING) {
            delay(15_000)
            SyncManager.sync(vm.app)
        }
    }

    fun enable(email: String?) {
        vm.app.syncState.update { it.copy(enabled = true, email = email ?: it.email, needsSignIn = false, error = null) }
        SyncManager.schedulePeriodic(vm.app)
        scope.launch {
            busy = true
            val err = SyncManager.sync(vm.app)
            busy = false
            snackbar.showSnackbar(err ?: "Synced")
        }
    }


    val pickFolder = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) {
            myPerson?.let { p -> if (myName.trim() != p.name) vm.io { vm.repo.savePerson(p.copy(name = myName.trim())) } }
            runCatching {
                context.contentResolver.takePersistableUriPermission(
                    uri, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION or android.content.Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
                )
            }
            val name = FolderStore.displayName(context, uri)
            if (state.folderUri != uri.toString()) vm.app.syncState.resetFolderState()
            vm.app.syncState.update { it.copy(folderUri = uri.toString(), folderName = name, email = null) }
            enable(null)
        }
    }

    val consent = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { res ->
        if (res.resultCode == Activity.RESULT_OK) {
            runCatching { GoogleAuth.fromIntent(context, res.data) }.onSuccess { out ->
                if (out is AuthOutcome.Token) enable(out.email)
            }.onFailure { scope.launch { snackbar.showSnackbar("Sign-in failed: ${it.message}") } }
        } else scope.launch { snackbar.showSnackbar("Sign-in cancelled") }
    }

    fun connect() {
        scope.launch {
            busy = true
            val result = withContext(Dispatchers.Main) { runCatching { GoogleAuth.authorize(context, state.email) } }
            busy = false
            result.onSuccess { out ->
                when (out) {
                    is AuthOutcome.Token -> enable(out.email)
                    is AuthOutcome.NeedsConsent -> consent.launch(IntentSenderRequest.Builder(out.intent.intentSender).build())
                }
            }.onFailure {
                snackbar.showSnackbar(
                    "Couldn't start Google sign-in: ${it.message ?: it.javaClass.simpleName}. " +
                        "If you built this app yourself, finish the Google Cloud setup described in the README."
                )
            }
        }
    }

    ScreenScaffold(title = "Sync between phones", onBack = { nav.popBackStack() }, snackbar = snackbar) { pad ->
        Column(
            Modifier.padding(pad).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            SectionCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        if (state.enabled && !waiting) Icons.Filled.CloudDone else Icons.Filled.CloudOff, null,
                        tint = if (state.enabled && !waiting && state.error == null) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
                    )
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(
                            when {
                                !state.enabled -> "Sync is off"
                                state.joinStatus == JoinStatus.WAITING && folderMode -> "Waiting for approval"
                                state.joinStatus == JoinStatus.DECLINED && folderMode -> "Request declined"
                                state.joinStatus == JoinStatus.REMOVED && folderMode -> "Removed from the household"
                                else -> "Sync is on"
                            },
                            fontWeight = FontWeight.SemiBold,
                        )
                        if (state.enabled) {
                            (state.folderName?.let { "Shared folder: $it" } ?: state.email)?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                            Text(
                                if (state.lastSyncAt > 0) "Last synced ${Fmt.date(state.lastSyncAt)}, ${Fmt.time(state.lastSyncAt)}" else "Not synced yet",
                                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    if (state.syncing || busy) CircularProgressIndicator(Modifier.width(24.dp).height(24.dp), strokeWidth = 2.dp)
                }
                state.error?.let {
                    Spacer(Modifier.height(8.dp))
                    Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                }
                Spacer(Modifier.height(12.dp))
                if (state.needsSignIn && state.folderUri != null) {
                    Button(onClick = { pickFolder.launch(null) }, modifier = Modifier.fillMaxWidth()) { Text("Choose the folder again") }
                } else if (!state.enabled || state.needsSignIn) {
                    OutlinedTextField(
                        myName, { myName = it }, label = { Text("Your name") },
                        supportingText = { Text("Shown to your partner when you ask to join") },
                        singleLine = true, modifier = Modifier.fillMaxWidth(),
                    )
                    Spacer(Modifier.height(8.dp))
                    Button(
                        onClick = { pickFolder.launch(null) }, enabled = !busy, modifier = Modifier.fillMaxWidth(),
                    ) { Text("Use a shared folder (two Google accounts)") }
                    Spacer(Modifier.height(8.dp))
                    OutlinedButton(onClick = ::connect, enabled = !busy, modifier = Modifier.fillMaxWidth()) {
                        Text(if (state.needsSignIn) "Sign in again" else "Use my Google Drive (same account)")
                    }
                } else if (waiting) {
                    Text(
                        when (state.joinStatus) {
                            JoinStatus.WAITING -> "This phone asked to join the household in this folder. On a phone that's already " +
                                "connected, open Kharcha \u2192 More \u2192 Sync between phones and tap Approve. Your entries are shared " +
                                "only after that, and you see none of theirs until then. Kharcha checks every few seconds while this screen is open."
                            JoinStatus.DECLINED -> "The household turned down this phone's request. Nothing was shared either way."
                            else -> "A household member removed this phone. It keeps its own copy of the data but gets no new entries."
                        },
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    Spacer(Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (state.joinStatus == JoinStatus.WAITING) {
                            Button(onClick = { run { SyncManager.sync(vm.app) } }, enabled = !busy, modifier = Modifier.weight(1f)) { Text("Check now") }
                        } else {
                            Button(onClick = { run { SyncManager.askAgain(vm.app) } }, enabled = !busy, modifier = Modifier.weight(1f)) { Text("Ask again") }
                        }
                        OutlinedButton(onClick = { confirmDisconnect = true }, modifier = Modifier.weight(1f)) { Text("Stop") }
                    }
                } else {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = {
                            scope.launch {
                                busy = true
                                val err = SyncManager.sync(vm.app)
                                busy = false
                                snackbar.showSnackbar(err ?: "Synced")
                            }
                        }, enabled = !busy && !state.syncing, modifier = Modifier.weight(1f)) { Text("Sync now") }
                        OutlinedButton(onClick = { confirmDisconnect = true }, modifier = Modifier.weight(1f)) { Text("Disconnect") }
                    }
                }
            }

            if (folderMode && !waiting && state.requests.isNotEmpty()) {
                state.requests.forEach { req ->
                    SectionCard {
                        Text("${req.label()} wants to join", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                        Spacer(Modifier.height(4.dp))
                        Text(
                            (if (req.model.isNotBlank() && req.name.isNotBlank()) "Phone: ${req.model}\n" else "") +
                                "Asked ${Fmt.date(req.requestedAt)}, ${Fmt.time(req.requestedAt)}.\n" +
                                "Approve only if you know this phone. It will see and add to all of the household's entries.",
                            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Spacer(Modifier.height(10.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(onClick = { run { SyncManager.answer(vm.app, req, approve = true) } }, enabled = !busy, modifier = Modifier.weight(1f)) { Text("Approve") }
                            OutlinedButton(onClick = { run { SyncManager.answer(vm.app, req, approve = false) } }, enabled = !busy, modifier = Modifier.weight(1f)) { Text("Decline") }
                        }
                    }
                }
            }

            if (folderMode && !waiting) {
                val members = state.devices.filter { it.status == Membership.MEMBER }.sortedBy { it.deviceId != vm.app.syncState.deviceId }
                if (members.isNotEmpty()) SectionCard {
                    Text("Connected phones", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    members.forEach { d ->
                        val self = d.deviceId == vm.app.syncState.deviceId
                        Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(if (self) "${d.label()} (this phone)" else d.label(), fontWeight = FontWeight.Medium)
                                if (d.model.isNotBlank() && d.name.isNotBlank()) Text(d.model, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            if (!self) TextButton(onClick = { removing = d }) { Text("Remove", color = MaterialTheme.colorScheme.error) }
                        }
                    }
                    if (members.size == 1) {
                        Spacer(Modifier.height(6.dp))
                        Text("Only this phone so far. When your partner picks the same folder, their request shows up here.",
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }

            SectionCard {
                Text("Share with your partner (different Google accounts)", fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(6.dp))
                Text(
                    "1. In the Google Drive app create a folder, e.g. \u201cKharcha\u201d, and share it with your partner as an Editor.\n" +
                        "2. Partner: open the shared folder in Drive and choose Add shortcut to Drive (so it appears in My Drive).\n" +
                        "3. On your phone enter your name, tap \u201cUse a shared folder\u201d and pick that folder.\n" +
                        "4. Partner does the same on their phone. Their phone asks to join.\n" +
                        "5. You tap Approve here (you also get a notification). Now both phones share expenses.\n\n" +
                        "Each phone writes only its own small file in the folder and merges the other phone's file, so nothing " +
                        "is overwritten. Any folder works, not only Google Drive.",
                    style = MaterialTheme.typography.bodyMedium,
                )
                Spacer(Modifier.height(10.dp))
                Text("Using one Google account instead", fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(6.dp))
                Text(
                    "\u201cUse my Google Drive\u201d keeps the files in a hidden folder that belongs to one Google account, so both phones " +
                        "must sign in with it. It needs the Google Cloud setup from the README; the shared folder does not.",
                    style = MaterialTheme.typography.bodyMedium,
                )
                Spacer(Modifier.height(10.dp))
                Text("Good to know", fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(6.dp))
                Text(
                    "\u2022 Edits sync a few seconds after you make them, every few hours, and whenever you open the app.\n" +
                        "\u2022 If both phones change the same transaction, the most recent edit wins.\n" +
                        "\u2022 Deleting something on one phone deletes it on the other.\n" +
                        "\u2022 SMS detection runs on the phone that receives the SMS; the other phone gets the result by sync.\n" +
                        "\u2022 Don't delete the kharcha-sync files from the folder; each phone re-creates its own if missing.",
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
        }
    }

    removing?.let { d ->
        AlertDialog(
            onDismissRequest = { removing = null },
            title = { Text("Remove ${d.label()}?") },
            text = { Text("That phone stops getting the household's new entries, and its new entries stop coming here. What it already added stays. It can ask to join again.") },
            confirmButton = {
                TextButton(onClick = { removing = null; run { SyncManager.removeDevice(vm.app, d) } }) {
                    Text("Remove", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = { TextButton(onClick = { removing = null }) { Text("Cancel") } },
        )
    }

    if (confirmDisconnect) AlertDialog(
        onDismissRequest = { confirmDisconnect = false },
        title = { Text("Stop syncing?") },
        text = {
            Text("This phone stops syncing and keeps its data. The files already in the folder or Drive are left as they are.")
        },
        confirmButton = {
            TextButton(onClick = {
                confirmDisconnect = false
                SyncManager.cancelAll(vm.app)
                state.folderUri?.let { u -> runCatching {
                    context.contentResolver.releasePersistableUriPermission(
                        android.net.Uri.parse(u),
                        android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION or android.content.Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
                    )
                } }
                vm.app.syncState.disconnect()
            }) { Text("Disconnect", color = MaterialTheme.colorScheme.error) }
        },
        dismissButton = { TextButton(onClick = { confirmDisconnect = false }) { Text("Cancel") } },
    )
}
