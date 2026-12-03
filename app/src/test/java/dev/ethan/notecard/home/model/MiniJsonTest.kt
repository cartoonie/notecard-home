package dev.ethan.notecard.home.model

import org.junit.Assert.assertEquals
import org.junit.Assert.fail
import org.junit.Test

class MiniJsonTest {
    @Test fun parsesEveryKind() {
        val v = MiniJson.parse(""" { "a": 1, "b": -2.5e1, "c": "x\"\\\n\u00e9", "d": [true, false, null], "e": {} } """) as Map<*, *>
        assertEquals(1L, v["a"])
        assertEquals(-25.0, v["b"])
        assertEquals("x\"\\\né", v["c"])
        assertEquals(listOf(true, false, null), v["d"])
        assertEquals(emptyMap<String, Any?>(), v["e"])
    }

    @Test fun writesAndReadsBack() {
        val m = linkedMapOf("s" to "tab\there \"quoted\" \u0001 🐈", "n" to 42L, "f" to 1.5, "l" to listOf(1L, null, "x"), "o" to mapOf("k" to false))
        val text = MiniJson.write(m)
        assertEquals(m, MiniJson.parse(text))
    }

    @Test fun rejectsBrokenJson() {
        for (t in listOf("", "{", "[1,]", "{\"a\" 1}", "{\"a\":1,}", "\"unclosed", "tru", "01x", "[1] 2", "{'a':1}", "\"\\q\"", "-")) {
            try { MiniJson.parse(t); fail("accepted: $t") } catch (e: MiniJson.Error) { }
        }
    }

    @Test fun refusesAbsurdNesting() {
        try { MiniJson.parse("[".repeat(100) + "]".repeat(100)); fail() } catch (e: MiniJson.Error) { }
    }
}
