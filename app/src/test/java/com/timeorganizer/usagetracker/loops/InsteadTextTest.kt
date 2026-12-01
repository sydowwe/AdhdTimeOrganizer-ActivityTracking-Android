package com.timeorganizer.usagetracker.loops

import com.google.gson.Gson
import com.timeorganizer.usagetracker.data.api.dto.InsteadCardDto
import com.timeorganizer.usagetracker.data.api.dto.InsteadResponse
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class InsteadTextTest {

    /** The string resources' templates, as `strings.xml` has them. */
    private val withMinutes = "Instead: %1\$s (%2\$d min)"
    private val withoutMinutes = "Instead: %1\$s"

    private fun card(name: String?, minutes: Int? = 15, key: String? = "backlog:42") =
        InsteadText.card(InsteadResponse(InsteadCardDto(key, name, minutes)))

    @Test
    fun aCardWithMinutes_saysThem() {
        val card = card("Walk round the block")!!

        assertEquals("Instead: Walk round the block (15 min)", InsteadText.line(card, withMinutes, withoutMinutes))
    }

    @Test
    fun aRowWithNoDurationFilledIn_comesWithoutMinutes() {
        assertEquals("Instead: Read a chapter", InsteadText.line(card("Read a chapter", minutes = null)!!, withMinutes, withoutMinutes))
        assertNull("zero is no duration either", card("Read a chapter", minutes = 0)!!.minutes)
    }

    @Test
    fun noAnswer_isNoCard() {
        // A timeout, an error or a server from before the route: the monitor has no response at all.
        assertNull(InsteadText.card(null))
    }

    @Test
    fun nothingFits_isNoCard() {
        assertNull(InsteadText.card(InsteadResponse(null)))
        assertNull("a server's `{}` reads the same", InsteadText.card(Gson().fromJson("{}", InsteadResponse::class.java)))
    }

    @Test
    fun aBlankName_isNoCard() {
        assertNull(card(null))
        assertNull(card("   "))
    }

    @Test
    fun aNameTypedOverSeveralLines_isPutOnOne() {
        assertEquals("Walk round the block", card("  Walk round\n the   block \t")!!.name)
    }

    @Test
    fun aMissingKey_isStillACard() {
        assertEquals(InsteadCard("", "Stretch", 10), card("Stretch", minutes = 10, key = null))
    }
}
