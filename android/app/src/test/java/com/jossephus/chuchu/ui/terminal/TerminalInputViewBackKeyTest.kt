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
 * The "back key sends esc" setting: a typing keyboard's Back (HyperOS reports the Xiaomi
 * keyboard's Esc as Back) must reach the terminal as ESC, while every other Back source
 * keeps navigating.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class TerminalInputViewBackKeyTest {

    private data class SentKey(val key: Int, val action: Int)

    /** Device id of the Xiaomi keyboard on the test Pad; any real keyboard has a positive id. */
    private val keyboardDeviceId = 9

    private fun newView(
        backKeySendsEscape: Boolean,
        sent: MutableList<SentKey>,
        fromTypingKeyboard: Boolean,
    ): TerminalInputView {
        val context = ApplicationProvider.getApplicationContext<Application>()
        return TerminalInputView(context).apply {
            this.backKeySendsEscape = backKeySendsEscape
            isFromTypingKeyboard = { fromTypingKeyboard }
            onTerminalKey = { key, _, _, action, _ -> sent += SentKey(key, action) }
        }
    }

    private fun backEvent(action: Int, deviceId: Int, flags: Int): KeyEvent =
        KeyEvent(
            0L,
            0L,
            action,
            KeyEvent.KEYCODE_BACK,
            0,
            0,
            deviceId,
            0,
            flags,
            InputDevice.SOURCE_KEYBOARD,
        )

    private fun TerminalInputView.pressBack(deviceId: Int, flags: Int): List<Boolean> =
        listOf(
            onKeyPreIme(KeyEvent.KEYCODE_BACK, backEvent(KeyEvent.ACTION_DOWN, deviceId, flags)),
            onKeyPreIme(KeyEvent.KEYCODE_BACK, backEvent(KeyEvent.ACTION_UP, deviceId, flags)),
        )

    @Test
    fun `typing keyboard back sends escape press and release when enabled`() {
        val sent = mutableListOf<SentKey>()
        val view = newView(backKeySendsEscape = true, sent = sent, fromTypingKeyboard = true)

        assertEquals(listOf(true, true), view.pressBack(keyboardDeviceId, flags = 0))

        val escape = TerminalSpecialKey.Escape.engineKey
        assertEquals(
            listOf(SentKey(escape, GhosttyKeyAction.Press), SentKey(escape, GhosttyKeyAction.Release)),
            sent,
        )
    }

    @Test
    fun `nav bar and gesture back keep navigating`() {
        val sent = mutableListOf<SentKey>()
        // Even if the device check were fooled, the virtual-hard-key flag rules it out.
        val view = newView(backKeySendsEscape = true, sent = sent, fromTypingKeyboard = true)
        val navFlags = KeyEvent.FLAG_FROM_SYSTEM or KeyEvent.FLAG_VIRTUAL_HARD_KEY

        assertEquals(listOf(false, false), view.pressBack(KeyCharacterMap.VIRTUAL_KEYBOARD, navFlags))
        assertTrue(sent.isEmpty())
    }

    @Test
    fun `accessibility back on the virtual keyboard keeps navigating`() {
        val sent = mutableListOf<SentKey>()
        val view = TerminalInputView(ApplicationProvider.getApplicationContext<Application>()).apply {
            backKeySendsEscape = true
            onTerminalKey = { key, _, _, action, _ -> sent += SentKey(key, action) }
        }

        // TalkBack and Switch Access inject Back with FLAG_FROM_SYSTEM only. The real
        // device check rejects it: the virtual keyboard is not a typing keyboard.
        assertEquals(
            listOf(false, false),
            view.pressBack(KeyCharacterMap.VIRTUAL_KEYBOARD, KeyEvent.FLAG_FROM_SYSTEM),
        )
        assertTrue(sent.isEmpty())
    }

    @Test
    fun `back from a mouse, gamepad or phone button keeps navigating`() {
        val sent = mutableListOf<SentKey>()
        val view = newView(backKeySendsEscape = true, sent = sent, fromTypingKeyboard = false)

        assertEquals(listOf(false, false), view.pressBack(keyboardDeviceId, flags = 0))
        assertTrue(sent.isEmpty())
    }

    @Test
    fun `typing keyboard back navigates when the setting is off`() {
        val sent = mutableListOf<SentKey>()
        val view = newView(backKeySendsEscape = false, sent = sent, fromTypingKeyboard = true)

        assertEquals(listOf(false, false), view.pressBack(keyboardDeviceId, flags = 0))
        assertTrue(sent.isEmpty())
    }

    @Test
    fun `only a typing keyboard back without the virtual flag counts`() {
        assertTrue(isKeyboardBackKey(KeyEvent.KEYCODE_BACK, flags = 0, fromTypingKeyboard = true))
        assertFalse(isKeyboardBackKey(KeyEvent.KEYCODE_BACK, flags = 0, fromTypingKeyboard = false))
        assertFalse(
            isKeyboardBackKey(KeyEvent.KEYCODE_BACK, KeyEvent.FLAG_VIRTUAL_HARD_KEY, fromTypingKeyboard = true),
        )
        assertFalse(isKeyboardBackKey(KeyEvent.KEYCODE_ESCAPE, flags = 0, fromTypingKeyboard = true))
        assertFalse(isTypingKeyboard(null))
    }
}
