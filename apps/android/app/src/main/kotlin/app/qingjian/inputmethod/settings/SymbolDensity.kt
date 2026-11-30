package app.qingjian.inputmethod.settings

import app.qingjian.inputmethod.R

/** 符号面板的列数、可见行数与联动字号。 */
enum class SymbolDensity(val key: String, val columns: Int, val rows: Int, val label: Int) {
    ROOMY("roomy", 6, 4, R.string.symbol_density_roomy),
    STANDARD("standard", 7, 5, R.string.symbol_density_standard),
    COMPACT("compact", 8, 6, R.string.symbol_density_compact);

    companion object {
        fun of(key: String?) = entries.firstOrNull { it.key == key } ?: STANDARD
    }
}
