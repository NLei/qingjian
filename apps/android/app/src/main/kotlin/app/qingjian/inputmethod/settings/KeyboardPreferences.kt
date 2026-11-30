package app.qingjian.inputmethod.settings

import app.qingjian.inputmethod.R

enum class BottomRowPreset(val key: String, val label: Int) {
    GOOGLE("google", R.string.bottom_row_preset_google),
    CLASSIC("classic", R.string.bottom_row_preset_classic);

    companion object {
        fun of(key: String?) = entries.firstOrNull { it.key == key } ?: GOOGLE
    }
}

enum class ReturnSide(val key: String, val label: Int) {
    LEFT("left", R.string.return_side_left),
    RIGHT("right", R.string.return_side_right);

    companion object {
        fun of(key: String?) = entries.firstOrNull { it.key == key } ?: LEFT
    }
}

enum class FlickDirection(val key: String, val label: Int) {
    DOWN("down", R.string.flick_direction_down),
    UP("up", R.string.flick_direction_up);

    companion object {
        fun of(key: String?) = entries.firstOrNull { it.key == key } ?: DOWN
    }
}

enum class KeyStyle(val key: String, val label: Int) {
    GOOGLE("google", R.string.key_style_google),
    CLASSIC("classic", R.string.key_style_classic);

    companion object {
        fun of(key: String?) = entries.firstOrNull { it.key == key } ?: GOOGLE
    }
}

enum class ShiftLockMode(val key: String, val label: Int) {
    IMMEDIATE("immediate", R.string.shift_lock_immediate),
    DOUBLE_TAP("double_tap", R.string.shift_lock_double_tap);

    companion object {
        fun of(key: String?) = entries.firstOrNull { it.key == key } ?: IMMEDIATE
    }
}

enum class SymbolScrollbar(val key: String, val label: Int) {
    AUTO("auto", R.string.symbol_scrollbar_auto),
    ALWAYS("always", R.string.symbol_scrollbar_always),
    HIDDEN("hidden", R.string.symbol_scrollbar_hidden);

    companion object {
        fun of(key: String?) = entries.firstOrNull { it.key == key } ?: AUTO
    }
}
