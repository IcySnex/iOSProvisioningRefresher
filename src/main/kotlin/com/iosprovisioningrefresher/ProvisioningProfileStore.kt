package com.iosprovisioningrefresher

import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.time.Instant
import java.util.stream.Collectors
import kotlin.io.path.extension
import kotlin.io.path.isRegularFile

/**
 * Reads the provisioning profiles Xcode keeps in
 * `~/Library/MobileDevice/Provisioning Profiles`.
 */
class ProvisioningProfileStore(private val directory: Path = defaultDirectory()) {

    /** All parseable profiles in the store. */
    fun allProfiles(): List<MobileProvisionProfile> {
        if (!Files.isDirectory(directory)) return emptyList()
        return Files.list(directory).use { stream ->
            stream.filter { it.isRegularFile() && it.extension == "mobileprovision" }
                .collect(Collectors.toList())
        }.mapNotNull { MobileProvisionProfile.parse(it) }
    }

    /** Profiles whose application identifier ends with the given bundle id. */
    fun profilesFor(bundleId: String): List<MobileProvisionProfile> =
        allProfiles().filter { it.bundleId == bundleId }

    /** The newest non-expired profile for the bundle id, if any. */
    fun bestProfileFor(bundleId: String, now: Instant = Instant.now()): MobileProvisionProfile? =
        profilesFor(bundleId)
            .filterNot { it.isExpiredAt(now) }
            .maxByOrNull { it.expirationDate }

    /**
     * Moves expired profiles for the bundle id into an `expired/` subfolder so MSBuild's
     * identity detection can never pick a stale one. Returns the moved files.
     */
    fun moveExpiredAside(bundleId: String, now: Instant = Instant.now()): List<Path> {
        val moved = mutableListOf<Path>()
        for (profile in profilesFor(bundleId)) {
            if (!profile.isExpiredAt(now)) continue
            try {
                val target = directory.resolve("expired").resolve(profile.file.fileName)
                Files.createDirectories(target.parent)
                Files.move(profile.file, target, StandardCopyOption.REPLACE_EXISTING)
                moved.add(target)
            } catch (_: Exception) {
                // Best effort; a locked profile is not worth failing the launch over.
            }
        }
        return moved
    }

    companion object {
        fun defaultDirectory(): Path =
            Path.of(System.getProperty("user.home"), "Library", "MobileDevice", "Provisioning Profiles")
    }
}
