package com.mossapps.flick

import org.junit.Assert.assertEquals
import org.junit.Test

class LokalShareTest {
    @Test
    fun sanitizeFileNameStripsPathSegmentsAndInvalidChars() {
        assertEquals("song.flac", LokalShare.sanitizeFileName("/storage/Music/song.flac", "audio/flac", 0))
        assertEquals("a_b_c.mp3", LokalShare.sanitizeFileName("dir\\a:b*c.mp3", "audio/mpeg", 0))
        assertEquals("shared_1.bin", LokalShare.sanitizeFileName("..", null, 0))
        assertEquals("shared_2.bin", LokalShare.sanitizeFileName("", "application/octet-stream", 1))
    }

    @Test
    fun reduceMimeTypesCombinesMatchingAndMixedTypes() {
        assertEquals("*/*", LokalShare.reduceMimeTypes(null))
        assertEquals("*/*", LokalShare.reduceMimeTypes(emptyList()))
        assertEquals("audio/flac", LokalShare.reduceMimeTypes(listOf("audio/flac")))
        assertEquals("audio/flac", LokalShare.reduceMimeTypes(listOf("audio/flac", "audio/flac")))
        assertEquals("audio/*", LokalShare.reduceMimeTypes(listOf("audio/flac", "audio/mpeg")))
        assertEquals("*/*", LokalShare.reduceMimeTypes(listOf("audio/flac", "image/png")))
    }
}
