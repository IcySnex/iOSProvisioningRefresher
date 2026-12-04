package com.iosprovisioningrefresher

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.nio.file.Path

class LegacyXcodeTest {

    @Test
    fun `picks the newest Xcode 26 installation`() {
        val candidates = listOf(
            Path.of("/Applications/Xcode_26_4.app") to "26.4",
            Path.of("/Applications/Xcode_26_6.app") to "26.6",
            Path.of("/Applications/Xcode_26_6.1.app") to "26.6.1",
        )
        assertEquals(Path.of("/Applications/Xcode_26_6.1.app"), LegacyXcode.pickLegacy(candidates))
    }

    @Test
    fun `ignores Xcode 27 and newer`() {
        assertNull(LegacyXcode.pickLegacy(listOf(Path.of("/Applications/Xcode.app") to "27.1")))
        assertNull(LegacyXcode.pickLegacy(emptyList()))
    }

    @Test
    fun `older majors win only when they are the only option`() {
        val candidates = listOf(Path.of("/Applications/Xcode_15.app") to "15.4")
        assertEquals(Path.of("/Applications/Xcode_15.app"), LegacyXcode.pickLegacy(candidates))
    }

    @Test
    fun `version keys sort numerically`() {
        assertEquals(26006001, LegacyXcode.versionKey("26.6.1"))
        assertEquals(true, LegacyXcode.versionKey("26.10") > LegacyXcode.versionKey("26.9"))
        assertEquals(26, LegacyXcode.versionMajor("26.6.1"))
        assertNull(LegacyXcode.versionMajor("not-a-version"))
    }
}
