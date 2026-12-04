package com.iosprovisioningrefresher

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.file.Path
import java.time.Instant

class MobileProvisionProfileTest {

    private fun plist(
        expiration: String = "2026-12-11T09:00:00Z",
        applicationIdentifier: String = "ABCDE12345.com.tintelo.app",
        devices: String = "<string>00008120-001A2B3C4D5E6F78</string>",
    ) = """
        <?xml version="1.0" encoding="UTF-8"?>
        <!DOCTYPE plist PUBLIC "-//Apple//DTD PLIST 1.0//EN" "http://www.apple.com/DTDs/PropertyList-1.0.dtd">
        <plist version="1.0">
        <dict>
            <key>AppIDName</key>
            <string>XC com tintelo app</string>
            <key>CreationDate</key>
            <date>2026-12-04T09:00:00Z</date>
            <key>ExpirationDate</key>
            <date>$expiration</date>
            <key>Name</key>
            <string>iOS Team Provisioning Profile: com.tintelo.app</string>
            <key>ProvisionedDevices</key>
            <array>
                $devices
            </array>
            <key>TeamIdentifier</key>
            <array>
                <string>ABCDE12345</string>
            </array>
            <key>UUID</key>
            <string>11111111-2222-3333-4444-555555555555</string>
            <key>Entitlements</key>
            <dict>
                <key>application-identifier</key>
                <string>$applicationIdentifier</string>
                <key>get-task-allow</key>
                <true/>
            </dict>
        </dict>
        </plist>
    """.trimIndent()

    private fun fakeMobileProvision(plist: String): ByteArray {
        val prefix = ByteArray(64) { (it * 7).toByte() } // arbitrary CMS-like binary
        val suffix = ByteArray(32) { (it * 13).toByte() }
        return prefix + plist.toByteArray(Charsets.ISO_8859_1) + suffix
    }

    @Test
    fun `parses profile fields from embedded plist`() {
        val profile = MobileProvisionProfile.parse(fakeMobileProvision(plist()), Path.of("test.mobileprovision"))

        assertNotNull(profile)
        profile!!
        assertEquals("11111111-2222-3333-4444-555555555555", profile.uuid)
        assertEquals("iOS Team Provisioning Profile: com.tintelo.app", profile.name)
        assertEquals("ABCDE12345.com.tintelo.app", profile.applicationIdentifier)
        assertEquals("com.tintelo.app", profile.bundleId)
        assertEquals("ABCDE12345", profile.teamIdentifier)
        assertEquals(Instant.parse("2026-12-11T09:00:00Z"), profile.expirationDate)
        assertEquals(listOf("00008120-001A2B3C4D5E6F78"), profile.provisionedDevices)
    }

    @Test
    fun `handles profile without provisioned devices`() {
        val profile = MobileProvisionProfile.parse(
            fakeMobileProvision(plist(devices = "")), Path.of("test.mobileprovision")
        )

        assertNotNull(profile)
        assertTrue(profile!!.provisionedDevices.isEmpty())
    }

    @Test
    fun `parses dates without zone suffix`() {
        assertEquals(
            Instant.parse("2026-12-11T09:00:00Z"),
            MobileProvisionProfile.parseDate("2026-12-11T09:00:00"),
        )
    }

    @Test
    fun `returns null for garbage input`() {
        assertNull(MobileProvisionProfile.parse("not a profile at all".toByteArray(), Path.of("x")))
        assertNull(MobileProvisionProfile.parse(ByteArray(0), Path.of("x")))
    }

    @Test
    fun `returns null when plist lacks required fields`() {
        val plist = """
            <?xml version="1.0" encoding="UTF-8"?>
            <plist version="1.0"><dict><key>Name</key><string>Only a name</string></dict></plist>
        """.trimIndent()
        assertNull(MobileProvisionProfile.parse(fakeMobileProvision(plist), Path.of("x")))
    }

    @Test
    fun `expiration checks compare against now`() {
        val profile = MobileProvisionProfile.parse(
            fakeMobileProvision(plist()), Path.of("test.mobileprovision")
        )!!
        assertTrue(profile.isExpiredAt(Instant.parse("2027-01-01T00:00:00Z")))
        assertTrue(!profile.isExpiredAt(Instant.parse("2026-12-04T00:00:00Z")))
    }
}
