package com.kezhou07.srunlogin.about

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VersionComparatorTest {

    @Test
    fun newerVersionIsDetected() {
        assertTrue(VersionComparator.isNewer("v1.0.1", "1.0.0"))
        assertTrue(VersionComparator.isNewer("2.0.0", "v1.9.9"))
        assertTrue(VersionComparator.isNewer("1.0.10", "1.0.9"))
    }

    @Test
    fun sameVersionIgnoresPrefix() {
        assertFalse(VersionComparator.isNewer("v1.0.0", "1.0.0"))
        assertFalse(VersionComparator.isNewer("1.0.0", "v1.0.0"))
    }

    @Test
    fun olderVersionIsNotNewer() {
        assertFalse(VersionComparator.isNewer("v0.9.9", "1.0.0"))
        assertFalse(VersionComparator.isNewer("1.0.0", "1.0.1"))
    }
}
