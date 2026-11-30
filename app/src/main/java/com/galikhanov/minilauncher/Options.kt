package com.galikhanov.minilauncher

import android.content.Context
import android.view.KeyEvent
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.edit

/**
 * [padButton] is `input_ai_service_btn`: RetroArch's Android joypad driver names
 * buttons by Android keycode, which is why Back is 4 (doc §5). L2 and R2 are the
 * digital keycodes; a pad reporting its triggers as axes alone would need
 * `input_ai_service_axis`, which is not generated.
 */
enum class MenuButton(val label: String, val padButton: Int) {
    Back("Back", KeyEvent.KEYCODE_BACK),
    L2("L2", KeyEvent.KEYCODE_BUTTON_L2),
    R2("R2", KeyEvent.KEYCODE_BUTTON_R2),
    L3("L3", KeyEvent.KEYCODE_BUTTON_THUMBL),
    R3("R3", KeyEvent.KEYCODE_BUTTON_THUMBR),
}

class OptionsStore(context: Context) {

    companion object {
        private const val PREFS = "launcher_options"
        private const val KEY_MENU_BUTTON = "menu_button"
        private const val KEY_SHOW_READ_ME = "show_read_me"

        // The one choice that is not also a RetroPad button, so it never doubles as a press in the game
        val DEFAULT_MENU_BUTTON = MenuButton.Back
    }

    private val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private var storedMenuButton by mutableStateOf(loadMenuButton())

    var menuButton: MenuButton
        get() = storedMenuButton
        set(value) {
            storedMenuButton = value
            prefs.edit { putString(KEY_MENU_BUTTON, value.name) }
        }

    private var storedShowReadMe by mutableStateOf(prefs.getBoolean(KEY_SHOW_READ_ME, true))

    var showReadMe: Boolean
        get() = storedShowReadMe
        set(value) {
            storedShowReadMe = value
            prefs.edit { putBoolean(KEY_SHOW_READ_ME, value) }
        }

    private fun loadMenuButton(): MenuButton {
        val stored = prefs.getString(KEY_MENU_BUTTON, null)
        return MenuButton.entries.find { it.name == stored } ?: DEFAULT_MENU_BUTTON
    }
}
