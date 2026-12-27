package com.imkolganov.datagate.ui

import com.imkolganov.datagate.ui.theme.isNewYearSeason
import java.util.Calendar
import org.junit.Assert.assertEquals
import org.junit.Test

class NewYearSeasonTest {
    @Test
    fun `season is December through February only`() {
        val winter = (Calendar.JANUARY..Calendar.DECEMBER).filter { isNewYearSeason(it) }
        assertEquals(listOf(Calendar.JANUARY, Calendar.FEBRUARY, Calendar.DECEMBER), winter)
    }
}
