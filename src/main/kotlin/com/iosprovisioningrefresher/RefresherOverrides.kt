package com.iosprovisioningrefresher

import java.io.StringReader
import java.nio.file.Files
import java.nio.file.Path
import java.time.Duration
import java.util.Properties

/**
 * Optional per-project overrides, read from `.iosprovisioningrefresher.properties`
 * in the project root. Everything has sensible defaults; the file is only needed for
 * exotic setups:
 *
 * ```
 * bundleId=com.tintelo.app        # force a bundle id instead of autodetection
 * thresholdHours=24               # refresh when less than this much lifetime remains
 * developmentTeam=ABCDE12345      # force a team instead of the one from existing profiles
 * xcodeProjectPath=/path/to/Skeleton.xcodeproj   # reuse your own skeleton project
 * ```
 */
data class RefresherOverrides(
    val bundleId: String? = null,
    val threshold: Duration = Duration.ofHours(24),
    val developmentTeam: String? = null,
    val xcodeProjectPath: Path? = null,
) {
    companion object {
        const val FILE_NAME = ".iosprovisioningrefresher.properties"

        fun load(projectDir: Path?): RefresherOverrides {
            if (projectDir == null) return RefresherOverrides()
            val file = projectDir.resolve(FILE_NAME)
            if (!Files.isRegularFile(file)) return RefresherOverrides()
            return try {
                val props = Properties()
                props.load(StringReader(Files.readString(file)))
                RefresherOverrides(
                    bundleId = props.getProperty("bundleId")?.trim()?.takeIf { it.isNotEmpty() },
                    threshold = props.getProperty("thresholdHours")?.toDoubleOrNull()
                        ?.let { Duration.ofHours(it.toLong()) }
                        ?: Duration.ofHours(24),
                    developmentTeam = props.getProperty("developmentTeam")?.trim()?.takeIf { it.isNotEmpty() },
                    xcodeProjectPath = props.getProperty("xcodeProjectPath")?.trim()?.takeIf { it.isNotEmpty() }
                        ?.let { Path.of(it) },
                )
            } catch (_: Exception) {
                RefresherOverrides()
            }
        }
    }
}
