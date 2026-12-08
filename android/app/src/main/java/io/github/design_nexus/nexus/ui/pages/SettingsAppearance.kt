package io.github.design_nexus.nexus.ui.pages

import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import io.github.design_nexus.nexus.core.LauncherConfig
import io.github.design_nexus.nexus.ui.BOLD
import io.github.design_nexus.nexus.ui.MATCH
import io.github.design_nexus.nexus.ui.MEDIUM
import io.github.design_nexus.nexus.ui.Palette
import io.github.design_nexus.nexus.ui.PillButton
import io.github.design_nexus.nexus.ui.WRAP
import io.github.design_nexus.nexus.ui.alpha
import io.github.design_nexus.nexus.ui.dp
import io.github.design_nexus.nexus.ui.flp
import io.github.design_nexus.nexus.ui.hlinear
import io.github.design_nexus.nexus.ui.llp
import io.github.design_nexus.nexus.ui.mix
import io.github.design_nexus.nexus.ui.rounded
import io.github.design_nexus.nexus.ui.text
import io.github.design_nexus.nexus.ui.vlinear

internal fun SettingsPage.renderAppearance(c: LauncherConfig) {
    if (previewTheme == null) previewTheme = c.theme
    if (previewAccent == null) previewAccent = c.accent

    heading("Appearance", "↑↓ themes · → side · OK on Apply saves")

    val split = hlinear(a).apply { gravity = Gravity.TOP }
    val listCol = vlinear(a)
    val sideCol = vlinear(a)

    val themeRows = ArrayList<View>()
    for (t in Palette.ALL) {
        val row = themeListRow(t)
        themeRows += row
        listCol.addView(row, llp(MATCH, a.dp(46)) { bottomMargin = a.dp(6) })
    }

    appearanceStatus = a.text(12f, p.sub1, MEDIUM, s = "")
    appearanceHint = a.text(11f, p.sub0, lines = 2, s = "")
    sideCol.addView(appearanceStatus!!, llp(WRAP, WRAP) { bottomMargin = a.dp(4) })
    sideCol.addView(appearanceHint!!, llp(MATCH, WRAP) { bottomMargin = a.dp(10) })

    val previewHost = FrameLayout(a)
    appearancePreviewHost = previewHost
    sideCol.addView(previewHost, llp(MATCH, a.dp(170)) { bottomMargin = a.dp(12) })

    val accentLabel = a.text(10.5f, p.sub0, BOLD, s = "ACCENT").apply { letterSpacing = 0.1f }
    appearanceAccentLabel = accentLabel
    sideCol.addView(accentLabel, llp(WRAP, WRAP) { bottomMargin = a.dp(8) })

    val accents = hlinear(a).apply { gravity = Gravity.CENTER_VERTICAL }
    appearanceAccentRow = accents
    val accentViews = ArrayList<View>()
    val accentNames = Palette.ACCENTS.keys.toList()
    for (name in accentNames) {
        val circle = View(a).apply {
            id = View.generateViewId()
            tag = "accent-$name"
            isFocusable = true
            isClickable = true
            contentDescription = "Accent ${name.replaceFirstChar { it.uppercase() }}"
        }
        appearanceAccentViews[name] = circle
        accentViews += circle
        val last = name == accentNames.last()
        accents.addView(circle, llp(a.dp(22), a.dp(22)) {
            if (!last) marginEnd = a.dp(5)
        })
    }
    sideCol.clipChildren = false
    sideCol.addView(accents, llp(MATCH, WRAP) { bottomMargin = a.dp(14) })

    val footer = hlinear(a).apply { clipChildren = false }
    val cancel = PillButton(a, p, "Cancel").also { it.id = View.generateViewId(); it.contentDescription = "Cancel" }
    val apply = PillButton(a, p, "Apply", primary = true).also { it.id = View.generateViewId(); it.contentDescription = "Apply" }
    appearanceCancel = cancel
    appearanceApply = apply
    apply.isEnabled = true
    footer.addView(cancel, llp(WRAP, a.dp(38)) { marginEnd = a.dp(10) })
    footer.addView(apply, llp(WRAP, a.dp(38)))
    sideCol.addView(footer)

    split.addView(listCol, llp(a.dp(280), WRAP) { marginEnd = a.dp(16) })
    split.addView(sideCol, llp(0, WRAP, 1f))
    body.addView(split, llp(MATCH, WRAP))

    group("Motion")
    val reduceMotionRow = sectionCard {
        toggle("Reduce motion", "No focus zoom or smooth scrolling", c.reduceMotion) { x, v -> x.copy(reduceMotion = v) }
    }
    reduceMotionRow.id = View.generateViewId()

    fun themeRow(): View = appearanceCards[previewTheme ?: c.theme] ?: themeRows.first()
    fun themeUsesAccent(): Boolean =
        (Palette.ALL.firstOrNull { it.id == (previewTheme ?: c.theme) } ?: Palette.MOCHA).usesAccent
    fun sideTarget(): View = when {
        themeUsesAccent() -> appearanceAccentViews[previewAccent ?: c.accent] ?: accentViews.first()
        else -> apply
    }

    cancel.setOnClickListener {
        previewTheme = c.theme
        previewAccent = c.accent
        paintAppearanceChrome()
        themeRow().requestFocus()
    }
    apply.setOnClickListener {
        val themeId = previewTheme ?: c.theme
        val accentId = previewAccent ?: c.accent
        val uses = (Palette.ALL.firstOrNull { it.id == themeId } ?: Palette.MOCHA).usesAccent
        val sameTheme = themeId == c.theme
        val sameAccent = !uses || accentId == c.accent
        if (sameTheme && sameAccent) {
            a.toast("Already applied")
            return@setOnClickListener
        }
        a.app.config.update {
            if (uses) it.copy(theme = themeId, accent = accentId)
            else it.copy(theme = themeId)
        }
        a.toast("Applied")
    }

    themeRows.forEachIndexed { i, row ->
        val prev = themeRows.getOrNull(i - 1)
        val next = themeRows.getOrNull(i + 1)
        row.nextFocusUpId = prev?.id ?: row.id
        row.nextFocusDownId = next?.id ?: reduceMotionRow.id
        row.trapBodyKeys { code, _ ->
            when (code) {
                KeyEvent.KEYCODE_DPAD_RIGHT -> { sideTarget().requestFocus(); true }
                KeyEvent.KEYCODE_DPAD_DOWN -> if (next == null) { reduceMotionRow.requestFocus(); true } else false
                else -> false
            }
        }
    }

    accentViews.forEachIndexed { i, circle ->
        val name = accentNames[i]
        val left = accentViews.getOrNull(i - 1)
        val right = accentViews.getOrNull(i + 1)
        circle.setOnFocusChangeListener { _, f ->
            paintAccentCircle(name, f)
            if (f && previewAccent != name) {
                previewAccent = name
                paintAppearanceChrome()
            }
        }
        circle.setOnClickListener {
            previewAccent = name
            paintAppearanceChrome()
        }
        circle.trapBodyKeys { code, _ ->
            when (code) {
                KeyEvent.KEYCODE_DPAD_LEFT -> {
                    if (left != null) left.requestFocus() else themeRow().requestFocus()
                    true
                }
                KeyEvent.KEYCODE_DPAD_RIGHT -> { (right ?: apply).requestFocus(); true }
                KeyEvent.KEYCODE_DPAD_DOWN -> { apply.requestFocus(); true }
                KeyEvent.KEYCODE_DPAD_UP -> { themeRow().requestFocus(); true }
                else -> false
            }
        }
    }

    cancel.trapBodyKeys { code, _ ->
        when (code) {
            KeyEvent.KEYCODE_DPAD_LEFT -> { themeRow().requestFocus(); true }
            KeyEvent.KEYCODE_DPAD_RIGHT -> { apply.requestFocus(); true }
            KeyEvent.KEYCODE_DPAD_UP -> { sideTarget().requestFocus(); true }
            KeyEvent.KEYCODE_DPAD_DOWN -> { reduceMotionRow.requestFocus(); true }
            else -> false
        }
    }
    apply.trapBodyKeys { code, _ ->
        when (code) {
            KeyEvent.KEYCODE_DPAD_LEFT -> { cancel.requestFocus(); true }
            KeyEvent.KEYCODE_DPAD_UP -> {
                if (themeUsesAccent()) {
                    (appearanceAccentViews[previewAccent ?: c.accent] ?: accentViews.first()).requestFocus()
                } else {
                    themeRow().requestFocus()
                }
                true
            }
            KeyEvent.KEYCODE_DPAD_DOWN -> { reduceMotionRow.requestFocus(); true }
            else -> false
        }
    }
    reduceMotionRow.trapBodyKeys { code, _ ->
        if (code == KeyEvent.KEYCODE_DPAD_UP) {
            themeRows.last().requestFocus(); true
        } else false
    }

    paintAppearanceChrome()
}

private fun SettingsPage.paintAccentCircle(name: String, focused: Boolean) {
    val circle = appearanceAccentViews[name] ?: return
    val pair = Palette.ACCENTS[name] ?: return
    val preview = Palette.of(previewTheme ?: a.config.theme, previewAccent ?: a.config.accent)
    val color = if (preview.light) pair.second else pair.first
    val selected = name == (previewAccent ?: a.config.accent)
    circle.background = GradientDrawable().apply {
        shape = GradientDrawable.OVAL
        setColor(color)
        when {
            focused -> setStroke(a.dp(3), p.text)
            selected -> setStroke(a.dp(2), alpha(p.text, 0.75f))
            else -> setStroke(a.dp(1), alpha(p.o0, 0.35f))
        }
    }
}

private fun SettingsPage.themeListRow(theme: Palette): LinearLayout {
    val row = hlinear(a).apply {
        id = View.generateViewId()
        tag = "theme-${theme.id}"
        isFocusable = true
        isClickable = true
        contentDescription = theme.name
        setPadding(a.dp(12), 0, a.dp(12), 0)
        minimumHeight = a.dp(46)
        gravity = Gravity.CENTER_VERTICAL
    }
    val swatch = FrameLayout(a).apply {
        addView(View(a).apply { setBackgroundColor(theme.base) }, flp(MATCH, MATCH))
        addView(View(a).apply { setBackgroundColor(theme.mantle) }, flp(a.dp(10), MATCH, Gravity.START))
    }
    val name = a.text(13.5f, p.text, MEDIUM, s = theme.name)
    val state = a.text(11f, p.sub0, s = " ")
    appearanceStateLabels[theme.id] = state
    row.addView(swatch, llp(a.dp(26), a.dp(26)) { marginEnd = a.dp(12) })
    row.addView(name, llp(0, WRAP, 1f))
    row.addView(state, llp(WRAP, WRAP) { marginStart = a.dp(8) })
    row.setOnFocusChangeListener { _, f ->
        paintThemeListRow(row, theme.id, f)
        if (f && previewTheme != theme.id) {
            previewTheme = theme.id
            paintAppearanceChrome()
        }
    }
    row.setOnClickListener {
        previewTheme = theme.id
        paintAppearanceChrome()
    }
    appearanceCards[theme.id] = row
    return row
}

private fun SettingsPage.paintThemeListRow(row: LinearLayout, themeId: String, focused: Boolean) {
    val c = a.config
    val theme = Palette.ALL.firstOrNull { it.id == (previewTheme ?: c.theme) } ?: Palette.MOCHA
    val dirty = (previewTheme ?: c.theme) != c.theme ||
        (theme.usesAccent && (previewAccent ?: c.accent) != c.accent)
    val inUse = themeId == c.theme
    val previewing = themeId == previewTheme && dirty
    when {
        focused -> {
            row.background = rounded(p.accent, a.dp(12).toFloat())
            (row.getChildAt(1) as? TextView)?.setTextColor(p.onAccent)
            (row.getChildAt(2) as? TextView)?.setTextColor(alpha(p.onAccent, 0.85f))
        }
        previewing -> {
            row.background = rounded(alpha(p.accent, 0.22f), a.dp(12).toFloat(), a.dp(2), p.accent)
            (row.getChildAt(1) as? TextView)?.setTextColor(p.text)
            (row.getChildAt(2) as? TextView)?.setTextColor(p.accent)
        }
        inUse -> {
            row.background = rounded(alpha(p.o0, 0.18f), a.dp(12).toFloat(), a.dp(1), alpha(p.o0, 0.4f))
            (row.getChildAt(1) as? TextView)?.setTextColor(p.text)
            (row.getChildAt(2) as? TextView)?.setTextColor(p.sub0)
        }
        else -> {
            row.background = rounded(alpha(p.s0, 0.55f), a.dp(12).toFloat())
            (row.getChildAt(1) as? TextView)?.setTextColor(p.text)
            (row.getChildAt(2) as? TextView)?.setTextColor(p.sub0)
        }
    }
}

internal fun SettingsPage.paintAppearanceChrome() {
    val c = a.config
    val themeId = previewTheme ?: c.theme
    val accentId = previewAccent ?: c.accent
    val theme = Palette.ALL.firstOrNull { it.id == themeId } ?: Palette.MOCHA
    val preview = Palette.of(themeId, accentId)
    val committedName = Palette.ALL.firstOrNull { it.id == c.theme }?.name ?: c.theme
    val previewName = theme.name
    val dirty = themeId != c.theme || (theme.usesAccent && accentId != c.accent)

    appearanceStatus?.text = if (dirty) "Previewing $previewName" else "In use · $committedName"
    appearanceHint?.text = when {
        dirty -> "→ Apply, then OK"
        theme.usesAccent -> "↑↓ themes · → accents"
        else -> "↑↓ themes · → Apply"
    }
    appearanceApply?.alpha = if (dirty) 1f else 0.45f

    val accentVis = if (theme.usesAccent) View.VISIBLE else View.GONE
    appearanceAccentLabel?.visibility = accentVis
    appearanceAccentRow?.visibility = accentVis
    for (circle in appearanceAccentViews.values) {
        circle.visibility = accentVis
        circle.isFocusable = theme.usesAccent
    }
    if (!theme.usesAccent && appearanceAccentViews.values.any { it.hasFocus() }) {
        appearanceApply?.requestFocus()
    }

    val host = appearancePreviewHost ?: return
    host.removeAllViews()
    host.addView(miniHomePreview(preview), flp(MATCH, MATCH))

    for ((id, row) in appearanceCards) {
        paintThemeListRow(row, id, row.hasFocus())
        val label = appearanceStateLabels[id] ?: continue
        when {
            id == themeId && dirty -> { label.text = "Previewing"; if (!row.hasFocus()) label.setTextColor(p.accent) }
            id == c.theme -> { label.text = "In use"; if (!row.hasFocus()) label.setTextColor(p.sub0) }
            else -> { label.text = " "; if (!row.hasFocus()) label.setTextColor(alpha(p.sub0, 0.01f)) }
        }
    }
    if (theme.usesAccent) {
        for (name in appearanceAccentViews.keys) {
            paintAccentCircle(name, appearanceAccentViews[name]?.hasFocus() == true)
        }
    }
}

private fun SettingsPage.miniHomePreview(pv: Palette): View {
    val stage = vlinear(a).apply {
        background = rounded(pv.base, a.dp(14).toFloat(), a.dp(1), alpha(pv.o0, 0.3f))
        setPadding(a.dp(14), a.dp(12), a.dp(14), a.dp(12))
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
    }
    val bar = hlinear(a)
    for (w in listOf(36, 52, 44)) {
        bar.addView(View(a).apply { setBackgroundColor(alpha(pv.text, 0.35f)) }, llp(a.dp(w), a.dp(10)) { marginEnd = a.dp(8) })
    }
    stage.addView(bar, llp(MATCH, WRAP) { bottomMargin = a.dp(12) })
    val hero = FrameLayout(a).apply {
        background = rounded(pv.s0, a.dp(10).toFloat())
        addView(View(a).apply { setBackgroundColor(alpha(pv.accent, 0.4f)) }, flp(a.dp(70), MATCH, Gravity.END))
    }
    stage.addView(hero, llp(MATCH, a.dp(66)) { bottomMargin = a.dp(12) })
    val cards = hlinear(a)
    for (i in 0 until 4) {
        cards.addView(View(a).apply {
            background = rounded(if (i == 0) mix(pv.s1, pv.accent, 0.3f) else pv.s0, a.dp(8).toFloat())
        }, llp(a.dp(56), a.dp(72)) { marginEnd = a.dp(8) })
    }
    stage.addView(cards)
    return stage
}
