package io.github.design_nexus.nexus.ui.pages

import android.view.KeyEvent
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import io.github.design_nexus.nexus.media.ProviderStatus
import io.github.design_nexus.nexus.plex.PlexPin
import io.github.design_nexus.nexus.plex.PlexServer
import io.github.design_nexus.nexus.ui.BOLD
import io.github.design_nexus.nexus.ui.MATCH
import io.github.design_nexus.nexus.ui.MEDIUM
import io.github.design_nexus.nexus.ui.MenuPanel
import io.github.design_nexus.nexus.ui.PillButton
import io.github.design_nexus.nexus.ui.WRAP
import io.github.design_nexus.nexus.ui.alpha
import io.github.design_nexus.nexus.ui.dp
import io.github.design_nexus.nexus.ui.hlinear
import io.github.design_nexus.nexus.ui.llp
import io.github.design_nexus.nexus.ui.rounded
import io.github.design_nexus.nexus.ui.text
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

internal fun SettingsPage.renderSources() {
    heading("Sources", "Connect Plex for your library and Seerr for discovery and requests. Credentials stay encrypted on this TV.")

    val plex = a.app.plex
    val ps = plex.session
    group("Plex")
    sectionCard {
        when (val st = plex.status.value) {
            is ProviderStatus.Online -> infoRow("Connected to ${st.serverName}", "${ps?.userName?.let { "Signed in as $it · " } ?: ""}via ${st.address}")
            is ProviderStatus.Offline -> infoRow("${st.serverName} is unreachable", st.reason)
            ProviderStatus.Connecting -> infoRow("Connecting to ${ps?.serverName ?: "Plex"}…")
            ProviderStatus.Unconfigured -> infoRow("Not signed in", "Your apps work without Plex")
        }
        if (ps == null || ps.accountToken == null) {
            action("Sign in with a code", "Enter a code at plex.tv/link on your phone or computer") { startPin() }
        }
        if (ps?.accountToken != null) {
            action("Choose another server", null) { a.scope.launch { listServers(ps.accountToken!!) } }
        }
        action("Add a server by address", "For a server your account can't list, with its token") { manualServer() }
        if (ps != null) {
            action("Refresh the library now") {
                a.app.home.clear()
                a.app.markMediaDirty()
                a.toast("Home will reload from the server")
                a.showRoot("home", true)
            }
            action("Sign out", "Removes the tokens and cached library from this TV") {
                a.app.plex.signOut()
                a.app.home.clear()
                a.app.markMediaDirty()
                renderBody(keepFocus = true)
            }
        }
    }

    val seerr = a.app.seerr
    val ss = seerr.session
    group("Seerr")
    sectionCard {
        when (val st = seerr.status.value) {
            is ProviderStatus.Online -> infoRow("Connected (${st.serverName})", "${ss?.displayName?.let { "Signed in as $it · " } ?: ""}${st.address}")
            is ProviderStatus.Offline -> infoRow("Seerr is unreachable", st.reason)
            ProviderStatus.Connecting -> infoRow("Connecting to Seerr…", ss?.serverUrl)
            ProviderStatus.Unconfigured -> infoRow("Not configured", "Add your Seerr server below to enable the Discover tab")
        }
        val currentUrl = ss?.serverUrl
        if (currentUrl != null) {
            action("Server URL", "Local IP, HTTPS, or Tailscale hostname", currentUrl) { seerrServerUrlForm(currentUrl) }
            action("Test Connection", "Verify reachability without changing credentials") {
                a.scope.launch {
                    runCatching { seerr.testConnection(currentUrl) }
                        .onSuccess { a.toast("Connected to Seerr ${it.version}") }
                        .onFailure { a.toast(it.message ?: "Could not reach Seerr") }
                }
            }
        }
        val plexToken = a.app.plex.session?.accountToken
        if (plexToken != null) {
            action(
                if (ss != null) "Re-authenticate with Plex" else "Sign in with Plex",
                "Uses your linked Plex account (recommended for shared TVs)",
            ) {
                seerrPlexSignInForm(currentUrl ?: "", plexToken)
            }
        }
        action(
            if (ss != null) "Switch to Seerr local account" else "Sign in with Seerr account",
            "Email or username and password",
        ) {
            seerrLocalSignInForm(currentUrl ?: "")
        }
        action(
            "Sign in with scoped API key",
            "Fallback only — avoid unrestricted admin API keys on a shared TV",
        ) {
            seerrApiKeyForm(currentUrl ?: "")
        }
        if (ss != null) {
            action("Disconnect Seerr", "Clears Seerr credentials and hides the Discover tab") {
                a.scope.launch {
                    seerr.disconnect()
                    a.syncSeerrTab()
                    renderBody()
                    focusBody()
                    a.toast("Seerr disconnected")
                }
            }
        }
    }
}

private fun SettingsPage.startPin() {
    clearBody()
    heading("Sign in to Plex")
    val code = a.text(46f, p.text, BOLD, s = "····").apply { letterSpacing = 0.3f }
    val steps = a.text(14f, p.sub1, lines = 4, s = "On your phone or computer, go to plex.tv/link and enter this code:")
    val wait = a.text(12f, p.sub0, lines = 2, s = "Getting a code…")
    body.addView(steps, llp(MATCH, WRAP) { setMargins(a.dp(14), a.dp(6), a.dp(14), a.dp(14)) })
    body.addView(code, llp(WRAP, WRAP) { setMargins(a.dp(14), 0, 0, a.dp(14)) })
    body.addView(wait, llp(MATCH, WRAP) { setMargins(a.dp(14), 0, a.dp(14), a.dp(14)) })
    val cancel = PillButton(a, p, "Cancel")
    cancel.trapBodyKeys()
    cancel.setOnClickListener { renderBody(); focusBody() }
    body.addView(cancel, llp(WRAP, a.dp(38)) { setMargins(a.dp(14), 0, 0, 0) })
    cancel.requestFocus()
    pinJob = a.scope.launch {
        val pin: PlexPin = try {
            a.app.plex.createPin()
        } catch (_: Exception) {
            wait.text = "plex.tv couldn't be reached. Check the network and try again."
            return@launch
        }
        code.text = pin.code
        wait.text = "Waiting for you to sign in · the code works for ${pin.expiresInSec / 60} minutes"
        val end = System.currentTimeMillis() + pin.expiresInSec * 1000L
        while (System.currentTimeMillis() < end) {
            delay(2000)
            val token = runCatching { a.app.plex.checkPin(pin) }.getOrNull() ?: continue
            wait.text = "Signed in. Finding your servers…"
            listServers(token)
            return@launch
        }
        wait.text = "The code expired. Choose Cancel and try again."
    }
}

private suspend fun SettingsPage.listServers(token: String) {
    val servers: List<PlexServer> = try {
        a.app.plex.servers(token)
    } catch (_: Exception) {
        a.toast("Your servers couldn't be listed"); return
    }
    if (servers.isEmpty()) {
        a.toast("This account has no servers"); return
    }
    a.showMenu(
        "Choose a server",
        "Nexus prefers a local connection and falls back to remote",
        servers.map { s ->
            val local = s.connections.any { it.local }
            MenuPanel.Item(s.name, (if (s.owned) "Owned" else "Shared") + if (local) " · local" else " · remote") {
                a.scope.launch {
                    a.toast("Connecting to ${s.name}…")
                    runCatching { a.app.plex.choose(s, token) }
                        .onSuccess {
                            a.app.home.clear()
                            a.app.markMediaDirty()
                            renderBody()
                            focusBody()
                            a.toast("Connected to $it")
                        }
                        .onFailure { a.toast(it.message ?: "${s.name} can't be reached") }
                }
            }
        },
    )
}

private fun SettingsPage.manualServer() {
    clearBody()
    heading("Add a server by address", "The address and an X-Plex-Token for that server.")
    fun field(hint: String): EditText = EditText(a).apply {
        this.hint = hint; textSize = 15f; setTextColor(p.text); setHintTextColor(p.sub0); isSingleLine = true
        imeOptions = EditorInfo.IME_ACTION_NEXT
        background = rounded(alpha(p.o0, 0.2f), a.dp(10).toFloat())
        setPadding(a.dp(14), 0, a.dp(14), 0)
        setOnFocusChangeListener { _, f -> background = rounded(alpha(p.o0, 0.2f), a.dp(10).toFloat(), if (f) a.dp(2) else 0, p.accent) }
        trapBodyKeys()
    }
    val addr = field("192.168.1.20:32400").apply { id = View.generateViewId() }
    val token = field("Token").apply { id = View.generateViewId() }
    body.addView(addr, llp(MATCH, a.dp(44)) { setMargins(a.dp(14), a.dp(6), a.dp(14), a.dp(10)) })
    body.addView(token, llp(MATCH, a.dp(44)) { setMargins(a.dp(14), 0, a.dp(14), a.dp(14)) })
    val connect = PillButton(a, p, "Connect", primary = true)
    val cancel = PillButton(a, p, "Cancel")
    addFormButtonRow(connect, cancel, token)
    cancel.setOnClickListener { renderBody(); focusBody() }
    connect.setOnClickListener {
        a.scope.launch {
            runCatching { a.app.plex.connectManual(addr.text.toString(), token.text.toString().trim()) }
                .onSuccess {
                    a.app.home.clear()
                    a.app.markMediaDirty()
                    renderBody()
                    focusBody()
                    a.toast("Connected to $it")
                }
                .onFailure { a.toast(it.message ?: "That server couldn't be reached") }
        }
    }
    addr.requestFocus()
}

private fun SettingsPage.seerrUrlField(initial: String): EditText = EditText(a).apply {
    setText(initial)
    hint = "http://192.168.1.20:5055 or https://seerr.ts.net"
    setTextColor(p.text); setHintTextColor(p.sub0); textSize = 15f; typeface = MEDIUM; isSingleLine = true
    background = rounded(alpha(p.o0, 0.22f), a.dp(10).toFloat()); setPadding(a.dp(14), a.dp(10), a.dp(14), a.dp(10))
    trapBodyKeys()
}

private fun SettingsPage.seerrInputField(hintText: String, password: Boolean = false): EditText = EditText(a).apply {
    hint = hintText
    if (password) inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD
    setTextColor(p.text); setHintTextColor(p.sub0); textSize = 15f; typeface = MEDIUM; isSingleLine = true
    background = rounded(alpha(p.o0, 0.22f), a.dp(10).toFloat()); setPadding(a.dp(14), a.dp(10), a.dp(14), a.dp(10))
    trapBodyKeys()
}

private fun SettingsPage.addFormButtonRow(primary: PillButton, secondary: PillButton, above: View) {
    val row = hlinear(a)
    primary.id = View.generateViewId()
    secondary.id = View.generateViewId()
    above.nextFocusDownId = primary.id
    primary.nextFocusUpId = above.id
    secondary.nextFocusUpId = above.id
    primary.trapBodyKeys { code, _ ->
        if (code == KeyEvent.KEYCODE_DPAD_RIGHT) { secondary.requestFocus(); true } else false
    }
    secondary.trapBodyKeys { code, _ ->
        when (code) {
            KeyEvent.KEYCODE_DPAD_LEFT -> { primary.requestFocus(); true }
            KeyEvent.KEYCODE_DPAD_RIGHT -> true
            else -> false
        }
    }
    row.addView(primary, llp(WRAP, a.dp(38)) { setMargins(a.dp(14), 0, a.dp(10), 0) })
    row.addView(secondary, llp(WRAP, a.dp(38)))
    body.addView(row)
}

private fun SettingsPage.seerrServerUrlForm(initial: String) {
    clearBody()
    heading("Seerr Server URL", "Enter your Seerr server address (LAN IP, HTTPS, or Tailscale hostname).")
    val urlField = seerrUrlField(initial).apply { id = View.generateViewId() }
    body.addView(urlField, llp(a.dp(520), WRAP) { setMargins(a.dp(14), a.dp(8), 0, a.dp(14)) })
    val test = PillButton(a, p, "Test Connection", primary = true)
    val back = PillButton(a, p, "Back")
    addFormButtonRow(test, back, urlField)
    back.setOnClickListener { renderBody(); focusBody() }
    test.setOnClickListener {
        a.scope.launch {
            runCatching { a.app.seerr.testConnection(urlField.text.toString()) }
                .onSuccess { a.toast("Reachable: Seerr ${it.version}") }
                .onFailure { a.toast(it.message ?: "Could not reach Seerr") }
        }
    }
    urlField.requestFocus()
}

private fun SettingsPage.seerrPlexSignInForm(initialUrl: String, plexToken: String) {
    clearBody()
    heading("Sign in to Seerr with Plex", "Uses your existing Plex account token to create a scoped Seerr session.")
    val urlField = seerrUrlField(initialUrl).apply { id = View.generateViewId() }
    body.addView(urlField, llp(a.dp(520), WRAP) { setMargins(a.dp(14), a.dp(8), 0, a.dp(14)) })
    val go = PillButton(a, p, "Connect", primary = true)
    val cancel = PillButton(a, p, "Cancel")
    addFormButtonRow(go, cancel, urlField)
    cancel.setOnClickListener { renderBody(); focusBody() }
    go.setOnClickListener {
        a.scope.launch {
            runCatching { a.app.seerr.signInWithPlex(urlField.text.toString(), plexToken) }
                .onSuccess {
                    a.syncSeerrTab()
                    a.toast("Connected to Seerr as ${it.displayName}")
                    renderBody()
                    focusBody()
                }
                .onFailure { a.toast(it.message ?: "Seerr Plex sign-in failed") }
        }
    }
    urlField.requestFocus()
}

private fun SettingsPage.seerrLocalSignInForm(initialUrl: String) {
    clearBody()
    heading("Sign in with Seerr Account", "Credentials are used once to obtain a session cookie and are never stored.")
    val urlField = seerrUrlField(initialUrl)
    val emailField = seerrInputField("Email or username")
    val passField = seerrInputField("Password", password = true).apply { id = View.generateViewId() }
    body.addView(urlField, llp(a.dp(520), WRAP) { setMargins(a.dp(14), a.dp(8), 0, a.dp(10)) })
    body.addView(emailField, llp(a.dp(520), WRAP) { setMargins(a.dp(14), 0, 0, a.dp(10)) })
    body.addView(passField, llp(a.dp(520), WRAP) { setMargins(a.dp(14), 0, 0, a.dp(14)) })
    val go = PillButton(a, p, "Sign in", primary = true)
    val cancel = PillButton(a, p, "Cancel")
    addFormButtonRow(go, cancel, passField)
    cancel.setOnClickListener { renderBody(); focusBody() }
    go.setOnClickListener {
        a.scope.launch {
            runCatching {
                a.app.seerr.signInLocal(
                    urlField.text.toString(),
                    emailField.text.toString(),
                    passField.text.toString(),
                )
            }.onSuccess {
                a.syncSeerrTab()
                a.toast("Connected to Seerr as ${it.displayName}")
                renderBody()
                focusBody()
            }.onFailure { a.toast(it.message ?: "Sign-in failed") }
        }
    }
    urlField.requestFocus()
}

private fun SettingsPage.seerrApiKeyForm(initialUrl: String) {
    clearBody()
    heading("Seerr API Key (Scoped)", "Avoid unrestricted admin API keys on a shared TV. Prefer Plex or local user login when possible.")
    val urlField = seerrUrlField(initialUrl)
    val keyField = seerrInputField("API key", password = true).apply { id = View.generateViewId() }
    body.addView(urlField, llp(a.dp(520), WRAP) { setMargins(a.dp(14), a.dp(8), 0, a.dp(10)) })
    body.addView(keyField, llp(a.dp(520), WRAP) { setMargins(a.dp(14), 0, 0, a.dp(14)) })
    val go = PillButton(a, p, "Connect", primary = true)
    val cancel = PillButton(a, p, "Cancel")
    addFormButtonRow(go, cancel, keyField)
    cancel.setOnClickListener { renderBody(); focusBody() }
    go.setOnClickListener {
        a.scope.launch {
            runCatching { a.app.seerr.signInWithApiKey(urlField.text.toString(), keyField.text.toString()) }
                .onSuccess {
                    a.syncSeerrTab()
                    a.toast("Connected to Seerr")
                    renderBody()
                    focusBody()
                }
                .onFailure { a.toast(it.message ?: "API key connection failed") }
        }
    }
    urlField.requestFocus()
}
