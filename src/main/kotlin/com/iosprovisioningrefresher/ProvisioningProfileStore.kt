package com.iosprovisioningrefresher

import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.time.Instant
import java.util.stream.Collectors
import kotlin.io.path.extension
import kotlin.io.path.isRegularFile

/**
 * Reads the provisioning profiles Xcode keeps. Depending on the Xcode version, automatic
 * signing stores them in the classic `~/Library/MobileDevice/Provisioning Profiles` or -
 * since Xcode 26/27 - in `~/Library/Developer/Xcode/UserData/Provisioning Profiles`.
 * Both locations are scanned so the plugin works either way.
 */
class ProvisioningProfileStore(private val directories: List<Path> = defaultDirectories()) {

    /** All parseable profiles in the store. */
    fun allProfiles(): List<MobileProvisionProfile> =
        directories.flatMap { directory ->
            if (!Files.isDirectory(directory)) return@flatMap emptyList()
            Files.list(directory).use { stream ->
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
     * Moves expired profiles for the bundle id into an `expired/` subfolder (next to where
     * each profile lives) so MSBuild's identity detection can never pick a stale one.
     * Returns the moved files.
     */
    fun moveExpiredAside(bundleId: String, now: Instant = Instant.now()): List<Path> {
        val moved = mutableListOf<Path>()
        for (profile in profilesFor(bundleId)) {
            if (!profile.isExpiredAt(now)) continue
            try {
                val target = profile.file.parent.resolve("expired").resolve(profile.file.fileName)
                Files.createDirectories(target.parent)
                Files.move(profile.file, target, StandardCopyOption.REPLACE_EXISTING)
                moved.add(target)
            } catch (_: Exception) {
                // Best effort; a locked profile is not worth failing the launch over.
            }
        }
        return moved
    }

    /**
     * Moves a profile out of the store (into a `stash/` subfolder) so xcodebuild is forced
     * to issue a new one instead of reusing a still-valid profile. Use [restore] to put it
     * back when the refresh fails.
     */
    fun moveAside(profile: MobileProvisionProfile): Path {
        val target = profile.file.parent.resolve("stash").resolve(profile.file.fileName)
        Files.createDirectories(target.parent)
        Files.move(profile.file, target, StandardCopyOption.REPLACE_EXISTING)
        return target
    }

    /** Puts a profile stashed via [moveAside] back into the store. */
    fun restore(stashed: Path) {
        try {
            Files.move(stashed, stashed.parent.parent.resolve(stashed.fileName), StandardCopyOption.REPLACE_EXISTING)
        } catch (_: Exception) {
            // Best effort; the refresh failure is reported regardless.
        }
    }

    companion object {
        fun defaultDirectories(): List<Path> {
            val home = Path.of(System.getProperty("user.home"), "Library")
            return listOf(
                // Classic location (Xcode <= 25 and MSBuild's lookup path).
                home.resolve("MobileDevice").resolve("Provisioning Profiles"),
                // Xcode 26/27 automatic signing.
                home.resolve("Developer").resolve("Xcode").resolve("UserData").resolve("Provisioning Profiles"),
            )
        }
    }
}
