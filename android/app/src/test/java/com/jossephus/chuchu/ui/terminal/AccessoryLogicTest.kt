package com.jossephus.chuchu.ui.terminal

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Focused tests for pure accessory-bar logic:
 * sticky and one-shot modifiers, catalog entries, and dispatch behavior.
 *
 * These test only Kotlin/non-Android APIs so they run as plain JUnit.
 */
class AccessoryLogicTest {

    // ── ModifierState ──────────────────────────────────────────────────────

    @Test
    fun `toggle each modifier independently`() {
        val s0 = ModifierState()
        assertFalse(s0.hasActiveModifiers())

        val s1 = s0.toggle(TerminalModifier.Ctrl)
        assertTrue(s1.ctrl)
        assertFalse(s1.alt)
        assertFalse(s1.shift)
        assertFalse(s1.cmd)
        assertTrue(s1.hasActiveModifiers())

        val s2 = s1.toggle(TerminalModifier.Ctrl)
        assertFalse(s2.ctrl)
        assertFalse(s2.hasActiveModifiers())

        val s3 = s2.toggle(TerminalModifier.Alt).toggle(TerminalModifier.Shift)
        assertTrue(s3.alt)
        assertTrue(s3.shift)
        assertFalse(s3.ctrl)
        assertFalse(s3.cmd)
    }

    @Test
    fun `isEnabled returns correct values`() {
        val s = ModifierState(ctrl = true, alt = false, shift = true, cmd = false)
        assertTrue(s.isEnabled(TerminalModifier.Ctrl))
        assertFalse(s.isEnabled(TerminalModifier.Alt))
        assertTrue(s.isEnabled(TerminalModifier.Shift))
        assertFalse(s.isEnabled(TerminalModifier.Cmd))
    }

    @Test
    fun `terminalMods encodes bits correctly`() {
        assertEquals(0, ModifierState().terminalMods())
        assertEquals(1, ModifierState(shift = true).terminalMods())   // bit 0
        assertEquals(2, ModifierState(ctrl = true).terminalMods())    // bit 1
        assertEquals(4, ModifierState(alt = true).terminalMods())    // bit 2
        assertEquals(8, ModifierState(cmd = true).terminalMods())    // bit 3
        assertEquals(15, ModifierState(ctrl = true, alt = true, shift = true, cmd = true).terminalMods())
    }

    @Test
    fun `applyToText returns original for empty or no modifiers`() {
        assertEquals("", ModifierState().applyToText(""))
        assertEquals("hello", ModifierState().applyToText("hello"))
    }

    @Test
    fun `applyToText ctrl-modifies first char lower case`() {
        // ctrl+a -> SOH (0x01)
        val result = ModifierState(ctrl = true).applyToText("ab")
        assertEquals(0x01.toChar().toString() + "b", result)
    }

    @Test
    fun `applyToText ctrl-modifies first char upper case`() {
        // ctrl+A -> SOH (0x01)
        val result = ModifierState(ctrl = true).applyToText("Ab")
        assertEquals(0x01.toChar().toString() + "b", result)
    }

    @Test
    fun `applyToText ctrl C is ETX`() {
        assertEquals(0x03.toChar().toString(), ModifierState(ctrl = true).applyToText("c"))
    }

    @Test
    fun `applyToText alt wraps in escape prefix`() {
        val result = ModifierState(alt = true).applyToText("xy")
        assertEquals("\u001bxy", result)
    }

    @Test
    fun `applyToText ctrl+alt combines both`() {
        val result = ModifierState(ctrl = true, alt = true).applyToText("a")
        assertEquals("\u001b${0x01.toChar()}", result)
    }

    // ── TerminalAccessoryDispatcher ───────────────────────────────────────

    @Test
    fun `dispatch ToggleModifier toggles and preserves other modifiers`() {
        val s0 = ModifierState(ctrl = true)
        val r = TerminalAccessoryDispatcher.dispatch(
            AccessoryAction.ToggleModifier(TerminalModifier.Alt),
            s0,
        )
        assertTrue(r.modifierState.ctrl)   // preserved
        assertTrue(r.modifierState.alt)    // toggled on
        assertNull(r.specialKey)
        assertNull(r.text)
        assertFalse(r.shouldPaste)
        assertFalse(r.suppressImeInput)
    }

    @Test
    fun `dispatch SendSpecialKey preserves modifiers and sets suppressImeInput`() {
        val s = ModifierState(shift = true)
        val r = TerminalAccessoryDispatcher.dispatch(
            AccessoryAction.SendSpecialKey(TerminalSpecialKey.Tab),
            s,
        )
        assertTrue(r.modifierState.shift)   // sticky — preserved
        assertEquals(TerminalSpecialKey.Tab, r.specialKey)
        assertEquals(1, r.specialKeyMods) // shift bit sent with the key
        assertTrue(r.suppressImeInput)
        assertNull(r.text)
        assertFalse(r.shouldPaste)
    }

    @Test
    fun `dispatch SendText applies modifier to text`() {
        val s = ModifierState(ctrl = true)
        val r = TerminalAccessoryDispatcher.dispatch(
            AccessoryAction.SendText("a"),
            s,
        )
        assertTrue(r.modifierState.ctrl)   // sticky — preserved
        assertEquals(0x01.toChar().toString(), r.text)
        assertNull(r.specialKey)
        assertFalse(r.shouldPaste)
    }

    @Test
    fun `dispatch Paste returns shouldPaste and preserves modifiers`() {
        val s = ModifierState(alt = true)
        val r = TerminalAccessoryDispatcher.dispatch(
            AccessoryAction.Paste,
            s,
        )
        assertTrue(r.modifierState.alt)   // sticky — preserved
        assertTrue(r.shouldPaste)
        assertNull(r.specialKey)
        assertNull(r.text)
        assertFalse(r.suppressImeInput)
    }

    @Test
    fun `one-shot modifier applies to the next key only`() {
        val armed = ModifierState(oneShot = true).toggle(TerminalModifier.Ctrl)
        val text = TerminalAccessoryDispatcher.dispatch(AccessoryAction.SendText("a"), armed)
        assertEquals(0x01.toChar().toString(), text.text)
        assertFalse(text.modifierState.ctrl)
        assertTrue(text.modifierState.oneShot)

        val key = TerminalAccessoryDispatcher.dispatch(AccessoryAction.SendSpecialKey(TerminalSpecialKey.Tab), armed)
        assertFalse(key.modifierState.ctrl)
    }

    @Test
    fun `locked modifier survives keys until tapped`() {
        val locked = TerminalAccessoryDispatcher.dispatch(
            AccessoryAction.LockModifier(TerminalModifier.Ctrl),
            ModifierState(oneShot = true, alt = true),
        ).modifierState
        assertTrue(locked.isLocked(TerminalModifier.Ctrl))

        val afterKey = TerminalAccessoryDispatcher.dispatch(AccessoryAction.SendText("a"), locked).modifierState
        assertTrue(afterKey.ctrl)
        assertFalse(afterKey.alt)

        val released = afterKey.toggle(TerminalModifier.Ctrl)
        assertFalse(released.ctrl)
        assertFalse(released.isLocked(TerminalModifier.Ctrl))
    }

    @Test
    fun `long-press locks an armed modifier and releases a locked one`() {
        val armed = ModifierState(oneShot = true).toggle(TerminalModifier.Shift)
        val locked = armed.toggleLock(TerminalModifier.Shift)
        assertTrue(locked.shift)
        assertTrue(locked.isLocked(TerminalModifier.Shift))

        val released = locked.toggleLock(TerminalModifier.Shift)
        assertFalse(released.shift)
        assertFalse(released.isLocked(TerminalModifier.Shift))
    }

    @Test
    fun `one-shot modifier covers only the first key of a multi-character commit`() {
        val armed = ModifierState(oneShot = true).toggle(TerminalModifier.Ctrl)
        val released = armed.consumeOneShot()
        assertEquals(listOf("l" to armed, "s" to released), armed.textRuns("ls"))
        assertEquals(listOf("\uD83D\uDE00" to armed, "x" to released), armed.textRuns("\uD83D\uDE00x"))

        val lockedCtrl = ModifierState(oneShot = true).toggleLock(TerminalModifier.Ctrl)
        val rest = lockedCtrl.toggle(TerminalModifier.Alt).textRuns("ls")[1].second
        assertTrue(rest.ctrl)
        assertFalse(rest.alt)

        val sticky = ModifierState().toggle(TerminalModifier.Ctrl)
        assertEquals(listOf("ls" to sticky), sticky.textRuns("ls"))
    }

    // ── Catalog entries ───────────────────────────────────────────────────

    @Test
    fun `catalog contains backspace`() {
        val ids = TerminalAccessoryLayoutStore.catalog().map { it.id }
        assertTrue("catalog must contain backspace", "backspace" in ids)
    }

    @Test
    fun `catalog contains minus`() {
        val ids = TerminalAccessoryLayoutStore.catalog().map { it.id }
        assertTrue("catalog must contain minus", "minus" in ids)
    }

    @Test
    fun `catalog contains slash`() {
        val ids = TerminalAccessoryLayoutStore.catalog().map { it.id }
        assertTrue("catalog must contain slash", "slash" in ids)
    }

    @Test
    fun `backspace key has repeatable flag`() {
        val item = TerminalAccessoryLayoutStore.catalog().first { it.id == "backspace" }
        val key = (item.action as? AccessoryAction.SendSpecialKey)?.key
        assertNotNull(key)
        assertTrue("Backspace must be repeatable", key!!.isRepeatable)
    }

    @Test
    fun `arrow keys have repeatable flag`() {
        for (id in listOf("up", "down", "left", "right")) {
            val item = TerminalAccessoryLayoutStore.catalog().first { it.id == id }
            val key = (item.action as? AccessoryAction.SendSpecialKey)?.key
            assertNotNull("$id must be a special key", key)
            assertTrue("$id must be repeatable", key!!.isRepeatable)
        }
    }

    @Test
    fun `function keys are not repeatable`() {
        for (id in (1..12).map { "f$it" }) {
            val item = TerminalAccessoryLayoutStore.catalog().first { it.id == id }
            val key = (item.action as? AccessoryAction.SendSpecialKey)?.key
            assertNotNull("$id must be a special key", key)
            assertFalse("$id must not be repeatable", key!!.isRepeatable)
        }
    }

    @Test
    fun `tab and enter are not repeatable`() {
        for (id in listOf("tab", "enter")) {
            val item = TerminalAccessoryLayoutStore.catalog().first { it.id == id }
            val key = (item.action as? AccessoryAction.SendSpecialKey)?.key
            assertNotNull("$id must be a special key", key)
            assertFalse("$id must not be repeatable", key!!.isRepeatable)
        }
    }

    @Test
    fun `shift_tab sends Tab with Shift added to the active modifiers without arming Shift`() {
        val item = TerminalAccessoryLayoutStore.catalog().first { it.id == "shift_tab" }
        val r = TerminalAccessoryDispatcher.dispatch(item.action, ModifierState(ctrl = true))
        assertEquals(TerminalSpecialKey.Tab, r.specialKey)
        assertEquals(3, r.specialKeyMods) // ctrl (bit 1) + shift (bit 0)
        assertFalse(r.modifierState.shift)
    }

    @Test
    fun `ctrl_b sends the tmux prefix byte`() {
        val item = TerminalAccessoryLayoutStore.catalog().first { it.id == "ctrl_b" }
        val r = TerminalAccessoryDispatcher.dispatch(item.action, ModifierState())
        assertEquals("\u0002", r.text)
    }

    // ── Layout store ──────────────────────────────────────────────────────

    @Test
    fun `defaultEntries includes expected keys`() {
        val layout = TerminalAccessoryLayoutStore.defaultEntries()
        val ids = layout.map { it.id }
        assertTrue("escape" in ids)
        assertTrue("up" in ids)
        assertTrue("down" in ids)
        assertTrue("ctrl" in ids)
        assertTrue("cmd" in ids)
    }

    @Test
    fun `defaultEntries does not include the digits group by default`() {
        val layout = TerminalAccessoryLayoutStore.defaultEntries()
        val ids = layout.map { it.id }
        assertFalse("digits" in ids)
    }

    @Test
    fun `normalizeIds removes unknown ids and deduplicates`() {
        val result = TerminalAccessoryLayoutStore.normalizeIds(
            listOf("escape", "unknown", "tab", "escape", "nope"),
        )
        assertEquals(listOf("escape", "tab"), result)
    }

    @Test
    fun `normalizeIds keeps composite group ids`() {
        val result = TerminalAccessoryLayoutStore.normalizeIds(
            listOf("digits", "escape", "digits", "bogus"),
        )
        assertEquals(listOf("digits", "escape"), result)
    }

    @Test
    fun `resolveSelectedLayout returns entries for valid ids`() {
        val entries = TerminalAccessoryLayoutStore.resolveSelectedLayout(
            listOf("escape", "ctrl", "up"),
        )
        assertEquals(3, entries.size)
        assertEquals("escape", entries[0].id)
        assertEquals("ctrl", entries[1].id)
        assertEquals("up", entries[2].id)
        assertTrue(entries.all { it is ResolvedAccessoryEntry.Single })
    }

    @Test
    fun `resolveSelectedLayout returns a Group entry for a composite id`() {
        val entries = TerminalAccessoryLayoutStore.resolveSelectedLayout(listOf("digits"))
        assertEquals(1, entries.size)
        val group = entries.first()
        assertTrue("digits must resolve to a Group", group is ResolvedAccessoryEntry.Group)
        assertEquals("0-9", group.label)
    }

    @Test
    fun `resolveSelectedLayout with empty list returns empty`() {
        val entries = TerminalAccessoryLayoutStore.resolveSelectedLayout(emptyList())
        assertTrue(entries.isEmpty())
    }

    @Test
    fun `custom characters survive comma separated storage with order and deduplication`() {
        val characters = listOf("`", ",", "?", "é", "\uD83D\uDE80")
        val items = characters.map { requireNotNull(TerminalAccessoryLayoutStore.customCharacterItem(it)) }
        assertEquals(listOf("char_60", "char_2c", "char_3f", "char_e9", "char_1f680"), items.map { it.id })
        val selected = listOf("digits", items[1].id, "slash") + items.map { it.id } + "unknown"
        val restored = selected.joinToString(",").split(",")
        val expectedIds = listOf("digits", "char_2c", "slash", "char_60", "char_3f", "char_e9", "char_1f680")
        assertEquals(expectedIds, TerminalAccessoryLayoutStore.normalizeIds(restored))
        val entries = TerminalAccessoryLayoutStore.resolveSelectedLayout(restored)
        assertEquals(expectedIds, entries.map { it.id })
        for (item in items) {
            val restoredItem = (entries.first { it.id == item.id } as ResolvedAccessoryEntry.Single).item
            assertEquals(item, restoredItem)
            assertEquals(item.label, TerminalAccessoryDispatcher.dispatch(restoredItem.action, ModifierState()).text)
        }
    }

    @Test
    fun `custom backtick dispatch sends exactly one byte without Enter`() {
        val item = requireNotNull(TerminalAccessoryLayoutStore.customCharacterItem("`"))
        val restored = TerminalAccessoryLayoutStore.resolveSelectedLayout(listOf(item.id)).single()
            as ResolvedAccessoryEntry.Single
        val result = TerminalAccessoryDispatcher.dispatch(restored.item.action, ModifierState())
        assertEquals("`", result.text)
        assertEquals(listOf(0x60.toByte()), result.text!!.toByteArray(Charsets.UTF_8).toList())
        assertNull(result.specialKey)
        assertFalse(result.shouldPaste)
    }

    @Test
    fun `custom character creation reuses existing text keys`() {
        for ((text, id) in listOf("/" to "slash", "-" to "minus")) {
            val item = TerminalAccessoryLayoutStore.customCharacterItem(text)
            assertTrue(item === TerminalAccessoryLayoutStore.catalog().first { it.id == id })
        }
    }

    @Test
    fun `custom characters reject whitespace controls formatting and multiple code points`() {
        val invalid = listOf(
            "", "ab", "e\u0301", "\uD83D\uDE80x", " ", "\t", "\n", "\r",
            "\u00A0", "\u2007", "\u202F", "\u2028", "\u0000", "\u001B", "\u007F", "\u0085",
            "\u200B", "\u200D", "\u202E", "\uD834\uDD73", "\uD800", "\uDC00", "\uD800x",
        )
        for (text in invalid) {
            assertNull("Must reject ${text.toCharArray().map { it.code }}", TerminalAccessoryLayoutStore.customCharacterItem(text))
        }
    }

    @Test
    fun `custom ids reject malformed noncanonical and invalid character encodings`() {
        val invalid = listOf(
            "char_", "char_060", "char_2C", "char_1F680", "char_+60", "char_-1",
            "char_0x60", "char_60 ", "char_xyz", "char_110000", "char_ffffffffffffffff",
            "char_d800", "char_dfff", "char_20", "char_a0", "char_0", "char_7f",
            "char_200d", "char_e0001", "char_2f", "char_2d",
        )
        for (id in invalid) {
            assertTrue("Must not normalize $id", TerminalAccessoryLayoutStore.normalizeIds(listOf(id)).isEmpty())
            assertTrue("Must not resolve $id", TerminalAccessoryLayoutStore.resolveSelectedLayout(listOf(id)).isEmpty())
        }
    }

    // ── Composite groups ──────────────────────────────────────────────────

    @Test
    fun `compositeGroups exposes digits`() {
        val ids = TerminalAccessoryLayoutStore.compositeGroups().map { it.id }
        assertTrue("digits" in ids)
    }

    @Test
    fun `digits group has ten children 0 through 9`() {
        val digits = TerminalAccessoryLayoutStore.compositeGroups().first { it.id == "digits" }
        assertEquals(10, digits.children.size)
        val labels = digits.children.joinToString("") { it.label }
        assertEquals("0123456789", labels)
        digits.children.forEach { child ->
            val text = (child.action as? AccessoryAction.SendText)?.text
            assertEquals(child.label, text)
        }
    }

    @Test
    fun `allCatalogEntries includes singles and groups`() {
        val entries = TerminalAccessoryLayoutStore.allCatalogEntries()
        val hasSingle = entries.any { it is ResolvedAccessoryEntry.Single }
        val hasGroup = entries.any { it is ResolvedAccessoryEntry.Group }
        assertTrue("catalog must include single keys", hasSingle)
        assertTrue("catalog must include composite groups", hasGroup)
    }

    // ── Paste action convenience ──────────────────────────────────────────

    @Test
    fun `catalog paste item is Paste action`() {
        val item = TerminalAccessoryLayoutStore.catalog().first { it.id == "paste" }
        assertTrue(item.action is AccessoryAction.Paste)
    }
}
