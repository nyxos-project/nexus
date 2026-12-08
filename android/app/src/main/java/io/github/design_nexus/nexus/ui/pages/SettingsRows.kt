package io.github.design_nexus.nexus.ui.pages

import android.view.KeyEvent
import android.view.View
import io.github.design_nexus.nexus.core.CardStyle
import io.github.design_nexus.nexus.core.LauncherConfig
import io.github.design_nexus.nexus.core.RowConfig
import io.github.design_nexus.nexus.core.RowType
import io.github.design_nexus.nexus.media.Library
import io.github.design_nexus.nexus.ui.MATCH
import io.github.design_nexus.nexus.ui.MenuPanel
import io.github.design_nexus.nexus.ui.SettingRow
import io.github.design_nexus.nexus.ui.WRAP
import io.github.design_nexus.nexus.ui.dp
import io.github.design_nexus.nexus.ui.llp
import io.github.design_nexus.nexus.ui.rounded
import kotlinx.coroutines.launch

internal fun rowTitle(r: RowConfig): String = r.title ?: when (r.type) {
    RowType.CONTINUE_WATCHING -> "Continue Watching"
    RowType.FAVORITE_APPS -> "Favorite Apps"
    RowType.RECENT_MOVIES -> "Recently Added Movies"
    RowType.RECENT_SHOWS -> "Recently Added TV Shows"
    RowType.NEXT_EPISODES -> "Next Episodes"
    RowType.COLLECTIONS -> "Collections"
    RowType.PLAYLISTS -> "Playlists"
    RowType.LIBRARY -> "Library"
    RowType.GENRE -> r.genre ?: "Genre"
}

internal fun styleName(s: CardStyle): String = when (s) {
    CardStyle.LANDSCAPE -> "Landscape"
    CardStyle.POSTER -> "Poster"
    CardStyle.SQUARE -> "Square"
    CardStyle.APP_TILE -> "App tiles"
}

internal fun SettingsPage.renderRows(c: LauncherConfig) {
    heading(
        "Content rows",
        if (movingRow != null) "Up and down move the row · OK or Back to drop it"
        else "OK shows or hides a row. Hold OK (or press Menu) to move it, change its cards or remove it.",
    )
    sectionCard {
        for (r in c.rows) {
            val moving = r.id == movingRow
            val desc = buildString {
                append("${styleName(r.style)} · ${r.limit} items")
                if (r.libraryId != null) append(" · library ${r.libraryId}")
            }
            val row = SettingRow(a, p, (if (moving) "↕  " else "") + rowTitle(r), desc)
            row.on = r.visible
            row.setOnClickListener {
                if (movingRow != null) {
                    movingRow = null
                    renderBody(keepFocus = true)
                } else {
                    val next = !r.visible
                    row.on = next
                    a.app.config.update { it.updateRow(r.id) { x -> x.copy(visible = next) } }
                }
            }
            row.setOnLongClickListener { rowMenu(r); true }
            row.setOnKeyListener { v, code, e ->
                if (code == KeyEvent.KEYCODE_MENU && e.action == KeyEvent.ACTION_UP) {
                    rowMenu(r); return@setOnKeyListener true
                }
                if (e.action != KeyEvent.ACTION_DOWN) return@setOnKeyListener false
                if (code == KeyEvent.KEYCODE_DPAD_LEFT) {
                    leaveBodyToSidebar(); return@setOnKeyListener true
                }
                if (movingRow == r.id && (code == KeyEvent.KEYCODE_DPAD_UP || code == KeyEvent.KEYCODE_DPAD_DOWN)) {
                    restoreFocusTag = r.id
                    a.app.config.update { it.moveRow(r.id, if (code == KeyEvent.KEYCODE_DPAD_UP) -1 else 1) }
                    body.post { focusTaggedView(r.id) }
                    return@setOnKeyListener true
                }
                when (code) {
                    KeyEvent.KEYCODE_DPAD_UP -> !inBody(v.focusSearch(View.FOCUS_UP))
                    KeyEvent.KEYCODE_DPAD_DOWN -> !inBody(v.focusSearch(View.FOCUS_DOWN))
                    else -> false
                }
            }
            if (moving) row.background = rounded(0, a.dp(10).toFloat(), a.dp(2), p.accent)
            row.tag = r.id
            addView(row, llp(MATCH, WRAP))
        }
    }
    group("Manage")
    sectionCard {
        action("Add a row", "A library, a genre, or a built-in row you removed") { addRowMenu() }
        action("Reset to default rows", "Restore the original Home row layout") {
            a.showMenu(
                "Reset content rows?",
                "This restores default rows and removes custom genre or library rows.",
                listOf(
                    MenuPanel.Item("Reset to defaults", danger = true) {
                        movingRow = null
                        a.app.config.update { it.copy(rows = LauncherConfig.defaultRows()) }
                        a.toast("Rows reset to defaults")
                        renderBody(keepFocus = true)
                    },
                    MenuPanel.Item("Cancel") {},
                ),
            )
        }
    }
}

private fun SettingsPage.rowMenu(r: RowConfig) {
    val items = ArrayList<MenuPanel.Item>()
    items += MenuPanel.Item("Move") {
        movingRow = r.id
        restoreFocusTag = r.id
        renderBody()
    }
    if (r.type != RowType.FAVORITE_APPS) {
        for (s in listOf(CardStyle.LANDSCAPE, CardStyle.POSTER, CardStyle.SQUARE)) {
            if (s != r.style) {
                items += MenuPanel.Item("Cards: ${styleName(s)}") {
                    restoreFocusTag = r.id
                    a.app.config.update { it.updateRow(r.id) { x -> x.copy(style = s) } }
                }
            }
        }
    }
    for (n in listOf(6, 12, 20, 40)) {
        if (n != r.limit) {
            items += MenuPanel.Item("Show $n items") {
                restoreFocusTag = r.id
                a.app.config.update { it.updateRow(r.id) { x -> x.copy(limit = n) } }
            }
        }
    }
    if (r.type == RowType.COLLECTIONS) items += MenuPanel.Item("Pin collections…") { pinCollections(r) }
    items += MenuPanel.Item("Remove row", danger = true) {
        a.app.config.update { it.copy(rows = it.rows.filter { x -> x.id != r.id }) }
    }
    a.showMenu(rowTitle(r), null, items)
}

private fun SettingsPage.pinCollections(r: RowConfig) {
    val cached = a.app.home.cached(r).orEmpty()
    if (cached.isEmpty()) {
        a.toast("Open Home once so the collections load"); return
    }
    a.showMenu(
        "Pin to the front",
        null,
        cached.take(20).map { col ->
            val pinned = col.id in r.pinned
            MenuPanel.Item(col.title, if (pinned) "Pinned" else null) {
                a.app.config.update {
                    it.updateRow(r.id) { x -> x.copy(pinned = if (pinned) x.pinned - col.id else x.pinned + col.id) }
                }
            }
        },
    )
}

private fun SettingsPage.addRowMenu() {
    a.scope.launch {
        val c = a.config
        val items = ArrayList<MenuPanel.Item>()
        for (t in listOf(
            RowType.CONTINUE_WATCHING,
            RowType.FAVORITE_APPS,
            RowType.RECENT_MOVIES,
            RowType.RECENT_SHOWS,
            RowType.NEXT_EPISODES,
            RowType.COLLECTIONS,
            RowType.PLAYLISTS,
        )) {
            if (c.rows.none { it.type == t }) {
                items += MenuPanel.Item(rowTitle(RowConfig("", t))) {
                    addRow(RowConfig(t.name.lowercase(), t))
                }
            }
        }
        val libs: List<Library> = runCatching { a.app.plex.libraries() }.getOrDefault(emptyList())
        for (l in libs) {
            items += MenuPanel.Item("Library: ${l.title}") {
                addRow(RowConfig("lib-${l.id}-${System.currentTimeMillis()}", RowType.LIBRARY, title = l.title, libraryId = l.id))
            }
        }
        for (l in libs) {
            items += MenuPanel.Item("${l.title} genre row…") {
                a.scope.launch {
                    val genres = runCatching { a.app.plex.genres(l.id) }.getOrDefault(emptyList())
                    if (genres.isEmpty()) {
                        a.toast("No genres found in ${l.title}")
                        return@launch
                    }
                    a.showMenu(
                        "Genre",
                        l.title,
                        genres.take(40).map { g ->
                            MenuPanel.Item(g) {
                                addRow(
                                    RowConfig(
                                        id = "genre-${l.id}-$g-${System.currentTimeMillis()}",
                                        type = RowType.GENRE,
                                        title = if (libs.size > 1) "$g · ${l.title}" else g,
                                        libraryId = l.id,
                                        genre = g,
                                    ),
                                )
                            }
                        },
                    )
                }
            }
        }
        if (items.isEmpty()) a.toast("Sign in to Plex to add library rows") else a.showMenu("Add a row", null, items)
    }
}

private fun SettingsPage.addRow(r: RowConfig) = a.app.config.update { it.copy(rows = it.rows + r) }
