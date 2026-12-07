package il.isight.app.vibe

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Checks the vibration byte against the examples in docs/interface.md, section 4. */
class VibeTest {

    @Test
    fun examplesFromInterfaceDoc() {
        assertEquals(0, VibeByte.fromCode("0000"))
        assertEquals(57, VibeByte.fromCode("0321"))
        assertEquals(192, VibeByte.fromCode("3000"))
        assertEquals(12, VibeByte.fromCode("0030"))
        assertEquals(3, VibeByte.fromCode("0003"))
    }

    @Test
    fun codeRoundTrip() {
        for (b in 0..255) assertEquals(b, VibeByte.fromCode(VibeByte.toCode(b)))
    }

    @Test
    fun reservedCodes() {
        assertEquals(setOf(85, 170, 255), VibeByte.RESERVED)
    }

    @Test
    fun noStateUsesAReservedCode() {
        for (v in Vibe.entries) assertTrue(v.name, v.byte !in VibeByte.RESERVED)
    }

    @Test
    fun keysMatchArchitectureTable() {
        assertEquals(Vibe.STOP, Vibe.fromKey("stop"))
        assertEquals(Vibe.VEER_RIGHT, Vibe.fromKey("veer_right"))
        assertEquals(null, Vibe.fromKey("nope"))
    }
}
