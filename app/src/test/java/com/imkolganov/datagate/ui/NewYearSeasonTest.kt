package com.imkolganov.datagate.ui

import com.imkolganov.datagate.ui.theme.SnowRate
import com.imkolganov.datagate.ui.theme.isNewYearSeason
import com.imkolganov.datagate.ui.theme.snowRate
import java.util.Calendar
import org.junit.Assert.assertEquals
import org.junit.Test

class NewYearSeasonTest {
    @Test
    fun `season is December through February only`() {
        val winter = (Calendar.JANUARY..Calendar.DECEMBER).filter { isNewYearSeason(it) }
        assertEquals(listOf(Calendar.JANUARY, Calendar.FEBRUARY, Calendar.DECEMBER), winter)
    }

    private fun rate(
        lowRam: Boolean = false,
        ram: Long = 8_000_000_000L,
        cores: Int = 8,
        powerSave: Boolean = false,
        animationsOff: Boolean = false,
    ) = snowRate(lowRam, ram, cores, powerSave, animationsOff)

    @Test
    fun `snow is redrawn more often on a stronger device`() {
        assertEquals(SnowRate.FULL, rate())
        assertEquals(SnowRate.MEDIUM, rate(ram = 3_800_000_000L))
        assertEquals(SnowRate.MEDIUM, rate(cores = 4))
        assertEquals(SnowRate.LOW, rate(ram = 1_900_000_000L, cores = 4))
        assertEquals(SnowRate.LOW, rate(lowRam = true))
        assertEquals(SnowRate.LOW, rate(cores = 2))
    }

    @Test
    fun `no snow while the user saves power or has animations off`() {
        assertEquals(SnowRate.OFF, rate(powerSave = true))
        assertEquals(SnowRate.OFF, rate(animationsOff = true))
    }
}
