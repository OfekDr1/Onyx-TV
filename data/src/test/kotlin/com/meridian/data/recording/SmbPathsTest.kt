package com.meridian.data.recording

import kotlin.test.assertEquals
import org.junit.Test

class SmbPathsTest {
    @Test
    fun foldersAreListedShallowestFirst() {
        assertEquals(
            listOf("TV Shows", "TV Shows\\News Show", "TV Shows\\News Show\\Season 01"),
            SmbPaths.folders("TV Shows/News Show/Season 01/News Show - S01E02.ts"),
        )
    }

    @Test
    fun aFileAtTheRootHasNoFolders() {
        assertEquals(emptyList(), SmbPaths.folders("clip.ts"))
    }

    @Test
    fun separatorsAreNormalisedAndEmptyPartsDropped() {
        assertEquals("TV Shows\\News Show", SmbPaths.normalize("/TV Shows//News Show/"))
        assertEquals("TV Shows\\News Show", SmbPaths.normalize("TV Shows\\News Show"))
    }

    @Test
    fun joinPutsTheNameInsideTheFolderOrAtTheRoot() {
        assertEquals("TV Shows\\.onyx-tv-check.tmp", SmbPaths.join("TV Shows/", ".onyx-tv-check.tmp"))
        assertEquals("probe.tmp", SmbPaths.join("", "probe.tmp"))
    }
}
