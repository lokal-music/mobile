package com.mossapps.flick

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MediaStoreMusicWriterTest {
    @Test
    fun mapsCommonAndAtmosAudioExtensionsToAudioMimeTypes() {
        assertEquals("audio/flac", MediaStoreMusicWriter.audioMimeTypeForName("Artist - Track.flac"))
        assertEquals("audio/mpeg", MediaStoreMusicWriter.audioMimeTypeForName("Artist - Track.MP3"))
        assertEquals("audio/mp4", MediaStoreMusicWriter.audioMimeTypeForName("Artist - Track.m4a"))
        assertEquals("audio/mp4", MediaStoreMusicWriter.audioMimeTypeForName("Artist - Track.ac4.atmos.mp4"))
        assertEquals("audio/opus", MediaStoreMusicWriter.audioMimeTypeForName("Artist - Track.opus"))
        assertEquals("audio/wav", MediaStoreMusicWriter.audioMimeTypeForName("Artist - Track.wav"))
        assertEquals("audio/dsf", MediaStoreMusicWriter.audioMimeTypeForName("Artist - Track.dsf"))
        assertEquals("audio/mpeg", MediaStoreMusicWriter.audioMimeTypeForName("Artist - Track.unknown"))
    }

    @Test
    fun buildsValidatedRelativePathUnderMusic() {
        assertEquals(
            "Music/Lokal Downloads/The Artist/Album",
            MediaStoreMusicWriter.buildRelativePath(
                listOf("Lokal Downloads", "The Artist", "Album"),
                "Music",
            ),
        )
        assertEquals(
            "Music",
            MediaStoreMusicWriter.buildRelativePath(emptyList(), "Music/"),
        )
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsTraversalInRelativePath() {
        MediaStoreMusicWriter.buildRelativePath(listOf("Lokal Downloads", "..", "Other"), "Music")
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsUnsupportedRootDirectory() {
        MediaStoreMusicWriter.buildRelativePath(listOf("Lokal Downloads"), "Documents")
    }

    @Test
    fun validatesSegmentSafety() {
        assertTrue(MediaStoreMusicWriter.isSafeSegment("Drunk in Chicago.flac"))
        assertFalse(MediaStoreMusicWriter.isSafeSegment(""))
        assertFalse(MediaStoreMusicWriter.isSafeSegment("."))
        assertFalse(MediaStoreMusicWriter.isSafeSegment(".."))
        assertFalse(MediaStoreMusicWriter.isSafeSegment("a/b"))
        assertFalse(MediaStoreMusicWriter.isSafeSegment("a\\b"))
    }
}
