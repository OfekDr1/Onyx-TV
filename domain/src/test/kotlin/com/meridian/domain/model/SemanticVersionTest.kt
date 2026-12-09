package com.meridian.domain.model

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SemanticVersionTest {
    private fun v(text: String): SemanticVersion = requireNotNull(SemanticVersion.parse(text)) { "not a version: $text" }

    @Test
    fun tagsParseWithOrWithoutTheLeadingV() {
        assertEquals(SemanticVersion(1, 2, 3), v("v1.2.3"))
        assertEquals(SemanticVersion(1, 2, 3), v("1.2.3"))
        assertEquals(SemanticVersion(2, 0, 0), v(" V2 "))
        assertEquals(SemanticVersion(1, 2, 0), v("1.2"))
    }

    @Test
    fun buildMetadataIsIgnored() {
        assertEquals(v("1.1.0"), v("v1.1.0+build7"))
    }

    @Test
    fun malformedTagsAreNotVersions() {
        listOf("", "latest", "1.x", "1.2.3.4", "1.0.0-", "-1.0.0", "v").forEach { text ->
            assertNull(SemanticVersion.parse(text), text)
        }
    }

    @Test
    fun numbersCompareAsNumbers() {
        assertTrue(v("1.10.0") > v("1.9.9"))
        assertTrue(v("2.0.0") > v("1.99.99"))
        assertTrue(v("1.1.1") > v("1.1.0"))
        assertEquals(0, v("v1.1.0").compareTo(v("1.1")))
    }

    @Test
    fun aPreReleaseSortsBeforeItsRelease() {
        assertTrue(v("1.1.0-debug") < v("1.1.0"))
        assertTrue(v("1.2.0-rc.1") < v("v1.2.0"))
        assertTrue(v("1.2.0") > v("1.1.9-beta"))
    }

    @Test
    fun preReleaseIdentifiersOrderByTheSemverRules() {
        assertTrue(v("1.0.0-alpha") < v("1.0.0-beta"))
        assertTrue(v("1.0.0-beta.2") < v("1.0.0-beta.10"))
        assertTrue(v("1.0.0-1") < v("1.0.0-alpha"))
        assertTrue(v("1.0.0-alpha") < v("1.0.0-alpha.1"))
    }

    @Test
    fun aListSortsNewestLast() {
        val sorted = listOf("v1.10.0", "1.1.0", "1.1.0-debug", "0.9.9", "v1.2.0-beta").map(::v).sorted()

        assertEquals(listOf(v("0.9.9"), v("1.1.0-debug"), v("1.1.0"), v("1.2.0-beta"), v("1.10.0")), sorted)
    }
}
