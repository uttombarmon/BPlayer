package com.example

import com.example.domain.model.NetworkStreamEntry
import com.example.domain.model.formatDuration
import com.example.domain.model.formatFileSize
import org.junit.Assert.assertEquals
import org.junit.Test

class MediaModelsUnitTest {

    @Test
    fun `formatDuration formats seconds minutes and hours accurately`() {
        assertEquals("00:00", formatDuration(0L))
        assertEquals("00:45", formatDuration(45_000L))
        assertEquals("05:09", formatDuration(309_000L))
        assertEquals("1:02:03", formatDuration(3_723_000L))
    }

    @Test
    fun `formatFileSize formats bytes kilobytes megabytes and gigabytes`() {
        assertEquals("0 B", formatFileSize(0L))
        assertEquals("512 B", formatFileSize(512L))
        assertEquals("2 KB", formatFileSize(2048L))
        assertEquals("1.5 MB", formatFileSize(1_572_864L))
        assertEquals("2.00 GB", formatFileSize(2_147_483_648L))
    }

    @Test
    fun `network stream protocol detection identifies HLS DASH RTSP HTTPS HTTP`() {
        assertEquals("HLS", NetworkStreamEntry("https://cdn.example.com/live/stream.m3u8", "Live").protocolLabel)
        assertEquals("DASH", NetworkStreamEntry("https://cdn.example.com/vod/manifest.mpd", "VOD").protocolLabel)
        assertEquals("RTSP", NetworkStreamEntry("rtsp://192.168.1.10:554/cam1", "Cam").protocolLabel)
        assertEquals("HTTPS", NetworkStreamEntry("https://cdn.example.com/movie.mp4", "Movie").protocolLabel)
        assertEquals("HTTP", NetworkStreamEntry("http://192.168.1.5/video.mkv", "LAN").protocolLabel)
    }
}
