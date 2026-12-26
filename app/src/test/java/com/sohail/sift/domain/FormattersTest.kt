package com.sohail.sift.domain

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.ZoneId
import java.time.ZonedDateTime

class FormattersTest {

    @Test
    fun `formatBytes formats bytes kilobytes megabytes and gigabytes accurately`() {
        assertEquals("0 B", Formatters.formatBytes(0L))
        assertEquals("0 B", Formatters.formatBytes(-120L))
        assertEquals("512 B", Formatters.formatBytes(512L))
        assertEquals("1.0 KB", Formatters.formatBytes(1024L))
        assertEquals("3.5 MB", Formatters.formatBytes((3.5 * 1024 * 1024).toLong()))
        assertEquals("1.42 GB", Formatters.formatBytes((1.42 * 1024 * 1024 * 1024).toLong()))
    }

    @Test
    fun `formatDuration formats seconds minutes and hours cleanly`() {
        assertEquals("0:05", Formatters.formatDuration(5_000L))
        assertEquals("1:14", Formatters.formatDuration(74_000L))
        assertEquals("1:05:09", Formatters.formatDuration((3600 + 300 + 9) * 1000L))
        assertEquals("0:00", Formatters.formatDuration(0L))
        assertEquals("0:00", Formatters.formatDuration(-100L))
    }

    @Test
    fun `formatMonthKey formatMonthDisplay and formatFullDate parse timestamps deterministically`() {
        val zone = ZoneId.of("UTC")
        val dec15 = ZonedDateTime.of(2026, 12, 15, 10, 30, 0, 0, zone).toInstant().toEpochMilli()
        val key = Formatters.formatMonthKey(dec15, zone)
        assertEquals("2026-12", key)
        assertEquals("Dec 2026", Formatters.formatMonthDisplay(key))
        assertEquals("bad-key", Formatters.formatMonthDisplay("bad-key"))
        assertEquals("Dec 15, 2026", Formatters.formatFullDate(dec15, zone))
        assertEquals("Unknown date", Formatters.formatFullDate(0L, zone))
    }
}
