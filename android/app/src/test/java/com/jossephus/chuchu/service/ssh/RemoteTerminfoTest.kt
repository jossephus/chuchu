package com.jossephus.chuchu.service.ssh

import java.io.File
import java.nio.file.Files
import java.util.concurrent.TimeUnit
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

class RemoteTerminfoTest {

    @Test
    fun `status is read from the last status line, ignoring login noise`() {
        val output = "Welcome to host\nCHUCHU_TERMINFO=missing\nlast login: today\nCHUCHU_TERMINFO=installed\n"
        assertEquals(RemoteTerminfo.Status.Installed, RemoteTerminfo.parseStatus(output))
        assertEquals(RemoteTerminfo.Status.Present, RemoteTerminfo.parseStatus("  CHUCHU_TERMINFO=present \r\n"))
    }

    @Test
    fun `no or unknown status means unknown`() {
        assertNull(RemoteTerminfo.parseStatus(""))
        assertNull(RemoteTerminfo.parseStatus("sh: infocmp: not found\n"))
        assertNull(RemoteTerminfo.parseStatus("CHUCHU_TERMINFO=maybe\n"))
    }

    @Test
    fun `only a confirmed entry keeps xterm-ghostty`() {
        assertEquals("xterm-ghostty", RemoteTerminfo.termFor(RemoteTerminfo.Status.Present))
        assertEquals("xterm-ghostty", RemoteTerminfo.termFor(RemoteTerminfo.Status.Installed))
        assertEquals("xterm-256color", RemoteTerminfo.termFor(RemoteTerminfo.Status.Missing))
        assertEquals("xterm-256color", RemoteTerminfo.termFor(null))
    }

    @Test
    fun `stdin payload ends with the end marker line`() {
        val payload = String(RemoteTerminfo.stdinPayload("xterm-ghostty|x,\n\tam,\n\n"), Charsets.US_ASCII)
        assertEquals("xterm-ghostty|x,\n\tam,\nCHUCHU_TERMINFO_END\n", payload)
    }

    @Test
    fun `commands select the mode`() {
        assertTrue(RemoteTerminfo.command(install = true).endsWith("' chuchu-terminfo install"))
        assertTrue(RemoteTerminfo.command(install = false).endsWith("' chuchu-terminfo check"))
    }
}

/**
 * Runs the real command under `sh`, the way a server's login shell would, against a
 * throwaway HOME. Uses a minimal stand-in entry, since the Ghostty source comes from
 * the native library. Skipped where sh, tic or infocmp is missing, or where the
 * system terminfo already has xterm-ghostty (nothing to install then).
 */
class RemoteTerminfoScriptTest {

    private val home: File = Files.createTempDirectory("chuchu-terminfo-home").toFile()

    private val fakeSource = "xterm-ghostty|chuchu test entry,\n\tam,\n\tcols#80,\n"

    @After
    fun tearDown() {
        home.deleteRecursively()
    }

    private fun hasTool(name: String): Boolean =
        run("command -v $name >/dev/null 2>&1", ByteArray(0)).exitCode == 0

    private data class Result(val exitCode: Int, val stdout: String)

    private fun run(command: String, stdin: ByteArray, path: String = "/usr/bin:/bin"): Result {
        val process =
            ProcessBuilder("/bin/sh", "-c", command)
                .apply {
                    environment().clear()
                    environment()["HOME"] = home.path
                    environment()["PATH"] = path
                }
                .redirectErrorStream(true)
                .start()
        process.outputStream.use { it.write(stdin) }
        check(process.waitFor(20, TimeUnit.SECONDS)) { "command timed out" }
        return Result(process.exitValue(), process.inputStream.bufferedReader().readText())
    }

    private fun status(install: Boolean, path: String = "/usr/bin:/bin"): RemoteTerminfo.Status? {
        val stdin = if (install) RemoteTerminfo.stdinPayload(fakeSource) else ByteArray(0)
        return RemoteTerminfo.parseStatus(run(RemoteTerminfo.command(install), stdin, path).stdout)
    }

    private fun assumeToolsAndNoSystemEntry() {
        assumeTrue(File("/bin/sh").canExecute())
        assumeTrue(hasTool("tic") && hasTool("infocmp") && hasTool("sed"))
        assumeTrue(run("infocmp xterm-ghostty >/dev/null 2>&1", ByteArray(0)).exitCode != 0)
    }

    @Test
    fun `installs a missing entry into HOME, then finds it`() {
        assumeToolsAndNoSystemEntry()

        assertEquals(RemoteTerminfo.Status.Missing, status(install = false))
        assertEquals(RemoteTerminfo.Status.Installed, status(install = true))
        assertTrue(home.resolve(".terminfo").walk().any { it.name == "xterm-ghostty" })
        assertEquals(RemoteTerminfo.Status.Present, status(install = false))
    }

    @Test
    fun `reports missing when the server has no tic`() {
        assumeToolsAndNoSystemEntry()
        // Only the tools the script needs besides tic.
        val bin = home.resolve("bin").apply { mkdirs() }
        for (tool in listOf("sh", "infocmp", "sed", "mkdir")) {
            val target = run("command -v $tool", ByteArray(0)).stdout.trim()
            Files.createSymbolicLink(bin.resolve(tool).toPath(), File(target).toPath())
        }

        assertEquals(RemoteTerminfo.Status.Missing, status(install = true, path = bin.path))
    }
}
