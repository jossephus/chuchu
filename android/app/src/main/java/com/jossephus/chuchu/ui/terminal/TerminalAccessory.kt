package com.jossephus.chuchu.ui.terminal

enum class TerminalModifier {
    Ctrl,
    Alt,
    Shift,
    Cmd,
}

/** Ghostty modifier bit for Shift, as used by [ModifierState.terminalMods]. */
internal const val SHIFT_MOD = 1 shl 0

/**
 * Accessory-bar modifiers. By default a tapped modifier stays on until tapped again.
 * With [oneShot], a tapped modifier applies to the next key only, and a long-pressed
 * one is [locked] on until tapped again.
 */
data class ModifierState(
    val ctrl: Boolean = false,
    val alt: Boolean = false,
    val shift: Boolean = false,
    val cmd: Boolean = false,
    val oneShot: Boolean = false,
    val locked: Set<TerminalModifier> = emptySet(),
) {
    fun toggle(modifier: TerminalModifier): ModifierState =
        if (isEnabled(modifier)) deactivate(modifier) else activate(modifier)

    fun toggleLock(modifier: TerminalModifier): ModifierState =
        if (modifier in locked) deactivate(modifier) else activate(modifier).copy(locked = locked + modifier)

    fun isLocked(modifier: TerminalModifier): Boolean = modifier in locked

    /** Drops the modifiers that applied to a single key; a no-op unless [oneShot]. */
    fun consumeOneShot(): ModifierState =
        if (!oneShot) {
            this
        } else {
            copy(
                ctrl = ctrl && TerminalModifier.Ctrl in locked,
                alt = alt && TerminalModifier.Alt in locked,
                shift = shift && TerminalModifier.Shift in locked,
                cmd = cmd && TerminalModifier.Cmd in locked,
            )
        }

    fun isEnabled(modifier: TerminalModifier): Boolean = when (modifier) {
        TerminalModifier.Ctrl -> ctrl
        TerminalModifier.Alt -> alt
        TerminalModifier.Shift -> shift
        TerminalModifier.Cmd -> cmd
    }

    fun hasActiveModifiers(): Boolean = ctrl || alt || shift || cmd

    fun terminalMods(): Int {
        var mods = 0
        if (shift) mods = mods or SHIFT_MOD
        if (ctrl) mods = mods or (1 shl 1) // ctrl
        if (alt) mods = mods or (1 shl 2)  // alt
        if (cmd) mods = mods or (1 shl 3)  // super
        return mods
    }

    fun applyToText(text: String): String {
        if (text.isEmpty()) return text

        val first = if (ctrl) ctrlModifiedChar(text[0]) else text[0].toString()
        val metaWrapped = if (alt) "\u001b$first" else first
        return metaWrapped + text.substring(1)
    }

    /**
     * Pairs each part of an IME commit with the modifiers it gets. An IME can commit
     * several characters at once (a suggestion, swipe typing, voice input), and an armed
     * one-shot modifier belongs to the first of them only; locked modifiers cover all.
     */
    fun textRuns(text: String): List<Pair<String, ModifierState>> {
        val afterFirstKey = consumeOneShot()
        if (afterFirstKey == this || text.isEmpty()) return listOf(text to this)
        val firstKeyEnd = text.offsetByCodePoints(0, 1)
        if (firstKeyEnd == text.length) return listOf(text to this)
        return listOf(
            text.substring(0, firstKeyEnd) to this,
            text.substring(firstKeyEnd) to afterFirstKey,
        )
    }

    private fun activate(modifier: TerminalModifier): ModifierState = when (modifier) {
        TerminalModifier.Ctrl -> copy(ctrl = true)
        TerminalModifier.Alt -> copy(alt = true)
        TerminalModifier.Shift -> copy(shift = true)
        TerminalModifier.Cmd -> copy(cmd = true)
    }

    private fun deactivate(modifier: TerminalModifier): ModifierState {
        val unlocked = locked - modifier
        return when (modifier) {
            TerminalModifier.Ctrl -> copy(ctrl = false, locked = unlocked)
            TerminalModifier.Alt -> copy(alt = false, locked = unlocked)
            TerminalModifier.Shift -> copy(shift = false, locked = unlocked)
            TerminalModifier.Cmd -> copy(cmd = false, locked = unlocked)
        }
    }

    private fun ctrlModifiedChar(char: Char): String {
        val code = when (char) {
            '@' -> 0
            '[' -> 27
            '\\' -> 28
            ']' -> 29
            '^' -> 30
            '_' -> 31
            in 'a'..'z' -> char.code - 96
            in 'A'..'Z' -> char.code - 64
            else -> char.code
        }
        return code.toChar().toString()
    }
}

enum class TerminalSpecialKey(
    val label: String,
    val engineKey: Int,
    val isRepeatable: Boolean = false,
) {
    Escape("Esc", GhosttyKey.escape),
    Tab("Tab", GhosttyKey.tab),
    Enter("Enter", GhosttyKey.enter),
    Up("↑", GhosttyKey.arrowUp, isRepeatable = true),
    Down("↓", GhosttyKey.arrowDown, isRepeatable = true),
    Left("←", GhosttyKey.arrowLeft, isRepeatable = true),
    Right("→", GhosttyKey.arrowRight, isRepeatable = true),
    Home("Home", GhosttyKey.home, isRepeatable = true),
    End("End", GhosttyKey.end, isRepeatable = true),
    PageUp("PgUp", GhosttyKey.pageUp, isRepeatable = true),
    PageDown("PgDn", GhosttyKey.pageDown, isRepeatable = true),
    Insert("Ins", GhosttyKey.insert),
    Delete("Del", GhosttyKey.delete, isRepeatable = true),
    Backspace("⌫", GhosttyKey.backspace, isRepeatable = true),
    F1("F1", GhosttyKey.f1),
    F2("F2", GhosttyKey.f2),
    F3("F3", GhosttyKey.f3),
    F4("F4", GhosttyKey.f4),
    F5("F5", GhosttyKey.f5),
    F6("F6", GhosttyKey.f6),
    F7("F7", GhosttyKey.f7),
    F8("F8", GhosttyKey.f8),
    F9("F9", GhosttyKey.f9),
    F10("F10", GhosttyKey.f10),
    F11("F11", GhosttyKey.f11),
    F12("F12", GhosttyKey.f12),
}

sealed interface AccessoryAction {
    data class ToggleModifier(val modifier: TerminalModifier) : AccessoryAction

    data class LockModifier(val modifier: TerminalModifier) : AccessoryAction

    /** [extraMods] are added to the active modifiers, e.g. Shift for Shift+Tab, without arming them. */
    data class SendSpecialKey(val key: TerminalSpecialKey, val extraMods: Int = 0) : AccessoryAction

    data class SendText(val text: String) : AccessoryAction

    data object Paste : AccessoryAction
}

data class AccessoryKeyItem(
    val id: String,
    val label: String,
    val action: AccessoryAction,
)

data class AccessoryKeyGroup(
    val id: String,
    val label: String,
    val children: List<AccessoryKeyItem>,
)

sealed interface ResolvedAccessoryEntry {
    val id: String
    val label: String

    data class Single(val item: AccessoryKeyItem) : ResolvedAccessoryEntry {
        override val id: String get() = item.id
        override val label: String get() = item.label
    }

    data class Group(val group: AccessoryKeyGroup) : ResolvedAccessoryEntry {
        override val id: String get() = group.id
        override val label: String get() = group.label
    }
}

data class AccessoryDispatchResult(
    val modifierState: ModifierState,
    val text: String? = null,
    val specialKey: TerminalSpecialKey? = null,
    /** Ghostty modifier bits to send with [specialKey]. */
    val specialKeyMods: Int = 0,
    val shouldPaste: Boolean = false,
    val suppressImeInput: Boolean = false,
)

object TerminalAccessoryDispatcher {
    fun dispatch(
        action: AccessoryAction,
        modifierState: ModifierState,
    ): AccessoryDispatchResult = when (action) {
        is AccessoryAction.ToggleModifier -> AccessoryDispatchResult(
            modifierState = modifierState.toggle(action.modifier),
        )

        is AccessoryAction.LockModifier -> AccessoryDispatchResult(
            modifierState = modifierState.toggleLock(action.modifier),
        )

        is AccessoryAction.SendSpecialKey -> AccessoryDispatchResult(
            modifierState = modifierState.consumeOneShot(),
            specialKey = action.key,
            specialKeyMods = modifierState.terminalMods() or action.extraMods,
            suppressImeInput = true,
        )

        is AccessoryAction.SendText -> AccessoryDispatchResult(
            modifierState = modifierState.consumeOneShot(),
            text = modifierState.applyToText(action.text),
        )

        AccessoryAction.Paste -> AccessoryDispatchResult(
            modifierState = modifierState,
            shouldPaste = true,
        )
    }
}

object TerminalAccessoryLayoutStore {
    private val catalogItems: List<AccessoryKeyItem> = listOf(
        AccessoryKeyItem("tab", "Tab", AccessoryAction.SendSpecialKey(TerminalSpecialKey.Tab)),
        AccessoryKeyItem("shift_tab", "S-Tab", AccessoryAction.SendSpecialKey(TerminalSpecialKey.Tab, extraMods = SHIFT_MOD)),
        AccessoryKeyItem("ctrl_b", "C-b", AccessoryAction.SendText("\u0002")),
        AccessoryKeyItem("enter", TerminalSpecialKey.Enter.label, AccessoryAction.SendSpecialKey(TerminalSpecialKey.Enter)),
        AccessoryKeyItem("space", "Space", AccessoryAction.SendText(" ")),
        AccessoryKeyItem("escape", "Esc", AccessoryAction.SendSpecialKey(TerminalSpecialKey.Escape)),
        AccessoryKeyItem("ctrl", "Ctrl", AccessoryAction.ToggleModifier(TerminalModifier.Ctrl)),
        AccessoryKeyItem("cmd", "Cmd", AccessoryAction.ToggleModifier(TerminalModifier.Cmd)),
        AccessoryKeyItem("alt", "Alt", AccessoryAction.ToggleModifier(TerminalModifier.Alt)),
        AccessoryKeyItem("shift", "Shift", AccessoryAction.ToggleModifier(TerminalModifier.Shift)),
        AccessoryKeyItem("up", TerminalSpecialKey.Up.label, AccessoryAction.SendSpecialKey(TerminalSpecialKey.Up)),
        AccessoryKeyItem("down", TerminalSpecialKey.Down.label, AccessoryAction.SendSpecialKey(TerminalSpecialKey.Down)),
        AccessoryKeyItem("left", TerminalSpecialKey.Left.label, AccessoryAction.SendSpecialKey(TerminalSpecialKey.Left)),
        AccessoryKeyItem("right", TerminalSpecialKey.Right.label, AccessoryAction.SendSpecialKey(TerminalSpecialKey.Right)),
        AccessoryKeyItem("home", TerminalSpecialKey.Home.label, AccessoryAction.SendSpecialKey(TerminalSpecialKey.Home)),
        AccessoryKeyItem("end", TerminalSpecialKey.End.label, AccessoryAction.SendSpecialKey(TerminalSpecialKey.End)),
        AccessoryKeyItem("page_up", TerminalSpecialKey.PageUp.label, AccessoryAction.SendSpecialKey(TerminalSpecialKey.PageUp)),
        AccessoryKeyItem("page_down", TerminalSpecialKey.PageDown.label, AccessoryAction.SendSpecialKey(TerminalSpecialKey.PageDown)),
        AccessoryKeyItem("insert", TerminalSpecialKey.Insert.label, AccessoryAction.SendSpecialKey(TerminalSpecialKey.Insert)),
        AccessoryKeyItem("delete", TerminalSpecialKey.Delete.label, AccessoryAction.SendSpecialKey(TerminalSpecialKey.Delete)),
        AccessoryKeyItem("backspace", TerminalSpecialKey.Backspace.label, AccessoryAction.SendSpecialKey(TerminalSpecialKey.Backspace)),
        AccessoryKeyItem("minus", "-", AccessoryAction.SendText("-")),
        AccessoryKeyItem("slash", "/", AccessoryAction.SendText("/")),
        AccessoryKeyItem("f1", TerminalSpecialKey.F1.label, AccessoryAction.SendSpecialKey(TerminalSpecialKey.F1)),
        AccessoryKeyItem("f2", TerminalSpecialKey.F2.label, AccessoryAction.SendSpecialKey(TerminalSpecialKey.F2)),
        AccessoryKeyItem("f3", TerminalSpecialKey.F3.label, AccessoryAction.SendSpecialKey(TerminalSpecialKey.F3)),
        AccessoryKeyItem("f4", TerminalSpecialKey.F4.label, AccessoryAction.SendSpecialKey(TerminalSpecialKey.F4)),
        AccessoryKeyItem("f5", TerminalSpecialKey.F5.label, AccessoryAction.SendSpecialKey(TerminalSpecialKey.F5)),
        AccessoryKeyItem("f6", TerminalSpecialKey.F6.label, AccessoryAction.SendSpecialKey(TerminalSpecialKey.F6)),
        AccessoryKeyItem("f7", TerminalSpecialKey.F7.label, AccessoryAction.SendSpecialKey(TerminalSpecialKey.F7)),
        AccessoryKeyItem("f8", TerminalSpecialKey.F8.label, AccessoryAction.SendSpecialKey(TerminalSpecialKey.F8)),
        AccessoryKeyItem("f9", TerminalSpecialKey.F9.label, AccessoryAction.SendSpecialKey(TerminalSpecialKey.F9)),
        AccessoryKeyItem("f10", TerminalSpecialKey.F10.label, AccessoryAction.SendSpecialKey(TerminalSpecialKey.F10)),
        AccessoryKeyItem("f11", TerminalSpecialKey.F11.label, AccessoryAction.SendSpecialKey(TerminalSpecialKey.F11)),
        AccessoryKeyItem("f12", TerminalSpecialKey.F12.label, AccessoryAction.SendSpecialKey(TerminalSpecialKey.F12)),
        AccessoryKeyItem("paste", "Paste", AccessoryAction.Paste),
    )

    private val compositeGroups: List<AccessoryKeyGroup> = listOf(
        AccessoryKeyGroup(
            id = "digits",
            label = "0-9",
            children = (0..9).map { d ->
                AccessoryKeyItem(
                    id = "digit_$d",
                    label = d.toString(),
                    action = AccessoryAction.SendText(d.toString()),
                )
            },
        ),
    )

    private val catalogById: Map<String, AccessoryKeyItem> = catalogItems.associateBy { it.id }
    private val compositeGroupById: Map<String, AccessoryKeyGroup> = compositeGroups.associateBy { it.id }

    private val defaultLayoutIds: List<String> = listOf(
        "escape",
        "tab",
        "ctrl",
        "cmd",
        "shift",
        "alt",
        "up",
        "down",
        "left",
        "right",
        "enter",
        "space",
    )

    fun defaultEntries(): List<ResolvedAccessoryEntry> = resolveSelectedLayout(defaultLayoutIds)

    fun defaultLayoutIds(): List<String> = defaultLayoutIds

    fun catalog(): List<AccessoryKeyItem> = catalogItems

    fun compositeGroups(): List<AccessoryKeyGroup> = compositeGroups

    /** Creates a printable single-code-point key, reusing an existing catalog key when possible. */
    fun customCharacterItem(text: String): AccessoryKeyItem? {
        if (text.isEmpty()) return null
        val codePoint = text.codePointAt(0)
        if (Character.charCount(codePoint) != text.length ||
            codePoint in 0xD800..0xDFFF ||
            Character.isWhitespace(codePoint) ||
            Character.isSpaceChar(codePoint) ||
            Character.isISOControl(codePoint) ||
            Character.getType(codePoint) == Character.FORMAT.toInt()
        ) return null

        return catalogItems.firstOrNull { (it.action as? AccessoryAction.SendText)?.text == text }
            ?: AccessoryKeyItem("char_${codePoint.toString(16)}", text, AccessoryAction.SendText(text))
    }

    private fun customItemById(id: String): AccessoryKeyItem? {
        if (!id.startsWith("char_")) return null
        val hex = id.substring(5)
        val codePoint = hex.toIntOrNull(16) ?: return null
        if (!Character.isValidCodePoint(codePoint) || codePoint.toString(16) != hex) return null
        val item = customCharacterItem(String(Character.toChars(codePoint))) ?: return null
        return item.takeIf { it.id == id }
    }

    fun allCatalogEntries(): List<ResolvedAccessoryEntry> =
        compositeGroups.map { ResolvedAccessoryEntry.Group(it) } +
            catalogItems.map { ResolvedAccessoryEntry.Single(it) }

    fun resolveSelectedLayout(ids: List<String>): List<ResolvedAccessoryEntry> {
        val seen = HashSet<String>()
        return ids.mapNotNull { id ->
            if (!seen.add(id)) return@mapNotNull null
            catalogById[id]?.let { ResolvedAccessoryEntry.Single(it) }
                ?: compositeGroupById[id]?.let { ResolvedAccessoryEntry.Group(it) }
                ?: customItemById(id)?.let { ResolvedAccessoryEntry.Single(it) }
        }
    }

    fun normalizeIds(ids: List<String>): List<String> {
        val seen = LinkedHashSet<String>()
        ids.forEach { id ->
            if (catalogById.containsKey(id) || compositeGroupById.containsKey(id) || customItemById(id) != null) {
                seen += id
            }
        }
        return seen.toList()
    }
}
