package com.ai.assistance.operit.core.tools.defaultTool.standard

import java.util.Base64
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TermuxShellEnvironmentTest {
    private val files = "/data/data/com.termux/files"

    private fun script(wrapper: String): String {
        val payload = wrapper.substringAfter("printf %s ").substringBefore(" | /system/bin/base64")
        return String(Base64.getDecoder().decode(payload), Charsets.UTF_8)
    }

    @Test
    fun scriptStaysOutOfRootParsingAndChecksRunFirst() {
        val command = "cat <<'EOF'\nrun-as app sh -c 'quoted'\nEOF\ngit status"
        val wrapper = TermuxShellEnvironment.build(10555, files, command, "项目/a'b c", "git,mktemp git")
        assertTrue(wrapper.startsWith("/system/bin/su -M -g 10555 -G 3003 -G 10555 10555 -c "))
        assertTrue(wrapper.contains("TMPDIR=$files/usr/tmp"))
        assertTrue(wrapper.contains("GIT_TERMINAL_PROMPT=0"))
        assertFalse(wrapper.contains("run-as"))
        val body = script(wrapper)
        assertTrue(body.startsWith("cd -- '$files/home/项目/a'\\''b c' || exit 72\n"))
        assertTrue(body.contains("command -v -- mktemp"))
        assertEquals(1, body.lines().count { it.startsWith("command -v -- git ") })
        assertTrue(body.endsWith(command))
    }

    @Test
    fun rejectsInvalidIdentityOrProgramNames() {
        assertTrue(runCatching { TermuxShellEnvironment.build(0, files, "id", "", "") }.isFailure)
        assertTrue(runCatching { TermuxShellEnvironment.build(10555, files, "id", "", "git;id") }.isFailure)
    }

    @Test
    fun absoluteWorkingDirectoryIsNotPrefixedWithHome() {
        val wrapper = TermuxShellEnvironment.build(10555, files, "pwd", "/sdcard/Download", "")
        assertEquals("cd -- '/sdcard/Download' || exit 72\npwd", script(wrapper))
    }
}
