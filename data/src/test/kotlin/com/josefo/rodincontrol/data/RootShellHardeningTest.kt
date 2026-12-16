package com.josefo.rodincontrol.data

import com.josefo.rodincontrol.data.root.ALLOWED_ENGINE_COMMANDS
import com.josefo.rodincontrol.data.root.BoundedLineList
import com.josefo.rodincontrol.data.root.shellQuote
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RootShellHardeningTest {

    @Test
    fun `shellQuote keeps arguments as one literal token`() {
        assertEquals("'sugov_ext'", shellQuote("sugov_ext"))
        assertEquals("'a'\\''b'", shellQuote("a'b"))
        assertEquals("'; rm -rf /'", shellQuote("; rm -rf /"))
        assertEquals("'x'\\''; reboot #'", shellQuote("x'; reboot #"))
    }

    @Test
    fun `engine command allowlist rejects unknown or daemon commands`() {
        assertTrue(ALLOWED_ENGINE_COMMANDS.contains("snapshot"))
        assertTrue(ALLOWED_ENGINE_COMMANDS.contains("battery-optimization-ignore"))
        assertTrue(ALLOWED_ENGINE_COMMANDS.contains("hyperos-game-tweak"))
        assertFalse(ALLOWED_ENGINE_COMMANDS.contains("sh"))
        assertFalse(ALLOWED_ENGINE_COMMANDS.contains("__watch"))
        assertFalse(ALLOWED_ENGINE_COMMANDS.contains("usage"))
    }

    @Test
    fun `bounded output list drops lines past the character and line limits`() {
        val byChars = BoundedLineList(maxChars = 10, maxLines = 10)
        byChars.add("12345")
        byChars.add("67890")
        byChars.add("x")
        assertEquals(listOf("12345", "67890"), byChars.toList())

        val byLines = BoundedLineList(maxChars = 100, maxLines = 2)
        byLines.add("a")
        byLines.add("b")
        byLines.add("c")
        assertEquals(listOf("a", "b"), byLines.toList())
    }
}
