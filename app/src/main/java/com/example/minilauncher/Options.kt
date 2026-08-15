package com.example.minilauncher

import android.content.Context
import android.view.KeyEvent
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.edit

/*
 * The launcher's own settings - the values behind the global Options screen
 * (MainActivity builds its rows, OptionsMenu.kt renders them). Settings that
 * belong to one console live in Consoles.kt instead.
 *
 * Like the console list, this is Compose state as well as a SharedPreferences
 * entry: reading it inside composition redraws the row, writing it keeps the
 * choice for the next launch.
 */

/** The one preferences file both stores write to (ConsoleStore is the other). */
internal const val LAUNCHER_PREFS = "launcher_options"

/**
 * A button the in-game menu can be bound to. [padButton] is what goes into the
 * generated config as `input_ai_service_btn`: RetroArch's Android joypad driver
 * names buttons by Android keycode, which is why Back's id is 4 (doc §5).
 *
 * L2 and R2 are the digital keycodes. A pad that reports its triggers as axes
 * only would need `input_ai_service_axis` instead - a bind this app does not
 * generate, so on such a pad those two entries do nothing.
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
        private const val KEY_MENU_BUTTON = "menu_button"

        // Back is the one choice that is not also a RetroPad button, so it is
        // the one that cannot double as a press inside the game
        val DEFAULT_MENU_BUTTON = MenuButton.Back
    }

    private val prefs = context.getSharedPreferences(LAUNCHER_PREFS, Context.MODE_PRIVATE)

    private var storedMenuButton by mutableStateOf(loadMenuButton())

    /** Opens the overlay during a game; bound in the generated config (doc §5). */
    var menuButton: MenuButton
        get() = storedMenuButton
        set(value) {
            storedMenuButton = value
            prefs.edit { putString(KEY_MENU_BUTTON, value.name) }
        }

    // A name no longer in the enum falls back instead of throwing, so a
    // renamed entry costs the user their choice and nothing more
    private fun loadMenuButton(): MenuButton {
        val stored = prefs.getString(KEY_MENU_BUTTON, null)
        return MenuButton.entries.find { it.name == stored } ?: DEFAULT_MENU_BUTTON
    }
}
