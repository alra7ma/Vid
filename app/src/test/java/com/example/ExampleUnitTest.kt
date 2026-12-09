package com.example

import com.vidiohatak.core.Formatters
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ExampleUnitTest {
    @Test
    fun extractFirstUrl_extractsValidHttpLink() {
        val url = Formatters.extractFirstUrl("شاهد هذا الفيديو https://cdn.example.com/clip.mp4?hd=1 الرائع")
        assertEquals("https://cdn.example.com/clip.mp4?hd=1", url)
    }

    @Test
    fun extractFirstUrl_returnsNullForPlainText() {
        assertNull(Formatters.extractFirstUrl("مرحبا بكم في تطبيق فيديوهاتك"))
    }

    @Test
    fun formatDurationMs_formatsMinutesAndHours() {
        assertEquals("\u206602:05\u2069", Formatters.formatDurationMs(125_000L))
        assertEquals("\u20661:01:01\u2069", Formatters.formatDurationMs(3_661_000L))
    }

    @Test
    fun formatBytes_formatsKilobytesAndMegabytes() {
        assertEquals("\u20660 B\u2069", Formatters.formatBytes(0L))
        assertEquals("\u20661.0 KB\u2069", Formatters.formatBytes(1024L))
        assertEquals("\u20661.5 MB\u2069", Formatters.formatBytes(1_572_864L))
    }
}
