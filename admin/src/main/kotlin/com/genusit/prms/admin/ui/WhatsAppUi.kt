package com.genusit.prms.admin.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.unit.dp
import com.genusit.prms.admin.net.AdminApi
import com.genusit.prms.admin.net.ApiException
import com.genusit.prms.admin.net.WaMessage
import kotlinx.coroutines.launch

/* WhatsApp message status (1.3.0). The server sends the messages; the app only shows the result and offers Retry
   or, when automatic sending is not set up / failed, opening WhatsApp on this phone with the same text. */

fun waColors(status: String?): Pair<Color, Color> = when (status) {
    "sent", "delivered", "read" -> C.Success to C.SuccessSoft
    "failed" -> C.Danger to C.DangerSoft
    "manual" -> C.Info to C.InfoSoft
    else -> C.Warning to C.WarningSoft
}

@Composable
fun WaChip(m: WaMessage) {
    val (fg, bg) = waColors(m.status)
    Text(when (m.status) { "manual" -> "Opened by hand"; "pending" -> "Not sent"; else -> m.status.replaceFirstChar { it.uppercase() } },
        color = fg, style = MaterialTheme.typography.labelMedium, maxLines = 1,
        modifier = Modifier.background(bg, RoundedCornerShape(50)).padding(horizontal = 10.dp, vertical = 3.dp))
}

/** One line explaining the state; never claims "sent" unless the server says so. */
fun waExplain(m: WaMessage): String = when (m.status) {
    "sent" -> "Sent by WhatsApp" + (m.sentAt?.let { " on ${dateTime(it)}" } ?: "") + "."
    "delivered" -> "Delivered to the owner's WhatsApp."
    "read" -> "Delivered and read."
    "manual" -> "WhatsApp was opened on your phone with this message. It is delivered only if you pressed Send there."
    "failed" -> "NOT sent: " + (m.error ?: "WhatsApp refused it.")
    else -> "NOT sent yet" + (m.error?.let { ": $it" } ?: ".")
}

/**
 * Status, reason, Retry and "Open in WhatsApp" for one message. [onChanged] gets the updated message.
 * Retry asks the server to send it again; it is not offered for a message that was already sent.
 */
@Composable
fun WaActions(api: AdminApi, m: WaMessage, onChanged: (WaMessage, String) -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    fun run(block: suspend () -> Pair<String, WaMessage>) {
        if (busy) return
        busy = true
        scope.launch {
            try { val (msg, r) = block(); onChanged(r, msg) } catch (e: ApiException) { onChanged(m, e.message) } finally { busy = false }
        }
    }
    if (m.canRetry) Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        ActionTile(if (busy) "Sending…" else "Retry", Icons.Filled.Refresh, C.Brand, Modifier.weight(1f).testTag("wa_retry"), enabled = !busy) { run { api.waRetry(m.id) } }
        ActionTile("Open in WhatsApp", Icons.AutoMirrored.Filled.Send, C.Teal, Modifier.weight(1f).testTag("wa_open"), enabled = !busy) {
            if (whatsapp(ctx, m.phone, m.body)) run { api.waManual(m.id) } else onChanged(m, "WhatsApp could not be opened on this phone. Nothing was sent.")
        }
    }
}

/** Card used on Owner details and Payment details. */
@Composable
fun WaStatusCard(api: AdminApi, title: String, m: WaMessage, onChanged: (WaMessage, String) -> Unit) {
    AppCard(Modifier.testTag("wa_card")) {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row { Text(title, style = MaterialTheme.typography.titleSmall, color = C.BrandDark, modifier = Modifier.weight(1f)); WaChip(m) }
            InfoRow("To", m.phone)
            Text(waExplain(m), color = waColors(m.status).first, style = MaterialTheme.typography.bodyMedium)
            if (m.attempts > 1) SmallText("Tried ${m.attempts} times.")
            WaActions(api, m, onChanged)
        }
    }
}

@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
/** Shown right after an owner is approved: the approval is done; this is only the message's result. */
@Composable
fun WaResultDialog(title: String, intro: String, api: AdminApi, initial: WaMessage?, onDone: () -> Unit) {
    var m by remember { mutableStateOf(initial) }
    var note by remember { mutableStateOf<String?>(null) }
    AlertDialog(onDismissRequest = {}, containerColor = Color.White, title = { Text(title) },
        text = {
            // a dialog is its own window: its test tags need their own flag (no effect for users)
            Column(Modifier.semantics { testTagsAsResourceId = true }, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(intro, color = C.Muted, style = MaterialTheme.typography.bodyMedium)
                val cur = m
                if (cur == null) {
                    Text("WhatsApp message: NOT sent (the server could not create it). The approval is not affected.", color = C.Danger,
                        style = MaterialTheme.typography.bodyMedium)
                } else {
                    val (fg, _) = waColors(cur.status)
                    Row { Text("WhatsApp to ${cur.phone}", style = MaterialTheme.typography.labelLarge, modifier = Modifier.weight(1f)); WaChip(cur) }
                    Text(waExplain(cur), color = fg, style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.fillMaxWidth().background(fg.copy(alpha = .10f), RoundedCornerShape(10.dp)).padding(10.dp).testTag("wa_status"))
                    WaActions(api, cur) { r, msg -> m = r; note = msg }
                }
                note?.let { SmallText(it) }
            }
        },
        confirmButton = { Button(onClick = onDone, modifier = Modifier.testTag("wa_done")) { Text("Done") } })
}

/** Text added to the snackbar after an approval. */
fun waShort(m: WaMessage?): String = when {
    m == null -> " WhatsApp message not sent."
    m.isSent -> " WhatsApp message sent."
    m.status == "failed" -> " WhatsApp message FAILED — retry it below."
    else -> " WhatsApp message not sent yet — see below."
}
