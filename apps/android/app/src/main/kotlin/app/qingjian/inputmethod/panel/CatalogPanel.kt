package app.qingjian.inputmethod.panel

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.view.MotionEvent
import app.qingjian.inputmethod.core.store.Catalog
import app.qingjian.inputmethod.core.store.CatalogSection
import app.qingjian.inputmethod.keyboard.Haptics
import app.qingjian.inputmethod.keyboard.layout.Key
import app.qingjian.inputmethod.keyboard.paint.KeyIcons
import app.qingjian.inputmethod.panel.base.PanelIcons.Icon
import app.qingjian.inputmethod.panel.base.PanelView
import app.qingjian.inputmethod.panel.base.Tabs
import app.qingjian.inputmethod.popup.ChoicePopup
import app.qingjian.inputmethod.settings.ReturnSide
import app.qingjian.inputmethod.settings.SymbolDensity
import app.qingjian.inputmethod.settings.SymbolScrollbar
import app.qingjian.inputmethod.theme.Palette
import kotlin.math.abs
import kotlin.math.hypot

/**
 * 符号与表情面板，内容是 Core 的面板目录（[Catalog]），点一格上屏。
 * - 符号：细线分格，底栏左边返回、右边横排分类，右列删除 / 锁定；括号与引号成对排版。
 * - 表情：表头是 Emoji / 颜文字 两大类，底下横排小类，右下角删除；上屏后留在面板里接着选。
 * - 在网格上左右滑换到相邻的分类，网格跟着手指走；表情滑过最后一个小类接到颜文字。
 */
@SuppressLint("ViewConstructor")
class CatalogPanel(
    context: Context,
    palette: Palette,
    actions: PanelActions,
    headerHeight: Float,
    kind: PanelKind,
    private val density: SymbolDensity,
    private val returnSide: ReturnSide,
    private val scrollbarMode: SymbolScrollbar,
    private val pairLayout: Boolean,
) : PanelView(context, palette, actions, headerHeight) {
    private val symbols = kind == PanelKind.SYMBOLS

    override val hasHeader get() = !symbols

    private val groupName = if (symbols) Catalog.SYMBOLS else Catalog.EMOJI

    // 「常用」按用户用过的排，每次打开面板取一次；开着时不重排，格子不会在手指底下挪
    private val all: List<CatalogSection> = Catalog.group(groupName).map { section ->
        if (section.name != Catalog.COMMON) return@map section
        CatalogSection(section.group, section.name, Catalog.common(context, groupName) ?: section.items)
    }
    private val emoji = all.filter { it.name != Catalog.KAOMOJI }
    private val kaomoji = all.filter { it.name == Catalog.KAOMOJI }

    private val grid = RectF()
    private val bottom = RectF()
    private val side = RectF()
    private val back = RectF()
    private val keyPaint = Paint(Paint.ANTI_ALIAS_FLAG)

    private val popup = ChoicePopup(this, palette, titleSp = 26f)
    private var choices: List<String> = emptyList()
    private var pressed: String? = null
    private val pressedCell = RectF()
    private val scratch = RectF()
    private val bubble = RectF()
    private val scrollbar = RectF()
    private var downX = 0f
    private var downY = 0f
    private var holdRawX = 0f
    private var tracking = false

    /** 网格横滑中跟着手指的位移，往左为负。 */
    private var swipeDx = 0f
    private val location = IntArray(2)

    private val gridScroll = scrollable(false) { x, y -> grid.contains(x, y) }
    private var cells: List<List<Cell>> = emptyList()
    private var contentHeight = 0f
    private var pendingScroll: Float? = null

    private val top = Tabs(ink, scrollable(true) { _, _ -> false }, Tabs.Style.UNDERLINE).apply {
        labels = listOf("Emoji", "颜文字")
        selected = emojiTop
    }

    private val categories = Tabs(ink, scrollable(true) { x, y -> bottomTabsContain(x, y) }, Tabs.Style.PILL).apply {
        labels = sections().map { it.name }
        selected = (if (symbols) symbolSection else emojiSection).coerceIn(0, (labels.size - 1).coerceAtLeast(0))
    }

    private enum class Action { BACK, DELETE, LOCK }

    private var pressedAction: Action? = null
    private var scrollbarAlpha = 0f
    private var scrollbarHinted = false
    private val hideScrollbar = Runnable {
        scrollbarAlpha = 0f
        invalidate()
    }

    /** 当前大类下的分类：符号就是全部；表情看顶上选的是 Emoji 还是颜文字。 */
    private fun sections() = when {
        symbols -> all
        top.selected == 1 -> kaomoji
        else -> emoji
    }

    private val section get() = sections().getOrNull(categories.selected)

    private fun bottomTabsContain(x: Float, y: Float): Boolean {
        if (y <= bottom.top) return false
        val left = when {
            !symbols -> bottom.left
            returnSide == ReturnSide.LEFT -> back.right
            else -> bottom.left
        }
        val right = when {
            !symbols -> bottom.right - ink.dp(BOTTOM_KEY_DP)
            returnSide == ReturnSide.RIGHT -> back.left
            else -> bottom.right
        }
        return x >= left && x < right
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        val bottomHeight = ink.dp(BOTTOM_DP)
        bottom.set(0f, h - bottomHeight, w.toFloat(), h.toFloat())
        if (symbols) {
            side.set(w - w / SIDE_FRACTION, 0f, w.toFloat(), h - bottomHeight)
            grid.set(0f, 0f, side.left, h - bottomHeight)
            if (returnSide == ReturnSide.LEFT) {
                back.set(bottom.left, bottom.top, bottom.left + ink.dp(BOTTOM_KEY_DP), bottom.bottom)
                categories.setBounds(back.right, bottom.top, bottom.right, bottom.bottom)
            } else {
                back.set(bottom.right - ink.dp(BOTTOM_KEY_DP), bottom.top, bottom.right, bottom.bottom)
                categories.setBounds(bottom.left, bottom.top, back.left, bottom.bottom)
            }
        } else {
            grid.set(0f, headerHeight, w.toFloat(), h - bottomHeight)
            back.set(0f, 0f, 0f, 0f)
            categories.setBounds(bottom.left, bottom.top, bottom.right - ink.dp(BOTTOM_KEY_DP), bottom.bottom)
        }
        gridScroll.reset()
        pendingScroll = if (symbols) symbolOffsets[categories.selected] else null
        scrollbarHinted = false
        when (scrollbarMode) {
            SymbolScrollbar.ALWAYS -> scrollbarAlpha = 1f
            SymbolScrollbar.HIDDEN -> {
                removeCallbacks(hideScrollbar)
                scrollbarAlpha = 0f
            }

            SymbolScrollbar.AUTO -> Unit
        }
    }

    /** 一行几格：emoji 八格；符号按密度，宽内容退到四格或两格，窄屏再收一档。 */
    private fun columns(): Int {
        val section = section ?: return 1
        if (!symbols) return if (section.name == Catalog.KAOMOJI) 3 else 8
        val widest = section.items.maxOfOrNull { item -> item.sumOf { if (it.code < 0x80) 6 else 10 } } ?: 10
        val maximum = when {
            widest <= 20 -> density.columns
            widest <= 50 -> 4
            else -> 2
        }
        val fitted = (grid.width() / ink.dp(MIN_CELL_DP)).toInt().coerceAtLeast(2)
        val usable = if (maximum == 4) fitted / 2 * 2 else fitted
        return minOf(maximum, usable).coerceAtLeast(2)
    }

    private fun rowHeight(columns: Int) = when {
        symbols -> grid.height() / density.rows
        columns == 8 -> grid.width() / 8
        else -> ink.dp(52f)
    }

    override fun onDraw(canvas: Canvas) {
        if (!symbols) drawHeader(canvas, top)
        drawGrid(canvas)
        if (symbols) drawSide(canvas)
        drawBottom(canvas)
        drawPressed(canvas)
    }

    private fun drawGrid(canvas: Canvas) {
        val items = section?.items.orEmpty()
        val columns = columns()
        val cellWidth = grid.width() / columns
        val rowHeight = rowHeight(columns)
        cells = layoutCells(items, columns)
        contentHeight = cells.size * rowHeight
        gridScroll.max = contentHeight - grid.height()
        pendingScroll?.let {
            gridScroll.drag(it)
            pendingScroll = null
        }
        val textSize = when {
            !symbols && columns == 8 -> 27f
            symbols && columns <= 2 -> 16f
            symbols -> (rowHeight / ink.density * 0.38f).coerceIn(16f, 22f)
            else -> 16f
        }
        canvas.save()
        canvas.clipRect(grid)
        canvas.translate(swipeDx, 0f)
        val first = (gridScroll.offset / rowHeight).toInt()
        val last = ((gridScroll.offset + grid.height()) / rowHeight).toInt()
        for (row in first..minOf(last, cells.lastIndex)) {
            val y = grid.top + row * rowHeight - gridScroll.offset
            for (cell in cells[row]) {
                val cx = grid.left + cellWidth * (cell.column + 0.5f)
                ink.text(canvas, cell.item, textSize, palette.text, cx, y + rowHeight / 2, maxWidth = cellWidth - ink.dp(8f))
            }
            if (symbols) ink.line(canvas, grid.left, y + rowHeight, grid.right, y + rowHeight, palette.faint)
        }
        if (symbols) {
            for (column in 1 until columns) {
                val x = grid.left + cellWidth * column
                ink.line(canvas, x, grid.top, x, grid.bottom, palette.faint)
            }
        }
        canvas.restore()
        if (symbols && gridScroll.max > 0f && scrollbarMode != SymbolScrollbar.HIDDEN) {
            if (scrollbarMode == SymbolScrollbar.ALWAYS) {
                scrollbarAlpha = 1f
            } else if (!scrollbarHinted) {
                scrollbarHinted = true
                post { showScrollbar() }
            }
            drawScrollbar(canvas)
        }
    }

    /** 括号与引号作为两个相邻格子的整体，奇数列时剩下一个位置就换到下一行。 */
    private fun layoutCells(items: List<String>, columns: Int): List<List<Cell>> {
        if (!symbols || !pairLayout) return items.chunked(columns).mapIndexed { row, items ->
            items.mapIndexed { column, item -> Cell(item, column) }
        }
        val rows = mutableListOf<MutableList<Cell>>()
        var row = mutableListOf<Cell>()
        var column = 0
        var index = 0
        while (index < items.size) {
            val mate = SYMBOL_PAIRS[items[index]]
            val paired = mate != null && items.getOrNull(index + 1) == mate
            val width = if (paired) 2 else 1
            if (column + width > columns) {
                rows += row
                row = mutableListOf()
                column = 0
            }
            row += Cell(items[index], column)
            column += 1
            index += 1
            if (paired) {
                row += Cell(items[index], column)
                column += 1
                index += 1
            }
        }
        if (row.isNotEmpty()) rows += row
        return rows
    }

    private fun drawScrollbar(canvas: Canvas) {
        val trackTop = grid.top + ink.dp(4f)
        val trackBottom = grid.bottom - ink.dp(4f)
        val trackHeight = trackBottom - trackTop
        val thumbHeight = maxOf(ink.dp(24f), trackHeight * grid.height() / contentHeight)
        val travel = (trackHeight - thumbHeight).coerceAtLeast(0f)
        val top = trackTop + travel * (gridScroll.offset / gridScroll.max)
        val right = grid.right - ink.dp(2f)
        scrollbar.set(right - ink.dp(2f), top, right, top + thumbHeight)
        keyPaint.color = palette.text
        keyPaint.alpha = (scrollbarAlpha * 90).toInt()
        canvas.drawRoundRect(scrollbar, ink.dp(1f), ink.dp(1f), keyPaint)
        keyPaint.alpha = 255
    }

    private fun showScrollbar() {
        when (scrollbarMode) {
            SymbolScrollbar.HIDDEN -> return
            SymbolScrollbar.ALWAYS -> {
                scrollbarAlpha = 1f
                invalidate()
                return
            }

            SymbolScrollbar.AUTO -> Unit
        }
        removeCallbacks(hideScrollbar)
        scrollbarAlpha = 1f
        postDelayed(hideScrollbar, SCROLLBAR_HINT_MS)
        invalidate()
    }

    private fun drawSide(canvas: Canvas) {
        ink.fill.color = palette.functionalKey
        canvas.drawRect(side, ink.fill)
        val cx = side.centerX()
        val slot = side.height() / 2
        if (pressedAction == Action.DELETE) {
            ink.fill.color = palette.accent
            canvas.drawRect(side.left, side.top, side.right, side.top + slot, ink.fill)
        }
        keyPaint.color = palette.text
        KeyIcons.draw(canvas, Key.Backspace, cx, side.top + slot * 0.5f, ink.dp(24f), keyPaint)
        if (pressedAction == Action.LOCK) {
            ink.fill.color = palette.accent
            canvas.drawRect(side.left, side.top + slot, side.right, side.bottom, ink.fill)
        }
        ink.icon(
            canvas, if (locked) Icon.LOCK else Icon.UNLOCK, cx, side.top + slot * 1.5f, 24f,
            if (locked) palette.brand else palette.text,
        )
        ink.line(canvas, side.left, side.top + slot, side.right, side.top + slot, palette.faint)
    }

    private fun drawBottom(canvas: Canvas) {
        ink.fill.color = palette.functionalKey
        canvas.drawRect(bottom, ink.fill)
        val keyLeft = if (symbols) back.right else bottom.right - ink.dp(BOTTOM_KEY_DP)
        if (symbols) {
            if (pressedAction == Action.BACK) {
                ink.fill.color = palette.accent
                canvas.drawRect(back, ink.fill)
            }
            val backEdge = if (returnSide == ReturnSide.RIGHT) back.left else back.right
            ink.line(canvas, backEdge, bottom.top + ink.dp(12f), backEdge, bottom.bottom - ink.dp(12f), palette.faint)
            ink.icon(canvas, Icon.BACK, back.centerX(), bottom.centerY() - ink.dp(6f), 20f, palette.text)
            ink.text(canvas, "返回", 12f, palette.text, back.centerX(), bottom.centerY() + ink.dp(10f))
        } else {
            if (pressedAction == Action.DELETE) {
                ink.fill.color = palette.accent
                canvas.drawRect(keyLeft, bottom.top, bottom.right, bottom.bottom, ink.fill)
            }
            ink.line(canvas, keyLeft, bottom.top + ink.dp(12f), keyLeft, bottom.bottom - ink.dp(12f), palette.faint)
            keyPaint.color = palette.text
            KeyIcons.draw(canvas, Key.Backspace, (keyLeft + bottom.right) / 2, bottom.centerY(), ink.dp(24f), keyPaint)
        }
        categories.draw(canvas)
    }

    override fun onTap(x: Float, y: Float) {
        when {
            !symbols && y < headerHeight -> top.indexAt(x)?.let { chooseTop(it) }

            back.contains(x, y) -> actions.closePanel()

            y > bottom.top -> {
                if (symbols) categories.indexAt(x, y)?.let(::chooseCategory)
                else if (x > bottom.right - ink.dp(BOTTOM_KEY_DP)) actions.deleteBackward()
            }

            symbols && side.contains(x, y) -> {
                val slot = ((y - side.top) / (side.height() / 2)).toInt()
                if (slot == 0) actions.deleteBackward() else locked = !locked
            }

            grid.contains(x, y) -> tapGrid(x, y)
        }
    }

    private fun chooseCategory(index: Int) {
        if (index == categories.selected) return
        if (symbols) symbolOffsets[categories.selected] = gridScroll.offset
        categories.selected = index
        if (symbols) symbolSection = index else emojiSection = index
        gridScroll.reset()
        pendingScroll = if (symbols) symbolOffsets[index] else null
        scrollbarHinted = false
        invalidate()
    }

    /** 往后（[step] 为 1）或往前（-1）还有没有分类：表情的小类到头了可以跨到另一个大类。 */
    private fun hasNeighbour(step: Int): Boolean = when {
        categories.selected + step in categories.labels.indices -> true
        symbols -> false
        step > 0 -> top.selected == 0 && kaomoji.isNotEmpty()
        else -> top.selected == 1 && emoji.isNotEmpty()
    }

    /** 往后或往前换一个分类，并把它的页签滚进来。 */
    private fun stepCategory(step: Int) {
        if (!hasNeighbour(step)) return
        val next = categories.selected + step
        when {
            next in categories.labels.indices -> chooseCategory(next)
            step > 0 -> chooseTop(1)
            else -> {
                chooseTop(0)
                chooseCategory(categories.labels.lastIndex)
            }
        }
        categories.reveal(categories.selected)
    }

    override fun swipeable(x: Float, y: Float) = grid.contains(x, y)

    /** 往没有分类的那头拖只走三分之一，提示到头了。 */
    override fun onSwipe(dx: Float) {
        release()
        swipeDx = if (hasNeighbour(if (dx < 0) 1 else -1)) dx else dx / 3
    }

    /** 拖过网格宽度的五分之一，或往左甩了一下，就换到相邻分类。 */
    override fun onSwipeEnd(flungLeft: Boolean, cancelled: Boolean) {
        val dx = swipeDx
        swipeDx = 0f
        if (cancelled) return
        val far = abs(dx) > grid.width() / SWIPE_FRACTION
        when {
            dx < 0 && (far || flungLeft) -> stepCategory(1)
            dx > 0 && far -> stepCategory(-1)
        }
    }

    private fun chooseTop(index: Int) {
        if (index == top.selected) return
        top.selected = index
        emojiTop = index
        categories.labels = sections().map { it.name }
        categories.selected = 0
        emojiSection = 0
        gridScroll.reset()
        pendingScroll = null
    }

    /** 落在网格哪一格：条目与它的格子（视图坐标）。 */
    private fun itemAt(x: Float, y: Float, cell: RectF): String? {
        if (!grid.contains(x, y)) return null
        val columns = columns()
        val rowHeight = rowHeight(columns)
        val cellWidth = grid.width() / columns
        val row = ((y - grid.top + gridScroll.offset) / rowHeight).toInt()
        val column = ((x - grid.left) / cellWidth).toInt().coerceIn(0, columns - 1)
        val item = cells.getOrNull(row)?.firstOrNull { it.column == column }?.item ?: return null
        val top = grid.top + row * rowHeight - gridScroll.offset
        cell.set(grid.left + cellWidth * column, top, grid.left + cellWidth * (column + 1), top + rowHeight)
        return item
    }

    private fun tapGrid(x: Float, y: Float) {
        itemAt(x, y, scratch)?.let(::commit)
    }

    private fun commit(item: String) {
        actions.commitText(item)
        Catalog.recordUse(context, item)
        if (symbols && !locked) actions.closePanel()
    }

    /** 手指落下就在格子上方放大显示这一格：手指挡住的看得见。 */
    private fun press(x: Float, y: Float) {
        pressed = itemAt(x, y, pressedCell)
        downX = x
        downY = y
        invalidate()
    }

    private fun release() {
        if (pressed == null) return
        pressed = null
        invalidate()
    }

    private fun actionAt(x: Float, y: Float): Action? = when {
        back.contains(x, y) -> Action.BACK
        symbols && side.contains(x, y) ->
            if (((y - side.top) / (side.height() / 2)).toInt() == 0) Action.DELETE else Action.LOCK
        !symbols && y > bottom.top && x > bottom.right - ink.dp(BOTTOM_KEY_DP) -> Action.DELETE
        else -> null
    }

    private fun releaseAction() {
        if (pressedAction == null) return
        pressedAction = null
        invalidate()
    }

    /** 长按：弹出这一格的气泡，能接肤色的 emoji 排出五档，滑到哪个抬手上屏哪个。 */
    override fun onHold(x: Float, y: Float, rawX: Float) {
        val item = pressed ?: return
        Haptics.hold(context)
        holdRawX = rawX
        tracking = false
        choices = listOf(item) + if (symbols) emptyList() else Catalog.skinTones(item)
        popup.show(
            choices.map { ChoicePopup.Item(it) }, initial = 0,
            fingerScreenX = screenCentreX(), bottom = pressedCell.top, centred = true,
        )
        invalidate()
    }

    /** 按住那一格的中线在屏幕上的 x：气泡对着格子居中，不对着手指偏到格子边上的位置。 */
    private fun screenCentreX(): Float {
        getLocationOnScreen(location)
        return location[0] + pressedCell.centerX()
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (popup.showing) {
            when (event.actionMasked) {
                MotionEvent.ACTION_MOVE -> {
                    // 长按时手指难免抖一点，横向挪开一段才开始选，不然没动就跳到别的肤色上
                    if (abs(event.rawX - holdRawX) > ink.dp(SLOP_DP)) tracking = true
                    if (tracking) popup.track(event.rawX, cancelled = event.y > pressedCell.bottom + pressedCell.height())
                }

                MotionEvent.ACTION_UP -> {
                    popup.finish()?.let { commit(choices[it]) }
                    release()
                }

                MotionEvent.ACTION_CANCEL -> {
                    popup.finish()
                    release()
                }
            }
            return true
        }
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                press(event.x, event.y)
                pressedAction = actionAt(event.x, event.y)
            }

            MotionEvent.ACTION_MOVE -> {
                if (hypot(event.x - downX, event.y - downY) > ink.dp(SLOP_DP)) {
                    release()
                    releaseAction()
                }
                if (grid.contains(event.x, event.y) && gridScroll.max > 0f) showScrollbar()
            }
        }
        val handled = super.onTouchEvent(event)
        if (event.actionMasked == MotionEvent.ACTION_UP || event.actionMasked == MotionEvent.ACTION_CANCEL) {
            release()
            releaseAction()
        }
        return handled
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        removeCallbacks(hideScrollbar)
        if (popup.showing) popup.finish()
    }

    private fun drawPressed(canvas: Canvas) {
        val item = pressed ?: return
        if (popup.showing) return
        val grow = pressedCell.width() * 0.15f
        val height = pressedCell.height() * 1.15f
        val bottom = pressedCell.top - ink.dp(2f)
        bubble.set(
            (pressedCell.left - grow).coerceAtLeast(0f), (bottom - height).coerceAtLeast(0f),
            (pressedCell.right + grow).coerceAtMost(width.toFloat()), bottom.coerceAtLeast(height),
        )
        bubble.offset(0f, ink.density)
        ink.round(canvas, bubble, 12f, palette.keyShadow)
        bubble.offset(0f, -ink.density)
        ink.round(canvas, bubble, 12f, palette.surface)
        ink.text(
            canvas, item, if (symbols) 26f else 36f, palette.text, bubble.centerX(), bubble.centerY(),
            maxWidth = bubble.width() - ink.dp(8f),
        )
    }

    private data class Cell(val item: String, val column: Int)

    private companion object {
        const val BOTTOM_DP = 52f
        const val BOTTOM_KEY_DP = 60f
        const val SLOP_DP = 10f
        const val SIDE_FRACTION = 5.5f
        const val MIN_CELL_DP = 36f
        const val SWIPE_FRACTION = 5f
        const val SCROLLBAR_HINT_MS = 1000L

        val SYMBOL_PAIRS = mapOf(
            "(" to ")", ")" to "(",
            "[" to "]", "]" to "[",
            "{" to "}", "}" to "{",
            "<" to ">", ">" to "<",
            "（" to "）", "）" to "（",
            "【" to "】", "】" to "【",
            "｛" to "｝", "｝" to "｛",
            "［" to "］", "］" to "［",
            "《" to "》", "》" to "《",
            "〈" to "〉", "〉" to "〈",
            "「" to "」", "」" to "「",
            "『" to "』", "』" to "『",
            "〔" to "〕", "〕" to "〔",
            "“" to "”", "”" to "“",
            "‘" to "’", "’" to "‘",
        )

        // 面板每次打开都新建，停在哪一类、锁没锁、各类滚到哪里记在这里
        var symbolSection = 0
        var emojiTop = 0
        var emojiSection = 0
        var locked = false
        val symbolOffsets = mutableMapOf<Int, Float>()
    }
}
