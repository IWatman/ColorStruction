package com.colorstruction.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Tests for [Version] parsing and comparison against `BuildConfig.VERSION_NAME`. */
class VersionTest {

    @Test
    fun `parses tags with a leading v and plain versions`() {
        assertEquals(Version(0, 1, 0), Version.parse("v0.1.0"))
        assertEquals(Version(0, 1, 0), Version.parse("0.1.0"))
        assertEquals(Version(1, 2, 3), Version.parse("v1.2.3"))
    }

    @Test
    fun `rejects noncanonical versions`() {
        listOf("0.1.0-beta", "v0.2.0-rc1.2", "1.0.0+42", "v1.0.0.1", "1.2", "v3",
            "v1..1", "01.0.1", "v1.01.0", " v1.2.3 ", "V1.2.3").forEach {
            assertNull(it, Version.parse(it))
        }
    }

    @Test
    fun `rejects values that do not start with a number`() {
        assertNull(Version.parse(""))
        assertNull(Version.parse("v"))
        assertNull(Version.parse("latest"))
        assertNull(Version.parse("vNext.1.0"))
    }

    @Test
    fun `compares numerically part by part`() {
        assertTrue(Version.parse("0.10.0")!! > Version.parse("0.9.9")!!)
        assertTrue(Version.parse("1.1.0")!! > Version.parse("1.0.99")!!)
        assertTrue(Version.parse("1.0.0")!! > Version.parse("0.99.99")!!)
        assertEquals(0, Version.parse("1.2.3")!!.compareTo(Version.parse("v1.2.3")!!))
        assertEquals("1.2.3", Version(1, 2, 3).toString())
    }

    @Test
    fun `rejects version code collisions and overflow`() {
        listOf("1.0.100", "0.100.0", "210000.0.1", "210001.0.0", "2147483648.0.0", "0.0.0")
            .forEach { assertNull(it, Version.parse(it)) }
        assertTrue(isNewer("v210000.0.0", "209999.99.99"))
        assertFalse(isNewer("v1.0.100", "1.0.99"))
        assertFalse(isNewer("v0.100.0", "0.99.99"))
    }

    @Test
    fun `isNewer compares the release tag with the installed version`() {
        assertTrue(isNewer("v0.2.0", "0.1.0"))
        assertTrue(isNewer("v1.0.0", "0.99.99"))
        assertFalse(isNewer("v0.1.0", "0.1.0"))
        assertFalse(isNewer("0.0.9", "0.1.0"))
        assertFalse(isNewer("0.1.0-beta", "0.1.0"))
        assertFalse(isNewer("nightly", "0.1.0"))
        assertFalse(isNewer("v0.2.0", "not-a-version"))
    }
}
