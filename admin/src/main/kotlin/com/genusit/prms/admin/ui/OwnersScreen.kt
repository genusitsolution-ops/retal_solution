package com.genusit.prms.admin.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.foundation.background
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Sms
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.Email
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Storefront
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavHostController

@Composable
fun OwnersScreen(nav: NavHostController) {
    val api = appApi(); val session = appSession()
    var filter by rememberSaveable { mutableStateOf("") }
    var typed by rememberSaveable { mutableStateOf("") }
    var query by rememberSaveable { mutableStateOf("") }
    val vm = viewModel(key = "owners-$filter-$query") { ScreenModel(session) { api.owners(query, filter) } }
    val state by vm.state.collectAsStateWithLifecycle()
    Messages(vm.messages)
    LaunchedEffect(Unit) { vm.load(showSpinner = false) }
    val counts = (state as? Load.Data)?.value?.counts.orEmpty()

    Page("Owners", subtitle = "Registered property owners", onRefresh = { vm.load(showSpinner = false) }, header = {
        Column(Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            SearchBox(typed, { typed = it }, query, { query = it; typed = it }, "Search name, username, phone, email")
            Chips(listOf("" to "All (${counts["all"] ?: 0})", "active" to "Active (${counts["active"] ?: 0})",
                "inactive" to "Inactive (${counts["inactive"] ?: 0})", "suspended" to "Suspended (${counts["suspended"] ?: 0})"), filter) { filter = it }
        }
    }) {
        when (val s = state) {
            is Load.Data -> {
                if (s.value.owners.isEmpty()) item { Empty("No owner found.") }
                s.value.owners.forEach { o ->
                    item(key = o.id) {
                        AppCard(onClick = { nav.navigate("owner/${o.id}") }, padding = 14) {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                PersonRow(o.fullName, "@${o.username}" + (o.businessName?.takeIf { it.isNotBlank() }?.let { " · $it" } ?: "")) {
                                    StatusChip(if (o.signupStatus == "pending") "pending" else o.status, if (o.signupStatus == "pending") "Awaiting approval" else null)
                                }
                                listOfNotNull(o.phone?.takeIf { it.isNotBlank() }, o.email?.takeIf { it.isNotBlank() }).joinToString(" · ").takeIf { it.isNotBlank() }?.let { SmallText(it) }
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Tag(o.packageName ?: "No plan")
                                    Tag("${o.properties} properties", C.BrandDark, C.Bg)
                                    Tag("${o.tenants} tenants", C.BrandDark, C.Bg)
                                    if (o.isVendor) Tag("Vendor", C.Teal, C.TealSoft)
                                }
                                SmallText("Joined ${date(o.createdAt)}")
                            }
                        }
                    }
                }
            }
            else -> item { LoadContent(s, { vm.load() }) {} }
        }
    }
}

@Composable
fun OwnerDetailScreen(nav: NavHostController, id: Int) {
    val api = appApi(); val session = appSession()
    val ctx = LocalContext.current
    val vm = viewModel(key = "owner-$id") { ScreenModel(session) { api.owner(id) } }
    val state by vm.state.collectAsStateWithLifecycle()
    val busy by vm.busy.collectAsStateWithLifecycle()
    var changeStatus by remember { mutableStateOf(false) }
    var askReset by remember { mutableStateOf(false) }
    var resetDone by remember { mutableStateOf<ResetDone?>(null) }
    Messages(vm.messages)
    val o = (state as? Load.Data)?.value
    var waNote by remember { mutableStateOf<String?>(null) }
    val snack = LocalSnack.current
    LaunchedEffect(waNote) { waNote?.let { snack.showSnackbar(it); waNote = null } }

    if (askReset && o != null) {
        FormDialog("Reset password of ${o.fullName}", listOf(Field("password", "New password", keyboard = KeyboardType.Password,
            hint = "8+ characters, letters and numbers")), "Reset password", danger = true,
            intro = "The owner is signed out on every device and must choose a new password at the next sign-in. " +
                "The current password is never shown. You can send the new one to the owner's mobile after this.",
            options = Triple("New password", "generate", listOf("generate" to "Generate secure", "set" to "Type one")),
            requiredWhen = mapOf("password" to setOf("set")), visibleWhen = mapOf("password" to setOf("set")),
            onSubmit = { v ->
                val typed = if (v["_choice"] == "set") v["password"].orEmpty() else ""
                vm.act({
                    val (m, r) = api.resetOwnerPassword(o.id, typed)
                    resetDone = ResetDone(o.fullName, r.phone ?: o.phone, r.password ?: typed)
                    m
                })
            }, onDismiss = { askReset = false })
    }
    resetDone?.let { r -> OwnerResetDialog(r) { resetDone = null } }

    if (changeStatus && o != null) {
        FormDialog("Change status of ${o.fullName}", emptyList(), "Save",
            intro = "Inactive or Suspended owners are signed out at once and cannot sign in until made Active again. When they try, they see a message asking them to contact you.",
            options = Triple("Status", o.status, listOf("active" to "Active", "inactive" to "Inactive", "suspended" to "Suspended")),
            onSubmit = { v -> val st = v["_choice"]!!; if (st != o.status) vm.act({ api.setOwnerStatus(o.id, st) }) }, onDismiss = { changeStatus = false })
    }

    Page(o?.fullName ?: "Owner", nav, subtitle = o?.let { "@" + it.username }, onRefresh = { vm.load(showSpinner = false) }) {
        when (val s = state) {
            is Load.Data -> {
                val d = s.value
                item {
                    AppCard {
                        Column {
                            PersonRow(d.fullName, "@${d.username}") {
                                StatusChip(if (d.signupStatus == "pending") "pending" else d.status, if (d.signupStatus == "pending") "Awaiting approval" else null)
                            }
                            Spacer(Modifier.height(8.dp))
                            InfoRow("Business", d.businessName)
                            InfoRow("Phone", d.phone)
                            InfoRow("Email", d.email)
                            InfoRow("Address", d.address)
                            InfoRow("Joined", date(d.createdAt))
                            InfoRow("Last sign-in", dateTime(d.lastLogin))
                            InfoRow("Referral code", d.referralCode)
                            if (d.mustChangePassword) InfoRow("Password", "Temporary — reset by you, not changed yet", C.Warning)
                            ActionRow {
                                d.phone?.takeIf { it.isNotBlank() }?.let { p -> ActionTile("Call", Icons.Filled.Call, C.Success, Modifier.weight(1f)) { dial(ctx, p) } }
                                d.phone?.takeIf { it.isNotBlank() }?.let { p -> ActionTile("WhatsApp", Icons.AutoMirrored.Filled.Send, C.Teal, Modifier.weight(1f)) { whatsapp(ctx, p) } }
                                d.email?.takeIf { it.isNotBlank() }?.let { e -> ActionTile("Email", Icons.Filled.Email, C.Info, Modifier.weight(1f)) { email(ctx, e) } }
                            }
                            ActionRow {
                                if (d.signupStatus == "pending") SmallText("Waiting for approval — approve or reject it under Approvals.", C.Warning)
                                else androidx.compose.material3.Button(onClick = { changeStatus = true }, enabled = !busy, modifier = Modifier.fillMaxWidth(),
                                    shape = androidx.compose.foundation.shape.RoundedCornerShape(12.dp)) { Text("Change account status") }
                            }
                            if (d.signupStatus != "pending") ActionRow {
                                RedOutlineButton("Reset password", enabled = !busy, modifier = Modifier.fillMaxWidth()) { askReset = true }
                            }
                        }
                    }
                }
                // 1.3.0: account-activation WhatsApp message
                d.whatsappActivation?.let { w -> item(key = "wa") {
                    WaStatusCard(api, "WhatsApp activation message", w) { _, m -> waNote = m; vm.load(showSpinner = false) }
                } }
                if (d.whatsappActivation == null && d.signup?.status == "approved" && d.status == "active") item(key = "wa") {
                    AppCard {
                        Column {
                            SectionTitle("WhatsApp activation message")
                            SmallText("No activation message was made for this owner (approved before this feature).")
                            ActionRow { androidx.compose.material3.OutlinedButton(onClick = { vm.act({ api.waNotify("owner_approved", d.id).first }) }, enabled = !busy) { Text("Send activation message") } }
                        }
                    }
                }
                item {
                    AppCard {
                        Column {
                            SectionTitle("Subscription")
                            InfoRow("Plan", d.subscription.packageName ?: d.packageName)
                            InfoRow("State", when (d.subscription.state) {
                                    "active" -> "Active"; "trial" -> "Free trial"; "grace" -> "Grace period (expired, short extra time)"
                                    "expired" -> "Expired"; "none" -> "No active plan"; else -> d.subscription.state.replaceFirstChar { it.uppercase() }
                                },
                                statusColors(if (d.subscription.restricted) "expired" else "active").first)
                            InfoRow("Valid until", date(d.subscription.endDate) + if (d.subscription.endDate != null) " · ${d.subscription.daysLeft} days left" else "")
                            InfoRow("Usage", "${d.properties} properties · ${d.tenants} tenants · ${d.employees} employees")
                        }
                    }
                }
                d.signup?.let { sg -> item {
                    AppCard {
                        Column {
                            SectionTitle("App registration")
                            InfoRow("Status", sg.status.replaceFirstChar { it.uppercase() })
                            InfoRow("Mode", if (sg.mode == "instant") "Active immediately" else "After approval")
                            InfoRow("Registered", dateTime(sg.createdAt))
                            InfoRow("Code used", sg.referralCode)
                            if (!sg.notes.isNullOrBlank()) InfoRow("Notes", sg.notes)
                        }
                    }
                } }
                d.referredBy?.let { r -> item {
                    AppCard(onClick = { nav.navigate("owner/${r.ownerId}") }) {
                        Column { SectionTitle("Referred by"); InfoRow("Owner", r.name, C.Brand, bold = true); InfoRow("Date", date(r.date)); InfoRow("Referral", r.status) }
                    }
                } }
                d.vendor?.let { v -> item {
                    AppCard {
                        Column {
                            SectionTitle("Vendor (owner account)")
                            run {
                                InfoRow("Status", v.status.replaceFirstChar { it.uppercase() }, statusColors(v.status).first, bold = true)
                                InfoRow("Commission", pct(v.commissionPercent))
                                InfoRow("Referrals", v.totals.referrals.toString())
                                InfoRow("Earned", money(v.totals.total))
                                InfoRow("Pending / approved", money(v.totals.pending) + " / " + money(v.totals.approved))
                                InfoRow("Paid", money(v.totals.paid), C.Success)
                                ActionRow { androidx.compose.material3.Button(onClick = { nav.navigate("vendor/${v.id}") }) { Text("Open vendor") } }
                            }
                        }
                    }
                } }
                if (d.recentPayments.isNotEmpty()) {
                    item { SectionTitle("Recent payments") }
                    d.recentPayments.forEach { p ->
                        item(key = "p${p.id}") {
                            AppCard(onClick = { nav.navigate("payment/${p.id}") }, padding = 14) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Column(Modifier.weight(1f)) { Text(p.requestNo ?: "#${p.id}", fontWeight = FontWeight.SemiBold, color = C.Ink); SmallText("UTR ${p.utr ?: "—"} · ${dateTime(p.createdAt)}") }
                                    Column(horizontalAlignment = Alignment.End) { Text(money(p.amount), fontWeight = FontWeight.Bold); StatusChip(p.status) }
                                }
                            }
                        }
                    }
                }
            }
            else -> item { LoadContent(s, { vm.load() }) {} }
        }
    }
}


/** The new password, kept only in memory while the dialog is open (never logged or saved). */
class ResetDone(val name: String, val phone: String?, val password: String)

/** The message the owner receives (sent from the admin's own WhatsApp / SMS; nothing is sent by the server). */
fun ownerResetMessage(password: String) =
    "Dear Owner, your Rental Solution account password has been reset by the administrator. Your temporary password is: $password. " +
        "Please log in using this password and change it immediately after your first login."

/**
 * Shows the reset result and the state of the message to the owner. The app can only open WhatsApp / SMS with the
 * message filled in; it cannot see whether it was sent, so it never says "sent".
 */
@Composable
fun OwnerResetDialog(r: ResetDone, onDone: () -> Unit) {
    val ctx = LocalContext.current
    val msg = ownerResetMessage(r.password)
    // not sent | opened in WhatsApp | opened in SMS | could not open
    var sent by remember { mutableStateOf("none") }
    val phone = r.phone?.takeIf { it.isNotBlank() }
    androidx.compose.material3.AlertDialog(onDismissRequest = {}, containerColor = androidx.compose.ui.graphics.Color.White,
        title = { Text("Password reset") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("${r.name}'s password was changed. They are signed out and must set a new password at the next sign-in.",
                    color = C.Muted, style = androidx.compose.material3.MaterialTheme.typography.bodyMedium)
                AppCard(padding = 12) {
                    Column {
                        Text("Temporary password", color = C.Muted, style = androidx.compose.material3.MaterialTheme.typography.labelMedium)
                        Text(r.password, style = MonoStyle, color = C.Danger)
                        Spacer(Modifier.height(6.dp))
                        Text("Owner's mobile", color = C.Muted, style = androidx.compose.material3.MaterialTheme.typography.labelMedium)
                        Text(phone ?: "— not on the account", style = MonoStyle)
                    }
                }
                val (statusText, statusColor) = when {
                    phone == null -> "Message NOT sent: there is no mobile number on this account. Give the password to the owner yourself." to C.Danger
                    sent == "whatsapp" -> "Message opened in WhatsApp. It is delivered only after you press Send there." to C.Warning
                    sent == "sms" -> "Message opened in your SMS app. It is delivered only after you press Send there." to C.Warning
                    sent == "failed" -> "Message NOT sent: WhatsApp / SMS could not be opened on this phone. Use Copy and send it another way." to C.Danger
                    else -> "Message NOT sent yet. Send it to the owner with WhatsApp or SMS below." to C.Warning
                }
                Text(statusText, color = statusColor, style = androidx.compose.material3.MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.fillMaxWidth().background(statusColor.copy(alpha = .10f), androidx.compose.foundation.shape.RoundedCornerShape(10.dp)).padding(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (phone != null) {
                        ActionTile("WhatsApp", Icons.AutoMirrored.Filled.Send, C.Teal, Modifier.weight(1f)) { sent = if (whatsapp(ctx, phone, msg)) "whatsapp" else "failed" }
                        ActionTile("SMS", Icons.Filled.Sms, C.Info, Modifier.weight(1f)) { sent = if (sms(ctx, phone, msg)) "sms" else "failed" }
                    }
                    ActionTile("Copy", Icons.Filled.ContentCopy, C.Brand, Modifier.weight(1f)) { copyText(ctx, "Message for the owner", msg) }
                }
            }
        },
        confirmButton = { androidx.compose.material3.Button(onClick = onDone) { Text("Done") } })
}
