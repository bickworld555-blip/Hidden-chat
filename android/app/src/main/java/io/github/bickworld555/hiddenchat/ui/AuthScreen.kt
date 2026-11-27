package io.github.bickworld555.hiddenchat.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.bickworld555.hiddenchat.NativeAuthApi
import io.github.bickworld555.hiddenchat.core.Json
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * The native onboarding screen (Phase 1): create an account or sign in, replacing the WebView's UsernameGate. It calls
 * the same /api/v1/auth availability/register/login endpoints natively (NativeAuthApi) and, on success, hands the
 * server's EXACT result to the
 * WebView engine via [onAuthenticated] (which emits it to App.jsx acceptSession). All key generation, the signed device
 * list and the session setup run in that one audited engine — this screen performs no cryptography.
 *
 * @param onAuthenticated called with the raw JSON of a successful auth reply; returns true if the WebView engine
 *   accepted it (its emitter is wired). The caller then shows the native UI.
 */
@Composable
fun AuthScreen(onAuthenticated: (String) -> Boolean) {
    val scope = rememberCoroutineScope()
    var mode by remember { mutableStateOf("register") } // "register" | "login"

    // register fields
    var username by remember { mutableStateOf("") }
    var dob by remember { mutableStateOf("") } // yyyy-MM-dd
    // login fields
    var identity by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var pinRequired by remember { mutableStateOf(false) }
    var pin by remember { mutableStateOf("") }

    var availabilityValid by remember { mutableStateOf<Boolean?>(null) }
    var availabilityAvailable by remember { mutableStateOf(false) }
    var availabilityReason by remember { mutableStateOf("") }
    var checking by remember { mutableStateOf(false) }
    var submitting by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    var createdId by remember { mutableStateOf<String?>(null) } // set after register → show the ID, then Continue
    var createdRaw by remember { mutableStateOf("") }

    val normalized = username.trim().trimStart('@').lowercase()

    // Debounced username availability (register only), mirroring UsernameGate's 280ms check.
    LaunchedEffect(mode, normalized) {
        availabilityValid = null; availabilityAvailable = false; availabilityReason = ""; error = ""
        if (mode != "register" || normalized.isEmpty()) return@LaunchedEffect
        delay(280)
        checking = true
        val reply = withContext(Dispatchers.IO) { NativeAuthApi.availability(normalized) }
        checking = false
        val body = reply.body
        if (reply.status in 200..299 && body != null) {
            availabilityValid = body["valid"] == true
            availabilityAvailable = body["available"] == true
            availabilityReason = Json.string(body["reason"]) ?: ""
        } else if (reply.status == 0) {
            error = "No connection. Check your internet and try again."
        }
    }

    fun handleReply(reply: NativeAuthApi.Reply) {
        submitting = false
        val body = reply.body
        if (mode == "login" && reply.status == 401 && body?.get("twoStepRequired") == true) {
            pinRequired = true
            if (body["wrongPin"] == true) pin = ""
            error = Json.string(body["error"]) ?: "Enter your two-step verification PIN."
            return
        }
        if (reply.status in 200..299 && body != null) {
            if (mode == "register") {
                val user = Json.map(body["user"])
                createdId = Json.string(user?.get("number")) ?: Json.string(user?.get("id")) ?: ""
                createdRaw = reply.raw
            } else {
                if (!onAuthenticated(reply.raw)) error = "Signing in… one moment." // engine not up yet; onStart retry covers it
            }
            return
        }
        error = Json.string(body?.get("error")) ?: if (reply.status == 0) "No connection. Check your internet and try again." else "Could not continue. Try again."
    }

    fun submit() {
        if (submitting) return
        error = ""
        submitting = true
        scope.launch {
            val reply = withContext(Dispatchers.IO) {
                if (mode == "register") NativeAuthApi.register(normalized, dob, password)
                else NativeAuthApi.login(identity.trim(), password, if (pinRequired) pin else null)
            }
            handleReply(reply)
        }
    }

    val canSubmit = if (mode == "register")
        availabilityValid == true && availabilityAvailable && dob.isNotBlank() && password.length >= 10
    else identity.trim().isNotEmpty() && password.isNotEmpty() && (!pinRequired || Regex("^\\d{6}$").matches(pin))

    // After a successful registration: show the account ID, then Continue hands the session to the engine.
    val id = createdId
    if (id != null) {
        Column(
            modifier = Modifier.fillMaxSize().padding(24.dp).verticalScroll(rememberScrollState()),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Text("ACCOUNT READY", color = MaterialTheme.colorScheme.primary, fontSize = 13.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(10.dp))
            Text("Your account is ready.", color = MaterialTheme.colorScheme.onBackground, fontSize = 22.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(10.dp))
            Text("This is your Hidden Messenger ID. Share it so friends can find you — no phone number needed. You can also sign in with it, so keep it somewhere safe.",
                color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 14.sp)
            Spacer(Modifier.height(18.dp))
            Text("YOUR UNIQUE ID", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
            Text(id, color = MaterialTheme.colorScheme.onBackground, fontSize = 26.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(24.dp))
            Button(onClick = { if (!onAuthenticated(createdRaw)) error = "Starting… one moment." }, modifier = Modifier.fillMaxWidth()) {
                Text("Continue to Hidden Messenger")
            }
            if (error.isNotEmpty()) { Spacer(Modifier.height(10.dp)); Text(error, color = MaterialTheme.colorScheme.error, fontSize = 13.sp) }
        }
        return
    }

    Column(
        modifier = Modifier.fillMaxSize().padding(horizontal = 24.dp).verticalScroll(rememberScrollState()),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Spacer(Modifier.height(48.dp))
        Text("HIDDEN MESSENGER", color = MaterialTheme.colorScheme.onBackground, fontSize = 20.sp, fontWeight = FontWeight.Bold)
        Text("No Email. No Number. Only Privacy.", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 13.sp)
        Spacer(Modifier.height(28.dp))
        Text(if (mode == "register") "Create your account" else "Welcome back",
            color = MaterialTheme.colorScheme.onBackground, fontSize = 22.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(16.dp))

        if (mode == "register") {
            OutlinedTextField(
                value = username, onValueChange = { username = it },
                label = { Text("Your username") }, singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            val hint = when {
                error.isNotEmpty() -> error
                checking -> "Checking availability…"
                availabilityValid == true && availabilityAvailable -> "@$normalized is available"
                availabilityValid == true && !availabilityAvailable -> "@$normalized is already taken. Try another handle."
                availabilityValid == false -> availabilityReason
                else -> "3–24 characters · letters, numbers, underscores"
            }
            Text(hint, color = if (availabilityValid == true && availabilityAvailable) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                fontSize = 12.sp, modifier = Modifier.fillMaxWidth().padding(top = 4.dp, bottom = 8.dp))
            OutlinedTextField(
                value = dob, onValueChange = { dob = it },
                label = { Text("Date of birth (YYYY-MM-DD)") }, singleLine = true,
                placeholder = { Text("2000-01-31") },
                modifier = Modifier.fillMaxWidth(),
            )
        } else {
            OutlinedTextField(
                value = identity, onValueChange = { identity = it; pinRequired = false; pin = "" },
                label = { Text("Username or unique ID") }, singleLine = true,
                placeholder = { Text("@yourname or 10-digit ID") },
                modifier = Modifier.fillMaxWidth(),
            )
        }
        Spacer(Modifier.height(10.dp))
        OutlinedTextField(
            value = password, onValueChange = { password = it },
            label = { Text("Password") }, singleLine = true,
            placeholder = { Text(if (mode == "register") "At least 10 characters" else "Your password") },
            visualTransformation = PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
            modifier = Modifier.fillMaxWidth(),
        )
        if (mode == "login" && pinRequired) {
            Spacer(Modifier.height(10.dp))
            OutlinedTextField(
                value = pin, onValueChange = { pin = it.filter { c -> c.isDigit() }.take(6) },
                label = { Text("Two-step verification PIN") }, singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                modifier = Modifier.fillMaxWidth(),
            )
        }
        Spacer(Modifier.height(18.dp))
        Button(onClick = { submit() }, enabled = canSubmit && !submitting, modifier = Modifier.fillMaxWidth()) {
            if (submitting) CircularProgressIndicator(modifier = Modifier.height(18.dp), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.onPrimary)
            else Text(if (mode == "register") "Create account" else "Sign in")
        }
        if (error.isNotEmpty() && !(mode == "register" && username.isNotEmpty())) {
            Spacer(Modifier.height(8.dp)); Text(error, color = MaterialTheme.colorScheme.error, fontSize = 13.sp)
        }
        Spacer(Modifier.height(8.dp))
        TextButton(onClick = {
            mode = if (mode == "register") "login" else "register"
            error = ""; pinRequired = false; pin = ""; availabilityValid = null
        }) {
            Text(if (mode == "register") "Already have an account? Sign in" else "New here? Create an account")
        }
        Spacer(Modifier.height(24.dp))
    }
}
