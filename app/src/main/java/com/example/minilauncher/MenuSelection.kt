package com.example.minilauncher

import android.view.KeyEvent
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue

/*
 * D-pad-driven selection over a fixed menu, shared by the home screen and the
 * in-game overlay. Hosts feed raw window KeyEvents into onKeyEvent() before
 * their view tree sees them; selectedIndex is snapshot state, so composables
 * reading it recompose on movement.
 */

data class MenuEntry(val label: String, val onSelect: () -> Unit)

class MenuSelection(
    val entries: List<MenuEntry>,
    private val onBack: (() -> Unit)? = null,
) {
    var selectedIndex by mutableIntStateOf(0)
        private set

    fun reset() {
        selectedIndex = 0
    }

    // Touch taps land here too, so selection follows whatever was activated
    fun activate(index: Int) {
        selectedIndex = index
        entries[index].onSelect()
    }

    /**
     * Handles one window KeyEvent; returns true if consumed. The ACTION_UP of
     * a handled key is consumed as well, so the host never sees half a press
     * (an unconsumed BACK up would still trigger activity back-dispatch).
     */
    fun onKeyEvent(event: KeyEvent): Boolean {
        if (!handles(event.keyCode)) return false
        if (event.action != KeyEvent.ACTION_DOWN) return true
        when (event.keyCode) {
            KeyEvent.KEYCODE_DPAD_UP -> move(-1)
            KeyEvent.KEYCODE_DPAD_DOWN -> move(1)
            KeyEvent.KEYCODE_BUTTON_A,
            KeyEvent.KEYCODE_DPAD_CENTER,
            KeyEvent.KEYCODE_ENTER,
            -> if (event.repeatCount == 0) activate(selectedIndex)
            KeyEvent.KEYCODE_BUTTON_B,
            KeyEvent.KEYCODE_BACK,
            -> if (event.repeatCount == 0) onBack?.invoke()
        }
        return true
    }

    private fun handles(keyCode: Int): Boolean = when (keyCode) {
        KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN -> true
        KeyEvent.KEYCODE_BUTTON_A, KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> true
        // Without a back action B/BACK stays unconsumed and keeps its host
        // default (on the home screen back should behave launcher-like)
        KeyEvent.KEYCODE_BUTTON_B, KeyEvent.KEYCODE_BACK -> onBack != null
        else -> false
    }

    // No repeatCount gate: key repeats arrive here, so holding the d-pad
    // scrolls. Wraps around the ends like MinUI.
    private fun move(delta: Int) {
        val count = entries.size
        selectedIndex = (selectedIndex + delta + count) % count
    }
}
