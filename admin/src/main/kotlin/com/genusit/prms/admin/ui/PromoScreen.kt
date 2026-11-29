package com.genusit.prms.admin.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavHostController
import com.genusit.prms.admin.net.ApiException
import com.genusit.prms.admin.net.RegCheck
import com.genusit.prms.admin.net.WaMessage
import com.genusit.prms.admin.net.WaSettings
import kotlinx.coroutines.launch

/** Country codes offered in the picker; any other code can be typed. */
val CountryCodes = listOf("91" to "India", "965" to "Kuwait", "971" to "UAE", "966" to "Saudi Arabia", "974" to "Qatar", "968" to "Oman",
    "973" to "Bahrain", "977" to "Nepal", "1" to "USA / Canada", "44" to "UK", "61" to "Australia", "65" to "Singapore")

/**
 * Promotional WhatsApp (1.3.0): send the configured promotional message to one number. Separate from owner and
 * payment approvals. The server sends it (approved WhatsApp template), checks consent, opt-outs and duplicates,
 * and keeps the history. No WhatsApp credentials are in the app.
 */
@Composable
fun PromoScreen(nav: NavHostController) {
    val api = appApi(); val session = appSession()
    val snack = LocalSnack.current
    val scope = rememberCoroutineScope()
    var tab by rememberSaveable { mutableStateOf("send") }
    val vm = viewModel(key = "wa-settings") { ScreenModel(session) { api.waSettings() } }
    val state by vm.state.collectAsStateWithLifecycle()
    Messages(vm.messages)
    fun say(m: String) { scope.launch { snack.showSnackbar(m) } }

    Page("Promotional WhatsApp", nav, subtitle = "Send the app and website links", onRefresh = { vm.load(showSpinner = false) }, header = {
        Column(Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp)) {
            Chips(listOf("send" to "Send", "history" to "History", "optouts" to "Opt-outs", "message" to "Message settings"), tab) { tab = it }
        }
    }) {
        when (val s = state) {
            is Load.Data -> when (tab) {
                "send" -> sendTab(s.value, ::say)
                "history" -> item(key = "history") { PromoHistory(::say) }
                "optouts" -> item(key = "optouts") { OptOuts(s.value.countryCode, ::say) }
                else -> item(key = "settings") { PromoSettings(s.value, onSaved = { vm.load(showSpinner = false) }, say = ::say) }
            }
            else -> item { LoadContent(s, { vm.load() }) {} }
        }
    }
}

private fun androidx.compose.foundation.lazy.LazyListScope.sendTab(st: WaSettings, say: (String) -> Unit) {
    if (!st.configured) item(key = "notset") {
        AppCard { SmallText("Automatic WhatsApp sending is not set up on the server yet (website → WhatsApp Settings). Messages are saved as " +
            "“Not sent” and you can open WhatsApp on this phone with the message instead.", C.Warning) }
    }
    item(key = "send") { PromoSend(st, say) }
}

@Composable
private fun PromoSend(st: WaSettings, say: (String) -> Unit) {
    val api = appApi()
    val scope = rememberCoroutineScope()
    var cc by rememberSaveable { mutableStateOf(st.countryCode.ifBlank { "91" }) }
    var number by rememberSaveable { mutableStateOf("") }
    var consent by rememberSaveable { mutableStateOf(false) }
    var check by remember { mutableStateOf<RegCheck?>(null) }
    var checkedFor by remember { mutableStateOf("") }
    var result by remember { mutableStateOf<WaMessage?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var askSend by remember { mutableStateOf(false) }
    var askDuplicate by remember { mutableStateOf<String?>(null) }
    var pickCc by remember { mutableStateOf(false) }
    val key = "$cc|$number"

    fun doCheck() {
        if (number.isBlank()) { check = RegCheck("invalid"); checkedFor = key; return }
        busy = true
        scope.launch {
            try { check = api.waCheck(number.trim(), cc); checkedFor = key; error = null } catch (e: ApiException) { error = e.message } finally { busy = false }
        }
    }
    fun doSend(confirmDuplicate: Boolean) {
        busy = true; error = null
        scope.launch {
            try {
                val (m, r) = api.sendPromo(number.trim(), cc, consent, confirmDuplicate)
                result = r; say(m)
            } catch (e: ApiException) {
                when (e.code) { "DUPLICATE" -> askDuplicate = e.message; else -> error = e.message }
            } finally { busy = false }
        }
    }

    if (askSend) ConfirmDialog("Send promotional message?",
        "Send the promotional WhatsApp message shown below to +$cc ${number.trim()}? Send it only to people who agreed to receive it.",
        "Send", onConfirm = { doSend(false) }, onDismiss = { askSend = false })
    askDuplicate?.let { msg ->
        ConfirmDialog("Already sent recently", "$msg Send it again anyway?", "Send again", onConfirm = { doSend(true) }, onDismiss = { askDuplicate = null })
    }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        AppCard {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SectionTitle("Mobile number")
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box {
                        OutlinedTextField(cc, { v -> cc = v.filter { it.isDigit() }.take(4); result = null }, singleLine = true, label = { Text("Code") },
                            prefix = { Text("+") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            trailingIcon = { IconButton(onClick = { pickCc = true }, modifier = Modifier.testTag("wa_cc_pick")) { Icon(Icons.Filled.ArrowDropDown, "Choose country code") } },
                            modifier = Modifier.width(112.dp).testTag("wa_cc"))
                        DropdownMenu(pickCc, onDismissRequest = { pickCc = false }) {
                            CountryCodes.forEach { (c, n) -> DropdownMenuItem(text = { Text("+$c  $n") }, onClick = { cc = c; pickCc = false; result = null }) }
                        }
                    }
                    Spacer(Modifier.width(8.dp))
                    OutlinedTextField(number, { v -> number = v.filter { it.isDigit() || it == ' ' || it == '-' }.take(16); result = null }, singleLine = true,
                        label = { Text("Mobile number") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                        modifier = Modifier.weight(1f).testTag("wa_number"))
                }
                OutlinedButton(onClick = { doCheck() }, enabled = !busy, modifier = Modifier.fillMaxWidth().testTag("wa_check")) { Text("Check registration") }
                check?.takeIf { checkedFor == key }?.let { RegResult(it) }
            }
        }
        AppCard {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                SectionTitle("Message preview")
                if (st.promoImageUrl.isNotBlank()) SmallText("With the banner image from Message settings.")
                Text(st.preview, style = MaterialTheme.typography.bodyMedium, color = C.Ink,
                    modifier = Modifier.fillMaxWidth().background(Color(0xFFE7F8EE), RoundedCornerShape(12.dp)).padding(12.dp).testTag("wa_preview"))
                if (st.configured) SmallText("WhatsApp sends this as the approved template; the links and support number are filled in from Message settings.")
            }
        }
        AppCard {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.clickable { consent = !consent }.testTag("wa_consent")) {
                    Checkbox(consent, { consent = it })
                    Text("This person agreed to receive promotional WhatsApp messages from Rental Solution.", style = MaterialTheme.typography.bodyMedium)
                }
                SmallText("Numbers on the opt-out list (or that replied STOP) are never sent promotional messages.")
                Button(onClick = { askSend = true }, enabled = !busy && consent && number.isNotBlank(), modifier = Modifier.fillMaxWidth().testTag("wa_send"),
                    shape = RoundedCornerShape(12.dp), colors = ButtonDefaults.buttonColors(containerColor = C.Success)) { Text(if (busy) "Please wait…" else "Send WhatsApp") }
                error?.let { Text(it, color = C.Danger, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.testTag("wa_error")) }
            }
        }
        result?.let { r ->
            WaStatusCard(api, "Delivery status", r) { u, m -> result = u; say(m) }
        }
    }
}

@Composable
private fun RegResult(c: RegCheck) {
    val (title, text, color) = when (c.result) {
        "registered" -> Triple("Already registered", "This number is associated with an existing Rental Solution owner account.", C.Info)
        "not_registered" -> Triple("Not registered", "No matching owner account was found.", C.Success)
        else -> Triple("Invalid number", "The entered mobile number is invalid. Check the country code and number.", C.Danger)
    }
    Column(Modifier.fillMaxWidth().background(color.copy(alpha = .08f), RoundedCornerShape(12.dp)).padding(12.dp).testTag("wa_reg"),
        verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(title, color = color, fontWeight = FontWeight.Bold)
        Text(text, style = MaterialTheme.typography.bodyMedium, color = C.Ink)
        c.owner?.let { o ->
            Spacer(Modifier.height(4.dp))
            InfoRow("Owner", o.name, bold = true)
            InfoRow("Account", o.accountStatus.replaceFirstChar { it.uppercase() }, statusColors(if (o.accountStatus == "awaiting approval") "pending" else o.accountStatus).first)
        }
        if (c.optedOut) Text("This number has opted out of promotional messages.", color = C.Danger, style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
private fun PromoHistory(say: (String) -> Unit) {
    val api = appApi(); val session = appSession()
    var kind by rememberSaveable { mutableStateOf("promo") }
    val vm = viewModel(key = "wa-history-$kind") { ScreenModel(session) { api.waHistory(kind) } }
    val state by vm.state.collectAsStateWithLifecycle()
    Messages(vm.messages)
    LaunchedEffect(Unit) { vm.load(showSpinner = false) }
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Chips(listOf("promo" to "Promotional", "" to "All WhatsApp"), kind) { kind = it }
        when (val s = state) {
            is Load.Data -> {
                if (s.value.messages.isEmpty()) Empty("No message yet.")
                s.value.messages.forEach { m ->
                    AppCard(padding = 14) {
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(m.phone, fontWeight = FontWeight.SemiBold, color = C.Ink, modifier = Modifier.weight(1f)); WaChip(m)
                            }
                            InfoRow("Type", m.kindLabel)
                            if (m.kind == "promo") InfoRow("Registration", when (m.registeredStatus) { "registered" -> "Registered owner"; "not_registered" -> "Not registered"; else -> "—" })
                            InfoRow("Date / time", dateTime(m.createdAt))
                            if (m.status == "failed" || m.status == "pending") SmallText(waExplain(m), waColors(m.status).first)
                            WaActions(api, m) { _, msg -> say(msg); vm.load(showSpinner = false) }
                        }
                    }
                }
            }
            else -> LoadContent(s, { vm.load() }) {}
        }
    }
}

@Composable
private fun OptOuts(defaultCc: String, say: (String) -> Unit) {
    val api = appApi(); val session = appSession()
    val vm = viewModel(key = "wa-optouts") { ScreenModel(session) { api.waOptouts() } }
    val state by vm.state.collectAsStateWithLifecycle()
    val busy by vm.busy.collectAsStateWithLifecycle()
    var add by remember { mutableStateOf(false) }
    var remove by remember { mutableStateOf<String?>(null) }
    Messages(vm.messages)
    if (add) FormDialog("Add to opt-out list", listOf(Field("cc", "Country code", initial = defaultCc, keyboard = KeyboardType.Number, required = true),
        Field("phone", "Mobile number", keyboard = KeyboardType.Phone, required = true), Field("reason", "Reason (optional)", hint = "e.g. Asked not to be contacted")),
        "Add", intro = "This number will never get promotional WhatsApp messages. Activation and payment messages to owners are not affected.",
        onSubmit = { v -> vm.act({ api.waOptout(v["phone"]!!, v["cc"]!!, v["reason"]!!) }) }, onDismiss = { add = false })
    remove?.let { p -> ConfirmDialog("Remove $p?", "Only do this if the person asked to receive promotional messages again.", "Remove",
        onConfirm = { vm.act({ api.waOptin(p, "") }) }, onDismiss = { remove = null }) }
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Button(onClick = { add = true }, enabled = !busy, modifier = Modifier.fillMaxWidth().testTag("wa_optout_add"), shape = RoundedCornerShape(12.dp)) { Text("Add number to opt-out list") }
        when (val s = state) {
            is Load.Data -> {
                if (s.value.optouts.isEmpty()) Empty("No number has opted out.")
                s.value.optouts.forEach { o ->
                    AppCard(padding = 14) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(o.phone, fontWeight = FontWeight.SemiBold, color = C.Ink)
                                SmallText((if (o.source == "reply") "Replied STOP" else o.reason ?: "Added by admin") + " · " + date(o.createdAt))
                            }
                            androidx.compose.material3.TextButton(onClick = { remove = o.phone }, enabled = !busy) { Text("Remove") }
                        }
                    }
                }
            }
            else -> LoadContent(s, { vm.load() }) {}
        }
    }
}

@Composable
private fun PromoSettings(st: WaSettings, onSaved: () -> Unit, say: (String) -> Unit) {
    val api = appApi()
    val scope = rememberCoroutineScope()
    var msg by rememberSaveable { mutableStateOf(st.promoMessage) }
    var play by rememberSaveable { mutableStateOf(st.promoPlayUrl) }
    var web by rememberSaveable { mutableStateOf(st.promoWebsiteUrl) }
    var img by rememberSaveable { mutableStateOf(st.promoImageUrl) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    AppCard {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            SectionTitle("Promotional message")
            SmallText("{play_url}, {website_url} and {support} are replaced with the links below and the Owner Support number.")
            OutlinedTextField(msg, { msg = it.take(1000) }, label = { Text("Message text") }, minLines = 6, modifier = Modifier.fillMaxWidth().testTag("wa_msg"))
            OutlinedTextField(play, { play = it.trim() }, singleLine = true, label = { Text("Google Play Store link") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri), modifier = Modifier.fillMaxWidth().testTag("wa_play"))
            OutlinedTextField(web, { web = it.trim() }, singleLine = true, label = { Text("Website link") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri), modifier = Modifier.fillMaxWidth().testTag("wa_web"))
            OutlinedTextField(img, { img = it.trim() }, singleLine = true, label = { Text("Banner image link (optional)") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri), modifier = Modifier.fillMaxWidth().testTag("wa_img"))
            SmallText("The image is used only if the approved promotional template has an image header.")
            error?.let { Text(it, color = C.Danger, style = MaterialTheme.typography.bodyMedium) }
            Button(onClick = {
                busy = true; error = null
                scope.launch {
                    try { val (m, _) = api.saveWaPromo(msg, play, web, img); say(m); onSaved() } catch (e: ApiException) { error = e.message } finally { busy = false }
                }
            }, enabled = !busy && msg.isNotBlank(), modifier = Modifier.fillMaxWidth().testTag("wa_save"), shape = RoundedCornerShape(12.dp)) { Text("Save") }
        }
    }
}
