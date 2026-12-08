package io.github.design_nexus.nexus.ui.pages

import android.os.Debug
import android.view.KeyEvent
import android.view.View
import android.view.ViewTreeObserver
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import io.github.design_nexus.nexus.BuildConfig
import io.github.design_nexus.nexus.R
import io.github.design_nexus.nexus.core.AmbientSource
import io.github.design_nexus.nexus.core.LauncherConfig
import io.github.design_nexus.nexus.core.RowType
import io.github.design_nexus.nexus.data.AppEntry
import io.github.design_nexus.nexus.data.AppRepository
import io.github.design_nexus.nexus.device.HomeKeyFallbackService
import io.github.design_nexus.nexus.device.TvSystem
import io.github.design_nexus.nexus.ui.BOLD
import io.github.design_nexus.nexus.ui.HomeActivity
import io.github.design_nexus.nexus.ui.MATCH
import io.github.design_nexus.nexus.ui.MenuPanel
import io.github.design_nexus.nexus.ui.Page
import io.github.design_nexus.nexus.ui.Palette
import io.github.design_nexus.nexus.ui.PillButton
import io.github.design_nexus.nexus.ui.SettingRow
import io.github.design_nexus.nexus.ui.WRAP
import io.github.design_nexus.nexus.ui.alpha
import io.github.design_nexus.nexus.ui.dp
import io.github.design_nexus.nexus.ui.flp
import io.github.design_nexus.nexus.ui.llp
import io.github.design_nexus.nexus.ui.rounded
import io.github.design_nexus.nexus.ui.text
import io.github.design_nexus.nexus.ui.vlinear
import kotlinx.coroutines.Job

class SettingsPage(a: HomeActivity, private var section: Section = Section.HOME_APPS) : Page(a) {
    enum class Section(val title: String, val icon: Int) {
        HOME_APPS("Home & Apps", R.drawable.ic_tv),
        ROWS("Content rows", R.drawable.ic_play),
        APPEARANCE("Appearance", R.drawable.ic_image),
        PLAYBACK("Playback", R.drawable.ic_sound),
        SOURCES("Sources", R.drawable.ic_wifi),
        AMBIENT_TV("Ambient & TV", R.drawable.ic_moon),
        ABOUT("About", R.drawable.ic_info),
    }

    internal val p: Palette get() = a.palette
    private val root = FrameLayout(a)
    override val view: View get() = root
    private val navScroll = ScrollView(a).apply { isVerticalScrollBarEnabled = false }
    private val nav = vlinear(a)
    private val navRows = HashMap<Section, SettingRow>()
    private val scroll = ScrollView(a).apply { isVerticalScrollBarEnabled = false; isFillViewport = false }
    internal val body = vlinear(a)
    internal var pinJob: Job? = null
    internal var movingRow: String? = null
    private var clearing = false
    private var lastConfig: LauncherConfig = a.config

    private var focusListener: ViewTreeObserver.OnGlobalFocusChangeListener? = null
    private var focusTree: ViewTreeObserver? = null

    /** Appearance preview (not committed until Apply). */
    internal var previewTheme: String? = null
    internal var previewAccent: String? = null
    internal var restoreFocusTag: Any? = null
    internal var appearancePreviewHost: FrameLayout? = null
    internal var appearanceStatus: TextView? = null
    internal var appearanceHint: TextView? = null
    internal var appearanceApply: PillButton? = null
    internal var appearanceCancel: PillButton? = null
    internal var appearanceAccentLabel: View? = null
    internal var appearanceAccentRow: View? = null
    internal val appearanceCards = LinkedHashMap<String, LinearLayout>()
    internal val appearanceStateLabels = LinkedHashMap<String, TextView>()
    internal val appearanceAccentViews = LinkedHashMap<String, View>()

    fun currentSection(): Section = section

    /** Empties the panel without letting the focus it loses land on another section (which would redraw it mid-clear). */
    internal fun clearBody() {
        clearing = true
        if (body.hasFocus()) navRows[section]?.requestFocus()
        body.removeAllViews()
        appearancePreviewHost = null
        appearanceStatus = null
        appearanceHint = null
        appearanceApply = null
        appearanceCancel = null
        appearanceAccentLabel = null
        appearanceAccentRow = null
        appearanceCards.clear()
        appearanceStateLabels.clear()
        appearanceAccentViews.clear()
        clearing = false
    }

    init {
        val title = a.text(22f, p.text, BOLD, s = "Settings")
        title.contentDescription = "Settings"
        nav.addView(title, llp(WRAP, WRAP) { setMargins(a.dp(14), 0, 0, a.dp(12)) })
        val firstSection = Section.entries.first()
        val lastSection = Section.entries.last()
        for (s in Section.entries) {
            val r = SettingRow(a, p, s.title, iconRes = s.icon)
            r.contentDescription = s.title
            r.active = (s == section)
            r.setOnFocusChangeListener(chain(r.onFocusChangeListener) {
                if (it && !clearing && section != s) {
                    if (section == Section.APPEARANCE) {
                        previewTheme = null
                        previewAccent = null
                    }
                    section = s
                    updateSidebarActive()
                    renderBody()
                }
            })
            r.setOnClickListener { focusBody() }
            r.setOnKeyListener { _, code, e ->
                if (e.action != KeyEvent.ACTION_DOWN) return@setOnKeyListener false
                when (code) {
                    KeyEvent.KEYCODE_DPAD_RIGHT -> { focusBody(); true }
                    KeyEvent.KEYCODE_DPAD_UP -> s == firstSection
                    KeyEvent.KEYCODE_DPAD_DOWN -> s == lastSection
                    else -> false
                }
            }
            navRows[s] = r
            nav.addView(r, llp(MATCH, WRAP) { bottomMargin = a.dp(2) })
        }
        navScroll.addView(nav, FrameLayout.LayoutParams(MATCH, WRAP))
        root.addView(navScroll, flp(a.dp(250), MATCH).apply { setMargins(a.dp(44), a.dp(76), 0, a.dp(24)) })
        body.setPadding(a.dp(20), a.dp(18), a.dp(20), a.dp(40))
        scroll.addView(body, FrameLayout.LayoutParams(MATCH, WRAP))
        scroll.background = rounded(alpha(p.mantle, 0.92f), a.dp(14).toFloat(), a.dp(1), alpha(p.o0, 0.18f))
        root.addView(scroll, flp(MATCH, MATCH).apply { setMargins(a.dp(320), a.dp(80), a.dp(48), a.dp(30)) })
        renderBody()
    }

    private fun updateSidebarActive() {
        for ((s, row) in navRows) row.active = (s == section)
    }

    private fun attachFocusScrollListener() {
        detachFocusScrollListener()
        val listener = ViewTreeObserver.OnGlobalFocusChangeListener { _, focused ->
            if (focused == null || focused === body || focused === scroll || !inBody(focused)) return@OnGlobalFocusChangeListener
            scroll.post {
                if (!focused.isAttachedToWindow || !inBody(focused)) return@post
                val rect = android.graphics.Rect(0, 0, focused.width, focused.height)
                focused.getDrawingRect(rect)
                body.offsetDescendantRectToMyCoords(focused, rect)
                scroll.requestChildRectangleOnScreen(body, rect, false)
            }
        }
        focusListener = listener
        focusTree = scroll.viewTreeObserver
        scroll.viewTreeObserver.addOnGlobalFocusChangeListener(listener)
    }

    private fun detachFocusScrollListener() {
        val listener = focusListener ?: return
        focusTree?.takeIf { it.isAlive }?.removeOnGlobalFocusChangeListener(listener)
        focusListener = null
        focusTree = null
    }

    private fun chain(prev: View.OnFocusChangeListener?, f: (Boolean) -> Unit) = View.OnFocusChangeListener { v, has -> prev?.onFocusChange(v, has); f(has) }

    override fun focusDefault() { navRows[section]?.requestFocus() }

    override fun onShow() {
        a.paintScrim(full = true)
        attachFocusScrollListener()
    }

    override fun onHide() {
        pinJob?.cancel()
        detachFocusScrollListener()
    }

    override fun onBack(): Boolean {
        if (movingRow != null) { movingRow = null; renderBody(); return true }
        if (body.hasFocus()) { navRows[section]?.requestFocus(); return true }
        return false
    }

    override fun onConfigChanged(c: LauncherConfig) {
        val prev = lastConfig
        lastConfig = c
        if (section == Section.APPEARANCE) {
            previewTheme = c.theme
            previewAccent = c.accent
        }
        if (section == Section.SOURCES) return
        // Avoid tearing down the body when only a simple boolean toggle changed in-place.
        if (section == Section.HOME_APPS &&
            prev.hiddenApps == c.hiddenApps &&
            prev.folders == c.folders &&
            prev.favorites == c.favorites &&
            prev.rows == c.rows
        ) return
        if (section == Section.AMBIENT_TV &&
            prev.ambient.idleMinutes == c.ambient.idleMinutes &&
            prev.ambient.source == c.ambient.source
        ) return
        renderBody(keepFocus = true)
    }

    override fun onAppsChanged(apps: List<AppEntry>) {
        if (section == Section.HOME_APPS) renderBody(keepFocus = true)
    }

    internal fun focusBody() {
        firstFocusable(body)?.requestFocus()
    }

    private fun firstFocusable(v: View): View? {
        if (v.isFocusable && v.visibility == View.VISIBLE) return v
        if (v is android.view.ViewGroup) for (i in 0 until v.childCount) firstFocusable(v.getChildAt(i))?.let { return it }
        return null
    }

    // ---------- Building blocks ----------

    internal fun heading(t: String, sub: String? = null) {
        body.addView(a.text(17f, p.text, BOLD, s = t), llp(WRAP, WRAP) { setMargins(a.dp(14), 0, 0, a.dp(4)) })
        if (sub != null) body.addView(a.text(11.5f, p.sub0, lines = 3, s = sub), llp(MATCH, WRAP) { setMargins(a.dp(14), 0, a.dp(14), a.dp(10)) })
    }

    internal fun group(t: String) {
        body.addView(
            a.text(10.5f, p.sub0, BOLD, s = t.uppercase()).apply { letterSpacing = 0.1f },
            llp(WRAP, WRAP) { setMargins(a.dp(14), a.dp(14), 0, a.dp(6)) },
        )
    }

    internal fun sectionCard(block: LinearLayout.() -> Unit): View {
        val card = vlinear(a).apply {
            background = rounded(alpha(p.s0, 0.34f), a.dp(12).toFloat())
            setPadding(a.dp(4), a.dp(4), a.dp(4), a.dp(4))
        }
        card.block()
        body.addView(card, llp(MATCH, WRAP) { bottomMargin = a.dp(4) })
        return card
    }

    /** Leave the body only via Left (or Back) — back to this section's sidebar entry. */
    internal fun leaveBodyToSidebar() {
        navRows[section]?.requestFocus()
    }

    internal fun inBody(v: View?): Boolean {
        var cur: View? = v
        while (cur != null) {
            if (cur === body || cur === scroll) return true
            cur = cur.parent as? View
        }
        return false
    }

    /**
     * Body focus contract: Up/Down never leave the page. Left returns to this section's
     * sidebar row. [also] can handle extra keys (and may consume Right, etc.).
     */
    internal fun View.trapBodyKeys(also: ((code: Int, e: KeyEvent) -> Boolean)? = null) {
        setOnKeyListener { v, code, e ->
            if (e.action != KeyEvent.ACTION_DOWN) return@setOnKeyListener false
            when (code) {
                KeyEvent.KEYCODE_DPAD_LEFT -> {
                    if (also?.invoke(code, e) == true) true
                    else { leaveBodyToSidebar(); true }
                }
                KeyEvent.KEYCODE_DPAD_UP -> {
                    if (also?.invoke(code, e) == true) return@setOnKeyListener true
                    val next = v.focusSearch(View.FOCUS_UP)
                    if (next != null && next !== v && inBody(next)) next.requestFocus()
                    true
                }
                KeyEvent.KEYCODE_DPAD_DOWN -> {
                    if (also?.invoke(code, e) == true) return@setOnKeyListener true
                    val next = v.focusSearch(View.FOCUS_DOWN)
                    if (next != null && next !== v && inBody(next)) next.requestFocus()
                    true
                }
                else -> also?.invoke(code, e) == true
            }
        }
    }

    internal fun LinearLayout.toggle(t: String, d: String?, on: Boolean, tagKey: String? = null, set: (LauncherConfig, Boolean) -> LauncherConfig): SettingRow {
        val r = SettingRow(a, p, t, d).apply {
            this.on = on
            tag = tagKey
        }
        r.setOnClickListener {
            val next = !(r.on ?: false)
            r.on = next
            a.app.config.update { c -> set(c, next) }
        }
        r.trapBodyKeys()
        addView(r, llp(MATCH, WRAP))
        return r
    }

    internal fun LinearLayout.action(t: String, d: String? = null, value: String? = null, tagKey: String? = null, click: () -> Unit): SettingRow {
        val r = SettingRow(a, p, t, d).apply { tag = tagKey }
        value?.let { r.value.text = it }
        r.setOnClickListener { click() }
        r.trapBodyKeys()
        addView(r, llp(MATCH, WRAP))
        return r
    }

    internal fun LinearLayout.infoRow(t: String, d: String? = null, value: String? = null): SettingRow {
        val r = SettingRow(a, p, t, d).apply { readOnly = true }
        value?.let { r.value.text = it }
        addView(r, llp(MATCH, WRAP))
        return r
    }

    internal fun <T> LinearLayout.choice(t: String, d: String?, options: List<Pair<T, String>>, current: T, tagKey: String? = null, set: (T) -> Unit): SettingRow {
        val r = SettingRow(a, p, t, d).apply { tag = tagKey }
        r.value.text = options.firstOrNull { it.first == current }?.second ?: ""
        r.setOnClickListener {
            restoreFocusTag = tagKey
            val i = options.indexOfFirst { it.first == current }
            set(options[(i + 1) % options.size].first)
        }
        r.trapBodyKeys()
        addView(r, llp(MATCH, WRAP))
        return r
    }

    internal fun focusTaggedView(tag: Any) {
        body.findViewWithTag<View>(tag)?.requestFocus()
    }

    internal fun renderBody(keepFocus: Boolean = false) {
        val focusedTag = if (keepFocus && restoreFocusTag == null) {
            body.findFocus()?.tag
        } else null
        val tag = restoreFocusTag ?: focusedTag
        restoreFocusTag = null
        clearBody()
        pinJob?.cancel()
        val c = a.config
        when (section) {
            Section.HOME_APPS -> homeAndApps(c)
            Section.ROWS -> renderRows(c)
            Section.APPEARANCE -> renderAppearance(c)
            Section.PLAYBACK -> playback()
            Section.SOURCES -> renderSources()
            Section.AMBIENT_TV -> ambientAndTv(c)
            Section.ABOUT -> about()
        }
        if (tag != null) {
            body.post { body.findViewWithTag<View>(tag)?.requestFocus() }
        } else if (keepFocus) {
            body.post { focusBody() }
        }
    }

    // ---------- Sections ----------

    private fun homeAndApps(c: LauncherConfig) {
        heading("Home & Apps", "What Home shows, how it starts, and how your apps are organized.")
        group("Home screen")
        sectionCard {
            toggle("Featured hero", "A large backdrop for one title at the top of Home", c.heroEnabled) { x, v -> x.copy(heroEnabled = v) }
            val appsIndex = c.rows.indexOfFirst { it.type == RowType.FAVORITE_APPS }
            val place = when (appsIndex) { 0 -> "Top"; c.rows.lastIndex -> "Bottom"; -1 -> "Off"; else -> "After row $appsIndex" }
            action("Favorite apps", "Where the apps row sits among the media rows", place, tagKey = "fav-apps-pos") {
                restoreFocusTag = "fav-apps-pos"
                a.app.config.update { x ->
                    val i = x.rows.indexOfFirst { it.type == RowType.FAVORITE_APPS }
                    if (i < 0) x else x.moveRow(x.rows[i].id, if (i >= x.rows.lastIndex) -x.rows.size else 1)
                }
            }
            toggle("Clock", null, c.showClock) { x, v -> x.copy(showClock = v) }
            toggle("24-hour clock", null, c.clock24h) { x, v -> x.copy(clock24h = v) }
            toggle("Show server status", "A quiet note when Plex can't be reached", c.showServerStatus) { x, v -> x.copy(showServerStatus = v) }
        }

        group("Apps")
        sectionCard {
            action("Reset favorites", "Back to the suggested streaming apps") {
                a.app.config.update { it.copy(favorites = emptyList()) }
                a.toast("Favorites reset")
            }
            val hidden = a.apps.filter { it.pkg in c.hiddenApps }
            if (hidden.isEmpty()) {
                infoRow("Hidden apps", "Long-press an app in Apps to hide it", "None")
            } else {
                for (h in hidden) {
                    action("Unhide ${h.label}", "Hidden from Home and Apps") {
                        a.app.config.update { it.setHidden(h.pkg, false) }
                    }
                }
            }
            if (c.folders.isEmpty()) {
                infoRow("Folders", "Long-press an app in Apps and choose “Add to a folder”", "None")
            } else {
                for (f in c.folders) {
                    action(f.name, "${f.packages.size} apps", "Remove") {
                        a.app.config.update { x -> x.copy(folders = x.folders.filter { it.id != f.id }) }
                    }
                }
            }
        }
    }

    private fun playback() {
        val prefs = a.app.playbackPrefs
        val bridge = a.app.playback.plexApp
        heading("Playback", "Built-in player defaults and episode transitions.")

        group("Player")
        sectionCard {
            val builtin = SettingRow(a, p, "Play in Nexus", "Gradient player. Turn off to open the Plex app instead.").apply {
                on = prefs.useBuiltIn
                tag = "pb-builtin"
            }
            builtin.setOnClickListener {
                prefs.useBuiltIn = !prefs.useBuiltIn
                restoreFocusTag = "pb-builtin"
                renderBody(keepFocus = true)
            }
            builtin.trapBodyKeys()
            addView(builtin, llp(MATCH, WRAP))

            if (prefs.useBuiltIn) {
                val directPlay = SettingRow(a, p, "Prefer direct play", "Fall back to converting on the server when needed.").apply {
                    on = prefs.preferDirectPlay
                    tag = "pb-directplay"
                }
                directPlay.setOnClickListener {
                    prefs.preferDirectPlay = !prefs.preferDirectPlay
                    directPlay.on = prefs.preferDirectPlay
                }
                directPlay.trapBodyKeys()
                addView(directPlay, llp(MATCH, WRAP))
            } else {
                val direct = SettingRow(a, p, "Open titles directly in Plex", "Experimental deep links into the Plex app.").apply {
                    on = bridge.directLinks
                    tag = "pb-directlinks"
                }
                direct.setOnClickListener {
                    bridge.directLinks = !bridge.directLinks
                    direct.on = bridge.directLinks
                }
                direct.trapBodyKeys()
                addView(direct, llp(MATCH, WRAP))
                if (!bridge.installed) infoRow("The Plex app isn't installed", "Needed when Play in Nexus is turned off")
            }
        }

        group("Binge & Skip")
        sectionCard {
            val autoplay = SettingRow(a, p, "Autoplay next episode", "After credits or the end of an episode.").apply {
                on = prefs.autoplayNext
                tag = "pb-autoplay"
            }
            autoplay.setOnClickListener {
                prefs.autoplayNext = !prefs.autoplayNext
                restoreFocusTag = "pb-autoplay"
                renderBody(keepFocus = true)
            }
            autoplay.trapBodyKeys()
            addView(autoplay, llp(MATCH, WRAP))

            if (prefs.autoplayNext) {
                action("Up Next countdown", "Delay before starting the next episode", "${prefs.upNextDelaySec} s", tagKey = "pb-upnext") {
                    val choices = listOf(5, 10, 15, 20, 30).map { sec ->
                        MenuPanel.Item("$sec seconds") {
                            prefs.upNextDelaySec = sec
                            restoreFocusTag = "pb-upnext"
                            renderBody(keepFocus = true)
                        }
                    }
                    a.showMenu("Up Next countdown", null, choices)
                }
            }

            val skipIntro = SettingRow(a, p, "Auto-skip intros", "Automatically skip intro markers after the countdown.").apply {
                on = prefs.autoSkipIntro
                tag = "pb-skipintro"
            }
            skipIntro.setOnClickListener {
                prefs.autoSkipIntro = !prefs.autoSkipIntro
                restoreFocusTag = "pb-skipintro"
                renderBody(keepFocus = true)
            }
            skipIntro.trapBodyKeys()
            addView(skipIntro, llp(MATCH, WRAP))

            val skipCredits = SettingRow(a, p, "Auto-skip credits", "Automatically skip end credits when Up Next is not shown.").apply {
                on = prefs.autoSkipCredits
                tag = "pb-skipcredits"
            }
            skipCredits.setOnClickListener {
                prefs.autoSkipCredits = !prefs.autoSkipCredits
                restoreFocusTag = "pb-skipcredits"
                renderBody(keepFocus = true)
            }
            skipCredits.trapBodyKeys()
            addView(skipCredits, llp(MATCH, WRAP))

            if (prefs.autoSkipIntro || prefs.autoSkipCredits) {
                val skipDelayLabel = if (prefs.autoSkipDelaySec == 0) "Instant (0s)" else "${prefs.autoSkipDelaySec} s"
                action("Auto-skip countdown", "Delay before skipping intros or credits", skipDelayLabel, tagKey = "pb-skipdelay") {
                    val choices = listOf(0, 3, 5, 10, 15).map { sec ->
                        val label = if (sec == 0) "Instant (0s)" else "$sec seconds"
                        MenuPanel.Item(label) {
                            prefs.autoSkipDelaySec = sec
                            restoreFocusTag = "pb-skipdelay"
                            renderBody(keepFocus = true)
                        }
                    }
                    a.showMenu("Auto-skip countdown", null, choices)
                }
            }
        }

        group("Audio")
        sectionCard {
            val offsetLabel = if (prefs.audioOffsetMs > 0) "+${prefs.audioOffsetMs} ms" else "${prefs.audioOffsetMs} ms"
            action(
                "Audio sync offset",
                "Negative advances audio (often −500 ms when dialogue lags).",
                offsetLabel,
                tagKey = "pb-offset",
            ) {
                val choices = listOf(-500, -250, -100, 0, 100, 250, 500).map { ms ->
                    val label = when {
                        ms == 0 -> "0 ms (none)"
                        ms < 0 -> "$ms ms"
                        else -> "+$ms ms"
                    }
                    MenuPanel.Item(label) {
                        prefs.audioOffsetMs = ms
                        restoreFocusTag = "pb-offset"
                        renderBody(keepFocus = true)
                    }
                }
                a.showMenu("Audio sync offset", null, choices)
            }
        }
    }

    private fun ambientAndTv(c: LauncherConfig) {
        val tv = TvSystem(a)
        heading("Ambient & TV", "Screensaver, HDMI inputs, TV system shortcuts, and remote helper.")

        group("Ambient mode")
        sectionCard {
            val row = SettingRow(a, p, "Start when Home is idle", "Also syncs the TV's system screensaver when permitted.").apply {
                on = c.ambient.enabled
            }
            row.setOnClickListener {
                val next = row.on != true
                row.on = next
                a.app.config.update { x -> x.copy(ambient = x.ambient.copy(enabled = next)) }
                tv.syncScreensaver(next)
            }
            row.trapBodyKeys()
            addView(row, llp(MATCH, WRAP))
            choice("Idle time", null, listOf(5, 10, 15, 30, 60).map { it to "$it min" }, c.ambient.idleMinutes, tagKey = "amb-idle") { v ->
                a.app.config.update { it.copy(ambient = it.ambient.copy(idleMinutes = v)) }
            }
            choice("Show", null, listOf(AmbientSource.ARTWORK to "Library artwork", AmbientSource.BLACK to "Black with a clock"), c.ambient.source, tagKey = "amb-src") { v ->
                a.app.config.update { it.copy(ambient = it.ambient.copy(source = v)) }
            }
            toggle("Clock", null, c.ambient.showClock) { x, v -> x.copy(ambient = x.ambient.copy(showClock = v)) }
            action("Start now") { a.startAmbient() }
            if (tv.canOpen(TvSystem.Screen.SCREENSAVER)) {
                action("TV screensaver settings", "Choose “Nexus Ambient” in the TV's screensaver settings") { tv.open(TvSystem.Screen.SCREENSAVER) }
            }
        }

        group("TV & Inputs")
        sectionCard {
            val inputs = tv.inputs().filter { it.passthrough }
            if (inputs.isEmpty()) {
                infoRow("HDMI inputs", "This TV doesn't list its HDMI inputs to apps. Use the remote's input button.")
            } else {
                for (i in inputs) action(i.label, "HDMI") { if (!tv.switchTo(i)) a.toast("${i.label} couldn't be opened") }
            }
            for ((label, screen) in listOf(
                "Network" to TvSystem.Screen.WIFI,
                "Bluetooth" to TvSystem.Screen.BLUETOOTH,
                "Sound" to TvSystem.Screen.SOUND,
                "All TV settings" to TvSystem.Screen.ALL,
            )) {
                if (tv.canOpen(screen)) action(label) { tv.open(screen) }
            }
        }

        group("Remote helper")
        sectionCard {
            val serviceOn = HomeKeyFallbackService.isServiceEnabled(a)
            action(
                "Settings/gear → Quick Settings",
                "Enable “Nexus remote helper” in Accessibility. On some Google TVs SystemUI still eats the gear.",
                if (serviceOn) "On" else "Off",
            ) {
                if (!serviceOn) a.toast("Enable “Nexus remote helper” in Accessibility")
                HomeKeyFallbackService.openAccessibilitySettings(a)
            }
            val wants = HomeKeyFallbackService.userWantsFallback(a)
            val fallbackRow = SettingRow(
                a,
                p,
                "Bring Nexus back if stock Home opens",
                if (wants && !serviceOn) "Turn on “Nexus remote helper” in Accessibility to activate."
                else "Only needed if Home still opens Google TV.",
            ).apply {
                on = wants
                tag = "tv-fallback"
            }
            fallbackRow.setOnClickListener {
                val next = !(fallbackRow.on ?: false)
                fallbackRow.on = next
                HomeKeyFallbackService.setUserWantsFallback(a, next)
                if (next && !serviceOn) {
                    a.toast("Enable “Nexus remote helper” in Accessibility")
                    HomeKeyFallbackService.openAccessibilitySettings(a)
                }
                restoreFocusTag = "tv-fallback"
                renderBody(keepFocus = true)
            }
            fallbackRow.trapBodyKeys()
            addView(fallbackRow, llp(MATCH, WRAP))
        }
    }

    private fun about() {
        heading("About")
        val prefs = a.getSharedPreferences("diagnostics", android.content.Context.MODE_PRIVATE)
        val mem = Debug.MemoryInfo().also { Debug.getMemoryInfo(it) }
        sectionCard {
            infoRow("Nexus ${BuildConfig.VERSION_NAME}", "Build ${BuildConfig.VERSION_CODE}${if (BuildConfig.DEBUG) " · debug" else ""}")
            val homeLine = when {
                AppRepository.isHomeDefault(a) -> "Nexus is the TV's home app"
                HomeKeyFallbackService.needed(a) -> "Another app is home — use launcher scripts or the remote helper under Ambient & TV"
                else -> "Another app is the home app"
            }
            infoRow("Home app", homeLine)
            infoRow("This TV", "${android.os.Build.MANUFACTURER} ${android.os.Build.MODEL} · Android ${android.os.Build.VERSION.RELEASE} (API ${android.os.Build.VERSION.SDK_INT})")
        }

        group("Diagnostics")
        sectionCard {
            infoRow("Memory", "Proportional set size of Nexus right now", "${mem.totalPss / 1024} MB")
            infoRow("Last start", "Process start to first frame", "${prefs.getLong("last_start_ms", 0)} ms")
            infoRow("Artwork cache", null, "${(a.app.images.diskCache?.size ?: 0) / (1024 * 1024)} MB on disk · ${(a.app.images.memoryCache?.size ?: 0) / (1024 * 1024)} MB in memory")
        }

        group("Maintenance")
        sectionCard {
            action("Clear artwork cache", "Free disk and memory image caches", tagKey = "clear-art") {
                a.app.images.memoryCache?.clear()
                a.app.images.diskCache?.clear()
                a.toast("Artwork cache cleared")
                restoreFocusTag = "clear-art"
                renderBody(keepFocus = true)
            }
            action("Clear metadata cache", "Force a fresh reload from Plex on Home and Library") {
                a.app.home.clear()
                a.app.markMediaDirty()
                a.toast("Metadata cache cleared")
            }
        }

        group("Privacy")
        body.addView(
            a.text(
                12f,
                p.sub0,
                lines = 4,
                s = "No telemetry, no ads, no accounts other than Plex and Seerr. Tokens stay encrypted on this TV, and settings backups never include credentials.",
            ),
            llp(MATCH, WRAP) { setMargins(a.dp(14), a.dp(4), a.dp(14), 0) },
        )
    }
}
