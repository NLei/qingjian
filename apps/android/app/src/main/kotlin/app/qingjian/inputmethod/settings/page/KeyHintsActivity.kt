package app.qingjian.inputmethod.settings.page

import android.app.AlertDialog
import android.text.InputFilter
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import app.qingjian.inputmethod.R
import app.qingjian.inputmethod.keyboard.layout.KeyboardLayout
import app.qingjian.inputmethod.settings.Settings

/**
 * 角标符号页：拼音全键盘的字母键在这里设自己的角标符号，键盘设置里开着「角标输入」时，
 * 字母键往下一划就出这个符号（键面角标一起换）。每个键显示当前生效的符号：灰字是青简缺省、
 * 蓝字是已自定义，一眼看到最终效果。改了马上写设置，开着的键盘跟着重建。
 */
class KeyHintsActivity : PageActivity() {
    override val title = R.string.page_key_hints

    override fun content(): List<View> {
        val hints = Settings.load(this).keyHints
        val schemes = Settings.parseHintSchemes(Settings.preferences(this).getString(Settings.KEY_HINT_SCHEMES, null))
        return listOf(
            ui.group(
                null,
                listOf(row("qwertyuiop", hints), row("asdfghjkl", hints), row("zxcvbnm", hints)),
                footer = getString(R.string.key_hints_footer),
            ),
            ui.group(
                null,
                listOf(
                    ui.link(R.string.key_hints_google, getString(R.string.key_hints_google_value)) {
                        AlertDialog.Builder(this)
                            .setTitle(getString(R.string.key_hints_google))
                            .setMessage(getString(R.string.key_hints_google_note))
                            .setPositiveButton(android.R.string.ok) { _, _ ->
                                Settings.saveKeyHints(this, googleScheme())
                                rebuild()
                            }
                            .setNegativeButton(android.R.string.cancel, null)
                            .show()
                    },
                    ui.link(R.string.key_hints_save, null) { saveSchemeDialog(hints) },
                ) + schemes.map { (name, _) ->
                    ui.link(name, getString(R.string.key_hints_scheme_tap)) { schemeDialog(name) }
                } + listOf(
                    ui.link(R.string.key_hints_reset, null) {
                        Settings.saveKeyHints(this, emptyMap())
                        rebuild()
                    },
                ),
            ),
        )
    }

    /** 输个名字，把当前的角标符号组合存成方案；同名覆盖。 */
    private fun saveSchemeDialog(hints: Map<Char, String>) {
        val input = EditText(this).apply {
            inputType = InputType.TYPE_CLASS_TEXT
            filters = arrayOf(InputFilter.LengthFilter(20))
            hint = getString(R.string.key_hints_save_hint)
        }
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(ui.dp(24), ui.dp(8), ui.dp(24), 0)
            addView(input)
        }
        AlertDialog.Builder(this)
            .setTitle(getString(R.string.key_hints_save))
            .setView(box)
            .setPositiveButton(R.string.key_hints_save) { _, _ ->
                val name = input.text.toString().trim()
                if (name.isNotEmpty()) {
                    Settings.saveHintScheme(this, name, hints)
                    rebuild()
                }
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    /** 已存的方案：应用 / 删除 / 取消。 */
    private fun schemeDialog(name: String) {
        AlertDialog.Builder(this)
            .setTitle(name)
            .setPositiveButton(R.string.key_hints_apply) { _, _ ->
                Settings.saveKeyHints(this, Settings.parseHintSchemes(Settings.preferences(this).getString(Settings.KEY_HINT_SCHEMES, null))[name].orEmpty())
                rebuild()
            }
            .setNegativeButton(android.R.string.cancel, null)
            .setNeutralButton(R.string.key_hints_delete) { _, _ ->
                Settings.deleteHintScheme(this, name)
                rebuild()
            }
            .show()
    }

    /** 一排键：与键盘同一排布，键面画字母，下面一行是当前生效的角标符号。 */
    private fun row(letters: String, hints: Map<Char, String>): View = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        setPadding(0, ui.dp(4), 0, ui.dp(4))
        letters.forEach { char -> addView(cell(char, hints)) }
    }

    /** 一个键：白底圆角块（与键面同观感），字母 + 生效的符号；自定义的蓝字、缺省的灰字；点开改符号。 */
    private fun cell(char: Char, hints: Map<Char, String>): View {
        val custom = hints[char]
        val effective = custom ?: KeyboardLayout.defaultHint(char)
        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            background = ui.rounded(ui.colors.surface, 12f)
            setPadding(0, ui.dp(10), 0, ui.dp(10))
            setOnClickListener { editHint(char, effective) }
            addView(ui.text(char.uppercase(), 16f, ui.colors.text, bold = true))
            addView(TextView(this@KeyHintsActivity).apply {
                text = effective.ifEmpty { "—" }
                textSize = 13f
                setTextColor(if (custom != null) CUSTOMIZED_COLOR else ui.colors.secondary)
                gravity = Gravity.CENTER
                maxHeight = ui.dp(34)
            })
            layoutParams = LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f).apply {
                setMargins(ui.dp(3), 0, ui.dp(3), 0)
            }
        }
    }

    /** 改一个键的符号：输入框（最多 4 个字）预填当前生效值 + 一排常用符号，恢复默认是留空或中性按钮。 */
    private fun editHint(char: Char, current: String) {
        val input = EditText(this).apply {
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            filters = arrayOf(InputFilter.LengthFilter(4))
            setText(current)
            setSelection(text.length)
        }
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(ui.dp(24), ui.dp(8), ui.dp(24), 0)
            addView(input)
            addView(quickSymbols(input))
        }
        AlertDialog.Builder(this)
            .setTitle(getString(R.string.key_hints_edit_title, char.uppercase()))
            .setView(box)
            .setPositiveButton(android.R.string.ok) { _, _ -> save(char, input.text.toString().trim()) }
            .setNegativeButton(android.R.string.cancel, null)
            .setNeutralButton(R.string.key_hints_use_default) { _, _ -> save(char, "") }
            .show()
    }

    /** 常用符号一排，点了直接填进输入框。 */
    private fun quickSymbols(input: EditText): View {
        val symbols = listOf("，", "。", "？", "！", "：", "；", "、", "（", "）", "…")
        return LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, ui.dp(10), 0, 0)
            symbols.forEach { symbol ->
                addView(TextView(this@KeyHintsActivity).apply {
                    text = symbol
                    textSize = 15f
                    gravity = Gravity.CENTER
                    background = ui.pressable(8f)
                    setOnClickListener { input.append(symbol) }
                }, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f).apply { minimumHeight = ui.dp(40) })
            }
        }
    }

    /** 写回设置：空值删掉这一键的自定义；键盘那边听着 prefs，马上重建。 */
    private fun save(char: Char, value: String) {
        val hints = Settings.load(this).keyHints.toMutableMap()
        if (value.isEmpty()) hints.remove(char) else hints[char] = value
        Settings.saveKeyHints(this, hints)
        rebuild()
    }

    companion object {
        /** 自定义键的标记色：缺省灰字、改过的蓝字（深浅主题下都看得清）。 */
        private val CUSTOMIZED_COLOR = 0xFF3B82F6.toInt()

        /** 谷歌拼音的角标方案（q1…p0、a@ s* d+ f- g= h/ j# k( l)、z、 x: c" v? b! n~ m.）。 */
        private fun googleScheme(): Map<Char, String> = buildMap {
            "qwertyuiop".forEachIndexed { i, char -> put(char, "1234567890"[i].toString()) }
            "asdfghjkl".forEachIndexed { i, char -> put(char, "@*+-=/#()"[i].toString()) }
            "zxcvbnm".forEachIndexed { i, char -> put(char, "、:\"?!~."[i].toString()) }
        }
    }
}
