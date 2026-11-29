package com.jossephus.chuchu.ui.terminal

import android.app.Application
import android.view.InputDevice
import android.view.KeyCharacterMap
import android.view.KeyEvent
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * The "back key sends esc" setting: a keyboard's Back (Xiaomi keyboards report Esc as
 * Back) must reach the terminal as ESC, while system navigation Back is left alone.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class TerminalInputViewBackKeyTest {

    private data class SentKey(val key: Int, val action: Int)

    private fun newView(backKeySendsEscape: Boolean, sent: MutableList<SentKey>): TerminalInputView {
        val context = ApplicationProvider.getApplicationContext<Application>()
        return TerminalInputView(context).apply {
            this.backKeySendsEscape = backKeySendsEscape
            onTerminalKey = { key, _, _, action, _ -> sent += SentKey(key, action) }
        }
    }

    private fun backEvent(action: Int, flags: Int): KeyEvent =
        KeyEvent(
            0L,
            0L,
            action,
            KeyEvent.KEYCODE_BACK,
            0,
            0,
            KeyCharacterMap.VIRTUAL_KEYBOARD,
            0,
            flags,
            InputDevice.SOURCE_KEYBOARD,
        )

    @Test
    fun `keyboard back sends escape press and release when enabled`() {
        val sent = mutableListOf<SentKey>()
        val view = newView(backKeySendsEscape = true, sent = sent)

        assertTrue(view.onKeyPreIme(KeyEvent.KEYCODE_BACK, backEvent(KeyEvent.ACTION_DOWN, flags = 0)))
        assertTrue(view.onKeyPreIme(KeyEvent.KEYCODE_BACK, backEvent(KeyEvent.ACTION_UP, flags = 0)))

        val escape = TerminalSpecialKey.Escape.engineKey
        assertEquals(
            listOf(SentKey(escape, GhosttyKeyAction.Press), SentKey(escape, GhosttyKeyAction.Release)),
            sent,
        )
    }

    @Test
    fun `navigation back is not turned into escape`() {
        val sent = mutableListOf<SentKey>()
        val view = newView(backKeySendsEscape = true, sent = sent)
        val navFlags = KeyEvent.FLAG_FROM_SYSTEM or KeyEvent.FLAG_VIRTUAL_HARD_KEY

        assertFalse(view.onKeyPreIme(KeyEvent.KEYCODE_BACK, backEvent(KeyEvent.ACTION_DOWN, navFlags)))
        assertFalse(view.onKeyPreIme(KeyEvent.KEYCODE_BACK, backEvent(KeyEvent.ACTION_UP, navFlags)))
        assertTrue(sent.isEmpty())
    }

    @Test
    fun `keyboard back navigates when the setting is off`() {
        val sent = mutableListOf<SentKey>()
        val view = newView(backKeySendsEscape = false, sent = sent)

        assertFalse(view.onKeyPreIme(KeyEvent.KEYCODE_BACK, backEvent(KeyEvent.ACTION_DOWN, flags = 0)))
        assertTrue(sent.isEmpty())
    }

    @Test
    fun `only flag-free back counts as a keyboard back key`() {
        assertTrue(isKeyboardBackKey(KeyEvent.KEYCODE_BACK, flags = 0))
        assertTrue(isKeyboardBackKey(KeyEvent.KEYCODE_BACK, flags = KeyEvent.FLAG_FALLBACK))
        assertFalse(isKeyboardBackKey(KeyEvent.KEYCODE_BACK, flags = KeyEvent.FLAG_VIRTUAL_HARD_KEY))
        assertFalse(isKeyboardBackKey(KeyEvent.KEYCODE_ESCAPE, flags = 0))
    }
}
