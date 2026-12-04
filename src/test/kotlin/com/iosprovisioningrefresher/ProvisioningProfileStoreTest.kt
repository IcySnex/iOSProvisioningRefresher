package com.iosprovisioningrefresher

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.nio.file.Files
import java.nio.file.Path
import java.time.Instant

class ProvisioningProfileStoreTest {

    @get:Rule
    val temp = TemporaryFolder()

    private val now: Instant = Instant.parse("2026-12-04T12:00:00Z")

    private fun profileBytes(uuid: String, expiration: String, bundleId: String = "com.tintelo.app"): ByteArray {
        val plist = """
            <?xml version="1.0" encoding="UTF-8"?>
            <plist version="1.0">
            <dict>
                <key>ExpirationDate</key>
                <date>$expiration</date>
                <key>TeamIdentifier</key>
                <array><string>V876S56GC5</string></array>
                <key>UUID</key>
                <string>$uuid</string>
                <key>Entitlements</key>
                <dict>
                    <key>application-identifier</key>
                    <string>V876S56GC5.$bundleId</string>
                </dict>
            </dict>
            </plist>
        """.trimIndent()
        return plist.toByteArray(Charsets.ISO_8859_1)
    }

    @Test
    fun `scans multiple directories`() {
        val legacy = temp.newFolder("legacy").toPath()
        val modern = temp.newFolder("modern").toPath()
        Files.write(legacy.resolve("a.mobileprovision"), profileBytes("uuid-a", "2026-12-11T09:00:00Z"))
        Files.write(modern.resolve("b.mobileprovision"), profileBytes("uuid-b", "2026-12-10T09:00:00Z"))

        val store = ProvisioningProfileStore(listOf(legacy, modern))
        val profiles = store.allProfiles()

        assertEquals(setOf("uuid-a", "uuid-b"), profiles.map { it.uuid }.toSet())
    }

    @Test
    fun `picks the newest valid profile`() {
        val dir = temp.newFolder("profiles").toPath()
        Files.write(dir.resolve("old.mobileprovision"), profileBytes("uuid-old", "2026-12-06T09:00:00Z"))
        Files.write(dir.resolve("new.mobileprovision"), profileBytes("uuid-new", "2026-12-11T09:00:00Z"))
        Files.write(dir.resolve("expired.mobileprovision"), profileBytes("uuid-exp", "2026-12-01T09:00:00Z"))

        val store = ProvisioningProfileStore(listOf(dir))
        assertEquals("uuid-new", store.bestProfileFor("com.tintelo.app", now)?.uuid)
    }

    @Test
    fun `moves expired profiles aside in their own directory`() {
        val dir = temp.newFolder("profiles").toPath()
        Files.write(dir.resolve("expired.mobileprovision"), profileBytes("uuid-exp", "2026-12-01T09:00:00Z"))
        Files.write(dir.resolve("valid.mobileprovision"), profileBytes("uuid-ok", "2026-12-11T09:00:00Z"))

        val store = ProvisioningProfileStore(listOf(dir))
        val moved = store.moveExpiredAside("com.tintelo.app", now)

        assertEquals(1, moved.size)
        assertTrue(Files.exists(dir.resolve("expired").resolve("expired.mobileprovision")))
        assertTrue(Files.exists(dir.resolve("valid.mobileprovision")))
    }

    @Test
    fun `matches profiles by bundle id suffix`() {
        val dir = temp.newFolder("profiles").toPath()
        Files.write(dir.resolve("mine.mobileprovision"), profileBytes("uuid-mine", "2026-12-11T09:00:00Z"))
        Files.write(dir.resolve("other.mobileprovision"), profileBytes("uuid-other", "2026-12-11T09:00:00Z", "com.other.app"))

        val store = ProvisioningProfileStore(listOf(dir))

        assertEquals(listOf("uuid-mine"), store.profilesFor("com.tintelo.app").map { it.uuid })
    }

    @Test
    fun `moveAside takes a profile out of the store and restore puts it back`() {
        val dir = temp.newFolder("profiles").toPath()
        Files.write(dir.resolve("mine.mobileprovision"), profileBytes("uuid-mine", "2026-12-11T09:00:00Z"))
        val store = ProvisioningProfileStore(listOf(dir))

        val profile = store.bestProfileFor("com.tintelo.app", now)!!
        val stashed = store.moveAside(profile)

        assertTrue(Files.exists(stashed))
        assertTrue(store.allProfiles().isEmpty()) // stashed profiles are invisible to the store

        store.restore(stashed)

        assertTrue(Files.exists(dir.resolve("mine.mobileprovision")))
        assertEquals(listOf("uuid-mine"), store.allProfiles().map { it.uuid })
    }
}
