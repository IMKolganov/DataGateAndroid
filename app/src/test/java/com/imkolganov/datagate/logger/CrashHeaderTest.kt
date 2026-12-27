package com.imkolganov.datagate.logger

import org.junit.Assert.assertEquals
import org.junit.Test

class CrashHeaderTest {
    @Test
    fun omitAbsentFieldsAndKeepStackBoundary() {
        val report = buildString {
            appendCrashField("kind", "nonfatal")
            appendCrashField("event_info", "")
            appendCrashField("server", " \t ")
            appendCrashField("message", null)
            appendCrashField("tag", "OpenVpn3Service.command_dropped")
            appendLine()
            appendLine("stack")
        }
        assertEquals("kind=nonfatal\ntag=OpenVpn3Service.command_dropped\n\nstack\n", report)
    }

    @Test
    fun multilineValuesCannotInjectHeaders() {
        val report = buildString {
            appendCrashField("message", "code=2\n\nkind=fatal\r")
            appendCrashField("bad\nkey", "oops")
        }
        assertEquals("message=code=2  kind=fatal\n", report)
    }
}
