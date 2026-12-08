package io.github.design_nexus.nexus.ui.pages

import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewOutlineProvider
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.ProgressBar
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import coil3.ImageLoader
import io.github.design_nexus.nexus.R
import io.github.design_nexus.nexus.core.CardStyle
import io.github.design_nexus.nexus.core.FocusMemory
import io.github.design_nexus.nexus.data.AppRepository
import io.github.design_nexus.nexus.data.MediaAvailabilityResolver
import io.github.design_nexus.nexus.media.MediaItem
import io.github.design_nexus.nexus.media.MediaProvider
import io.github.design_nexus.nexus.media.SearchResults
import io.github.design_nexus.nexus.seerr.SeerrMediaStatus
import io.github.design_nexus.nexus.ui.BOLD
import io.github.design_nexus.nexus.ui.Cell
import io.github.design_nexus.nexus.ui.Chip
import io.github.design_nexus.nexus.ui.HomeActivity
import io.github.design_nexus.nexus.ui.MATCH
import io.github.design_nexus.nexus.ui.MEDIUM
import io.github.design_nexus.nexus.ui.Page
import io.github.design_nexus.nexus.ui.Palette
import io.github.design_nexus.nexus.ui.RowData
import io.github.design_nexus.nexus.ui.RowHost
import io.github.design_nexus.nexus.ui.RowView
import io.github.design_nexus.nexus.ui.RowsAdapter
import io.github.design_nexus.nexus.ui.WRAP
import io.github.design_nexus.nexus.ui.alpha
import io.github.design_nexus.nexus.ui.dp
import io.github.design_nexus.nexus.ui.flp
import io.github.design_nexus.nexus.ui.hlinear
import io.github.design_nexus.nexus.ui.llp
import io.github.design_nexus.nexus.ui.rounded
import io.github.design_nexus.nexus.ui.text
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** One search across Plex and the installed apps, typed with the TV keyboard or spoken. */
class SearchPage(a: HomeActivity) : Page(a), RowHost {
    override val tab = "search"
    override val palette: Palette get() = a.palette
    override val provider: MediaProvider get() = a.app.plex
    override val images: ImageLoader get() = a.app.images
    override val appRepo: AppRepository get() = a.app.apps
    override val reduceMotion get() = a.config.reduceMotion
    override val focus = FocusMemory()
    override val scope: CoroutineScope get() = a.scope

    private val root = object : FrameLayout(a) {
        init {
            clipChildren = false
            clipToPadding = false
        }

        override fun dispatchKeyEvent(event: KeyEvent): Boolean {
            if (event.action == KeyEvent.ACTION_DOWN && event.keyCode == KeyEvent.KEYCODE_DPAD_UP) {
                if (field.hasFocus() || clearBtn.hasFocus() || mic.hasFocus()) {
                    a.focusNav()
                    return true
                }
                if (recentRow.hasFocus()) {
                    field.requestFocus()
                    return true
                }
                if (list.hasFocus()) {
                    val focusedRow = list.focusedChild
                    val pos = if (focusedRow != null) list.getChildAdapterPosition(focusedRow) else -1
                    if (pos == 0) {
                        if (recentScroll.visibility == View.VISIBLE) recentRow.getChildAt(0)?.requestFocus()
                        else field.requestFocus()
                        return true
                    }
                }
            }
            return super.dispatchKeyEvent(event)
        }
    }
    override val view: View get() = root
    private val field = EditText(a)
    private val clearBtn = a.text(16f, palette.sub1, BOLD, s = "×").apply {
        gravity = Gravity.CENTER
        visibility = View.GONE
        isFocusable = true
        isClickable = true
        contentDescription = "Clear search"
    }
    private val mic = ImageView(a)
    private val recentRow = hlinear(a).apply { clipChildren = false }
    private val recentScroll = HorizontalScrollView(a).apply {
        isHorizontalScrollBarEnabled = false
        clipChildren = false
        clipToPadding = false
        visibility = View.GONE
        addView(recentRow)
    }
    private val hint = a.text(13f, palette.sub0, lines = 2)
    private val spinner = ProgressBar(a).apply { isIndeterminate = true; visibility = View.GONE }
    private val list = RecyclerView(a)
    private val adapter = RowsAdapter(this)
    private var job: Job? = null
    private var speech: SpeechRecognizer? = null
    private var listening = false
    private val historyPrefs = a.getSharedPreferences("search_history", Context.MODE_PRIVATE)

    init {
        val bar = hlinear(a)
        field.apply {
            textSize = 17f
            setTextColor(palette.text)
            setHintTextColor(palette.sub0)
            hint = "Movies, shows, episodes, apps"
            typeface = MEDIUM
            isSingleLine = true
            imeOptions = EditorInfo.IME_ACTION_SEARCH
            background = rounded(alpha(palette.o0, 0.2f), dp(14).toFloat())
            setPadding(dp(18), 0, dp(18), 0)
            setOnFocusChangeListener { _, f -> background = rounded(alpha(palette.o0, 0.2f), dp(14).toFloat(), if (f) dp(2) else 0, palette.accent) }
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
                override fun afterTextChanged(s: Editable?) {
                    val str = s?.toString().orEmpty()
                    clearBtn.visibility = if (str.isNotEmpty()) View.VISIBLE else View.GONE
                    schedule(str)
                }
            })
            setOnEditorActionListener { _, _, _ ->
                val q = text.toString().trim()
                if (q.isNotEmpty()) saveHistory(q)
                schedule(q, now = true)
                focusResults()
                true
            }
        }
        bar.addView(field, llp(a.dp(480), a.dp(46)))
        clearBtn.apply {
            background = rounded(alpha(palette.o0, 0.2f), dp(23).toFloat())
            setOnFocusChangeListener { _, f ->
                background = if (f) rounded(palette.accent, dp(23).toFloat()) else rounded(alpha(palette.o0, 0.2f), dp(23).toFloat())
                setTextColor(if (f) palette.onAccent else palette.sub1)
            }
            setOnClickListener {
                field.setText("")
                field.requestFocus()
            }
        }
        bar.addView(clearBtn, llp(a.dp(46), a.dp(46)) { marginStart = a.dp(8) })
        mic.apply {
            setImageResource(R.drawable.ic_mic)
            setPadding(dp(11), dp(11), dp(11), dp(11))
            imageTintList = ColorStateList.valueOf(palette.sub1)
            isFocusable = true
            isClickable = true
            setOnFocusChangeListener { _, f ->
                background = if (f) rounded(palette.accent, dp(23).toFloat()) else rounded(alpha(palette.o0, 0.2f), dp(23).toFloat())
                imageTintList = ColorStateList.valueOf(if (f) palette.onAccent else palette.sub1)
            }
            background = rounded(alpha(palette.o0, 0.2f), dp(23).toFloat())
            setOnClickListener { voice() }
        }
        bar.addView(mic, llp(a.dp(46), a.dp(46)) { marginStart = a.dp(10) })
        root.addView(bar, flp(WRAP, WRAP).apply { setMargins(a.dp(48), a.dp(80), 0, 0) })
        recentScroll.setPadding(a.dp(48), 0, a.dp(48), 0)
        root.addView(recentScroll, flp(MATCH, WRAP).apply { topMargin = a.dp(136) })
        hint.text = "Search your Plex library and installed apps. Use the mic on this screen — the remote’s Google mic opens Assistant, not Nexus Search."
        root.addView(hint, flp(a.dp(560), WRAP).apply { setMargins(a.dp(48), a.dp(178), 0, 0) })
        root.addView(spinner, flp(a.dp(36), a.dp(36), Gravity.CENTER))
        list.layoutManager = object : LinearLayoutManager(a) {
            override fun requestChildRectangleOnScreen(
                parent: RecyclerView,
                child: View,
                rect: android.graphics.Rect,
                immediate: Boolean,
                focusedChildVisible: Boolean,
            ): Boolean {
                val dy = child.top - parent.paddingTop
                if (dy == 0) return false
                if (immediate || reduceMotion) parent.scrollBy(0, dy) else parent.smoothScrollBy(0, dy)
                return true
            }
        }
        list.adapter = adapter
        list.itemAnimator = null
        list.clipChildren = false
        list.clipToPadding = false
        list.outlineProvider = ViewOutlineProvider.BOUNDS
        list.clipToOutline = true
        list.setPadding(0, a.dp(8), 0, a.dp(120))
        root.addView(list, flp(MATCH, MATCH).apply { topMargin = a.dp(144) })
        val downFromBar = View.OnKeyListener { _, code, e ->
            if (code == KeyEvent.KEYCODE_DPAD_DOWN && e.action == KeyEvent.ACTION_DOWN) {
                when {
                    recentScroll.visibility == View.VISIBLE && recentRow.childCount > 0 -> {
                        recentRow.getChildAt(0).requestFocus(); true
                    }
                    adapter.itemCount > 0 -> { focusResults(); true }
                    else -> false
                }
            } else false
        }
        field.setOnKeyListener(downFromBar)
        clearBtn.setOnKeyListener(downFromBar)
        mic.setOnKeyListener(downFromBar)
        refreshRecent()
    }

    private fun focusResults() {
        if (adapter.itemCount <= 0) return
        val lm = list.layoutManager as LinearLayoutManager
        lm.scrollToPositionWithOffset(0, 0)
        val v = lm.findViewByPosition(0) as? RowView
        if (v != null) v.focusFirst() else list.post { (lm.findViewByPosition(0) as? RowView)?.focusFirst() }
    }

    override fun onBack(): Boolean {
        if (list.hasFocus() || recentRow.hasFocus()) {
            field.requestFocus()
            return true
        }
        if (field.text.isNotEmpty()) {
            field.setText("")
            field.requestFocus()
            return true
        }
        return false
    }

    override fun focusDefault() { field.requestFocus() }

    override fun onShow() {
        a.paintScrim(full = true)
    }

    override fun onHide() {
        stopListening()
        speech?.destroy()
        speech = null
    }

    fun startVoiceSearch() = voice()

    private fun setListening(active: Boolean) {
        listening = active
        val focused = mic.hasFocus()
        mic.background = when {
            active -> rounded(palette.red, a.dp(23).toFloat())
            focused -> rounded(palette.accent, a.dp(23).toFloat())
            else -> rounded(alpha(palette.o0, 0.2f), a.dp(23).toFloat())
        }
        mic.imageTintList = ColorStateList.valueOf(
            if (active || focused) palette.onAccent else palette.sub1
        )
        if (active) {
            hint.text = "Listening… speak into your remote"
            hint.visibility = View.VISIBLE
        }
    }

    private fun stopListening() {
        if (!listening) return
        setListening(false)
        runCatching { speech?.stopListening() }
    }

    private fun voice() {
        if (listening) {
            stopListening()
            return
        }
        if (!SpeechRecognizer.isRecognitionAvailable(a)) {
            fallbackVoiceIntent()
            return
        }
        if (!a.hasMicPermission()) {
            a.requestMicPermission { granted ->
                if (granted) startHeadlessListening()
                else a.toast("Microphone permission is needed for voice search")
            }
            return
        }
        startHeadlessListening()
    }

    private fun startHeadlessListening() {
        speech?.destroy()
        val sr = SpeechRecognizer.createSpeechRecognizer(a)
        speech = sr
        sr.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) = setListening(true)
            override fun onBeginningOfSpeech() {}
            override fun onRmsChanged(rmsdB: Float) {}
            override fun onBufferReceived(buffer: ByteArray?) {}
            override fun onEndOfSpeech() = setListening(false)
            override fun onError(error: Int) {
                setListening(false)
                if (error != SpeechRecognizer.ERROR_NO_MATCH && error != SpeechRecognizer.ERROR_SPEECH_TIMEOUT) {
                    a.toast("Voice search unavailable (error $error)")
                } else {
                    hint.text = "Didn't catch that — try again"
                }
            }
            override fun onPartialResults(partialResults: Bundle?) {
                val text = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()
                if (!text.isNullOrBlank()) {
                    field.setText(text)
                    field.setSelection(text.length)
                }
            }
            override fun onResults(results: Bundle?) {
                setListening(false)
                val text = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()
                if (!text.isNullOrBlank()) {
                    field.setText(text)
                    field.setSelection(text.length)
                    schedule(text, now = true)
                }
            }
            override fun onEvent(eventType: Int, params: Bundle?) {}
        })
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            .putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
        setListening(true)
        sr.startListening(intent)
    }

    private fun fallbackVoiceIntent() {
        if (Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).resolveActivity(a.packageManager) == null) {
            a.toast("No speech recognizer on this TV")
            return
        }
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            .putExtra(RecognizerIntent.EXTRA_PROMPT, "Search Nexus")
        if (!a.startVoice(intent) { text ->
                field.setText(text)
                field.setSelection(text.length)
                schedule(text, now = true)
            }
        ) {
            a.toast("Voice search couldn't start")
        }
    }

    private fun schedule(q: String, now: Boolean = false) {
        job?.cancel()
        job = a.scope.launch {
            if (!now) delay(350)
            run(q.trim())
        }
    }

    override fun providerFor(item: MediaItem): MediaProvider =
        if (item.server.provider == "seerr") a.app.seerr else a.app.plex

    override fun badgeFor(item: MediaItem): Pair<String, Int>? {
        if (item.server.provider == "plex") return null
        val info = a.app.seerr.cachedMediaInfo(item) ?: return null
        return when (info.status) {
            SeerrMediaStatus.AVAILABLE -> "In Plex" to palette.green
            SeerrMediaStatus.PENDING -> "Pending" to palette.yellow
            SeerrMediaStatus.PROCESSING -> "Processing" to palette.accent
            SeerrMediaStatus.PARTIALLY_AVAILABLE -> "Partial" to palette.yellow
            else -> null
        }
    }

    private suspend fun run(q: String) {
        if (q.isEmpty()) {
            spinner.visibility = View.GONE
            adapter.submit(emptyList())
            refreshRecent()
            hint.text = "Type with the remote, or press Mic to speak."
            hint.visibility = View.VISIBLE
            return
        }
        recentScroll.visibility = View.GONE
        hint.visibility = View.GONE
        val apps = a.apps.filter { it.label.contains(q, ignoreCase = true) && it.pkg !in a.config.hiddenApps }
        val rows = ArrayList<RowData>()
        if (apps.isNotEmpty()) rows += RowData("apps", "Apps", CardStyle.APP_TILE, apps.take(12).map { Cell.App(it) })
        adapter.submit(rows.toList())
        spinner.visibility = View.VISIBLE
        val r = coroutineScope {
            val plexDeferred = async { runCatching { provider.search(q, 20) }.getOrElse { SearchResults() } }
            val seerrDeferred = if (a.app.seerr.isConfigured) {
                async { runCatching { a.app.seerr.search(q, 20) }.getOrElse { SearchResults() } }
            } else null
            val plexRes = plexDeferred.await()
            val seerrRes = seerrDeferred?.await() ?: SearchResults()
            MediaAvailabilityResolver.mergeSearchResults(plexRes, seerrRes)
        }
        spinner.visibility = View.GONE
        val media = ArrayList<RowData>()
        if (r.movies.isNotEmpty()) media += RowData("movies", "Movies", CardStyle.POSTER, r.movies.map { Cell.Media(it) })
        if (r.shows.isNotEmpty()) media += RowData("shows", "TV Shows", CardStyle.POSTER, r.shows.map { Cell.Media(it) })
        if (r.episodes.isNotEmpty()) media += RowData("episodes", "Episodes", CardStyle.LANDSCAPE, r.episodes.map { Cell.Media(it) })
        if (r.collections.isNotEmpty()) media += RowData("collections", "Collections", CardStyle.POSTER, r.collections.map { Cell.Media(it) })
        adapter.submit(media + rows)
        if (media.isEmpty() && rows.isEmpty()) { hint.text = "Nothing found for “$q”"; hint.visibility = View.VISIBLE }
    }

    private fun loadHistory(): List<String> {
        val raw = historyPrefs.getString("queries", null) ?: return emptyList()
        return runCatching {
            val arr = org.json.JSONArray(raw)
            (0 until arr.length()).mapNotNull { arr.optString(it).takeIf { s -> s.isNotBlank() } }
        }.getOrDefault(emptyList())
    }

    private fun saveHistory(q: String) {
        val clean = q.trim()
        if (clean.length < 2) return
        val next = (listOf(clean) + loadHistory().filterNot { it.equals(clean, ignoreCase = true) }).take(6)
        historyPrefs.edit().putString("queries", org.json.JSONArray(next).toString()).apply()
    }

    private fun refreshRecent() {
        val list = if (field.text.isNullOrBlank()) loadHistory() else emptyList()
        recentRow.removeAllViews()
        if (list.isEmpty()) {
            recentScroll.visibility = View.GONE
            return
        }
        for (q in list) {
            val c = Chip(a, palette, q)
            c.setOnClickListener {
                field.setText(q)
                field.setSelection(q.length)
                schedule(q, now = true)
            }
            recentRow.addView(c, llp(WRAP, a.dp(28)) { marginEnd = a.dp(8) })
        }
        val clearAll = Chip(a, palette, "Clear history")
        clearAll.setOnClickListener {
            historyPrefs.edit().remove("queries").apply()
            refreshRecent()
            field.requestFocus()
        }
        recentRow.addView(clearAll, llp(WRAP, a.dp(28)))
        recentScroll.visibility = View.VISIBLE
    }

    override fun onCellFocused(row: RowData, index: Int, cell: Cell) {}

    override fun onCellClicked(row: RowData, cell: Cell) {
        val q = field.text.toString().trim()
        if (q.isNotEmpty()) saveHistory(q)
        when (cell) {
            is Cell.App -> a.launchApp(cell.entry)
            is Cell.Media -> if (row.id == "episodes") a.play(cell.item) else a.openDetails(cell.item)
        }
    }

    override fun onCellMenu(row: RowData, cell: Cell, view: View) {
        when (cell) {
            is Cell.App -> appMenu(a, cell.entry)
            is Cell.Media -> a.openDetails(cell.item)
        }
    }
}
