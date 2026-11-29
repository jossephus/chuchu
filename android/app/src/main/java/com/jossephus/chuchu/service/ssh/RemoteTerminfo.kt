package com.jossephus.chuchu.service.ssh

/**
 * Makes sure an SSH server can describe the terminal Chuchu reports as TERM.
 *
 * Chuchu is a Ghostty terminal and reports `xterm-ghostty`, but many servers don't
 * ship that terminfo entry (Debian 13's ncurses-term doesn't). Shells then can't
 * edit the command line: zsh answers Backspace with a lone space, and tmux refuses
 * to start. Before the shell opens, one exec command checks for the entry and, if
 * allowed, compiles Ghostty's source into `~/.terminfo` with `tic`, as Ghostty's own
 * `ssh-terminfo` shell integration does. A server that still lacks it gets
 * `xterm-256color`.
 */
object RemoteTerminfo {
    const val GHOSTTY_TERM = "xterm-ghostty"
    const val FALLBACK_TERM = "xterm-256color"

    /** Ends the source on the exec channel's stdin; the channel itself never sends EOF. */
    const val END_MARKER = "CHUCHU_TERMINFO_END"

    private const val STATUS_PREFIX = "CHUCHU_TERMINFO="

    enum class Status(val word: String) {
        /** The server already had the entry. */
        Present("present"),

        /** Chuchu just installed it into `~/.terminfo`. */
        Installed("installed"),

        /** Still missing: no `tic`, install not allowed, or `tic` failed. */
        Missing("missing"),
    }

    // Runs under `sh` whatever the login shell is, and reads the source from stdin up
    // to END_MARKER rather than taking it as an argument: fish, for one, rewrites `\\`
    // inside single quotes, which terminfo strings are full of. The final infocmp
    // proves the entry is found, not just that tic exited 0.
    private const val SCRIPT =
        "if infocmp $GHOSTTY_TERM >/dev/null 2>&1; then s=present; " +
            "elif [ \"\$1\" = install ] && command -v tic >/dev/null 2>&1 && " +
            "mkdir -p \"\$HOME/.terminfo\" && " +
            "sed -n \"/^$END_MARKER\\\$/q;p\" | tic -x -o \"\$HOME/.terminfo\" - >/dev/null 2>&1 && " +
            "infocmp $GHOSTTY_TERM >/dev/null 2>&1; then s=installed; " +
            "else s=missing; fi; " +
            "printf \"$STATUS_PREFIX%s\\n\" \"\$s\""

    /** The exec command; with [install] it reads [stdinPayload] from stdin. */
    fun command(install: Boolean): String {
        // The script is single-quoted for the login shell, so it must not contain one.
        check('\'' !in SCRIPT)
        val mode = if (install) "install" else "check"
        return "sh -c '$SCRIPT' chuchu-terminfo $mode"
    }

    /** What to write to the exec channel's stdin for an install. */
    fun stdinPayload(source: String): ByteArray =
        (source.trimEnd() + "\n" + END_MARKER + "\n").toByteArray(Charsets.US_ASCII)

    /**
     * Reads the status line from the command's output. Login shells may print other
     * text around it; null means no status came back at all.
     */
    fun parseStatus(output: String): Status? {
        val word =
            output.lineSequence()
                .map(String::trim)
                .lastOrNull { it.startsWith(STATUS_PREFIX) }
                ?.removePrefix(STATUS_PREFIX)
                ?: return null
        return Status.entries.firstOrNull { it.word == word }
    }

    /**
     * TERM to request for the shell. Without a confirmed entry, xterm-256color is the
     * safe choice: an unknown TERM breaks line editing, while xterm-256color only
     * loses a few Ghostty extras such as styled underlines.
     */
    fun termFor(status: Status?): String =
        when (status) {
            Status.Present, Status.Installed -> GHOSTTY_TERM
            Status.Missing, null -> FALLBACK_TERM
        }
}
