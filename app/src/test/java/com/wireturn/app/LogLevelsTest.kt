package com.wireturn.app

import org.junit.Assert.assertEquals
import org.junit.Test

class LogLevelsTest {

    // OpenFlux's status lines name error counters that are at zero (seen live, shown red).
    @Test
    fun zeroCounters_areNotErrors() {
        assertEquals(
            LogLevel.INFO,
            LogLevels.fromKeywords("main.go:1212: Authenticated peer: IPv4 TCP; UDP=true; ICMP errors=false; maximum packet=65000")
        )
        assertEquals(
            LogLevel.INFO,
            LogLevels.fromKeywords("[STATS] tcp: sent=19 recv=15 retrans=0 timeouts=0 resets=0/0 sendErrors=0 | drops=0")
        )
    }

    @Test
    fun countersAboveZero_andRealErrors_stillAre() {
        assertEquals(LogLevel.ERROR, LogLevels.fromKeywords("[STATS] tcp: sent=19 sendErrors=3"))
        assertEquals(LogLevel.WARN, LogLevels.fromKeywords("[STATS] tcp: timeouts=0.5"))
        assertEquals(LogLevel.ERROR, LogLevels.fromKeywords("[BATCH] send error (total=0): transport not connected"))
    }
}
