package com.timeorganizer.usagetracker.capture

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The desktop's `StopNoteTests`, ported: the same one line, the same cut, the same answers. */
class StopNoteRulesTest {

    @Test
    fun prepare_foldsToOneLine_andCutsToTheServersBound() {
        assertEquals("section 3.2, the figure caption", StopNoteRules.prepare("  section 3.2,\n\tthe   figure caption  "))
        assertNull(StopNoteRules.prepare(" \n "))
        assertNull(StopNoteRules.prepare(null))

        val long = StopNoteRules.prepare("a".repeat(250))!!
        assertEquals(StopNoteRules.MAX_LENGTH, long.length)
    }

    @Test
    fun prepare_neverSplitsASurrogatePair() {
        val emoji = "😀" // one character, two chars
        val typed = "a".repeat(StopNoteRules.MAX_LENGTH - 1) + emoji

        val prepared = StopNoteRules.prepare(typed)!!

        assertEquals(StopNoteRules.MAX_LENGTH - 1, prepared.length)
        assertFalse(Character.isHighSurrogate(prepared.last()))
    }

    @Test
    fun canWrite_onlyForAPlannerTask() {
        assertTrue(StopNoteRules.canWrite(7))
        assertFalse(StopNoteRules.canWrite(0))
        assertFalse(StopNoteRules.canWrite(-1))
    }

    @Test
    fun shorten_cutsCleanly() {
        assertEquals("section 3.2", StopNoteRules.shorten(" section 3.2 "))
        assertNull(StopNoteRules.shorten("  "))
        assertNull(StopNoteRules.shorten(null))

        val long = "rewrite the introduction so it leads with the question, then the method and results"
        val shown = StopNoteRules.shorten(long)!!
        assertTrue(shown.length <= StopNoteRules.SHOWN_LENGTH)
        assertTrue("cut at a word, marked", shown.endsWith("question…"))

        val oneWord = "x".repeat(80)
        assertEquals(StopNoteRules.SHOWN_LENGTH, StopNoteRules.shorten(oneWord)!!.length)
    }

    @Test
    fun classify_tellsAGoneBlockFromAnOldServer() {
        assertEquals(CaptureSendOutcome.SENT, StopNoteRules.classify(204, null))
        assertEquals(CaptureSendOutcome.REFUSED, StopNoteRules.classify(404, "noBlock"))
        assertEquals("a server from before the route: waited out", CaptureSendOutcome.WAIT, StopNoteRules.classify(404, null))
        assertEquals(CaptureSendOutcome.REFUSED, StopNoteRules.classify(400, null))
        assertEquals(CaptureSendOutcome.WAIT, StopNoteRules.classify(503, null))
        assertEquals(CaptureSendOutcome.WAIT, StopNoteRules.classify(409, null))
        assertEquals(CaptureSendOutcome.AUTH_REQUIRED, StopNoteRules.classify(401, null))
        assertEquals("offline", CaptureSendOutcome.WAIT, StopNoteRules.classify(null, null))
    }

    @Test
    fun reasonOf_readsTheProblemBody_andNothingElse() {
        assertEquals("noBlock", StopNoteRules.reasonOf("""{ "reason": "noBlock" }"""))
        assertNull(StopNoteRules.reasonOf("<html>Not Found</html>"))
        assertNull(StopNoteRules.reasonOf(""))
        assertNull(StopNoteRules.reasonOf(null))
        assertNull(StopNoteRules.reasonOf("""{ "errors": {} }"""))
        assertNull(StopNoteRules.reasonOf("""[1, 2]"""))
    }
}
