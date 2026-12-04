package com.iosprovisioningrefresher

import java.nio.file.Files
import java.nio.file.Path

/**
 * Finds an older, side-by-side Xcode installation that still supports legacy iOS devices
 * (iOS 15/16). Xcode 27's device stack supports iOS 17+ only, so registering an iPhone SE
 * (1st gen, iOS 15.8) requires building the skeleton with e.g. Xcode 26.
 */
object LegacyXcode {

    /** Highest Xcode major version known to support iOS 15/16 devices. */
    private const val MAX_LEGACY_MAJOR = 26

    @Volatile
    private var probed = false

    @Volatile
    private var cachedDeveloperDir: Path? = null

    /** `Contents/Developer` of the newest installed Xcode <= 26, or null. */
    fun developerDir(): Path? {
        if (probed) return cachedDeveloperDir
        synchronized(this) {
            if (probed) return cachedDeveloperDir
            cachedDeveloperDir = probe()
            probed = true
            return cachedDeveloperDir
        }
    }

    private fun probe(): Path? {
        val home = System.getProperty("user.home")
        val roots = listOf(Path.of("/Applications"), Path.of(home, "Applications"))
        val candidates = roots.flatMap { root ->
            if (!Files.isDirectory(root)) return@flatMap emptyList()
            Files.list(root).use { stream ->
                stream.toList()
            }.filter { it.fileName.toString().let { name -> name.startsWith("Xcode") && name.endsWith(".app") } }
                .mapNotNull { app ->
                    VersionProbe.versionOf(app)?.let { version -> app to version }
                }
        }
        return pickLegacy(candidates)?.resolve("Contents/Developer")
    }

    /** Picks the newest app with a major version <= [MAX_LEGACY_MAJOR]. Pure, for tests. */
    fun pickLegacy(candidates: List<Pair<Path, String>>): Path? =
        candidates
            .filter { (_, version) -> versionMajor(version)?.let { it in 1..MAX_LEGACY_MAJOR } == true }
            .maxByOrNull { (_, version) -> versionKey(version) }
            ?.first

    fun versionMajor(version: String): Int? = version.substringBefore('.').toIntOrNull()

    /** Sortable numeric key for a dotted version, e.g. `26.6.1` -> 26006001. */
    fun versionKey(version: String): Int {
        val parts = version.split('.').map { it.toIntOrNull() ?: 0 }
        return parts.getOrElse(0) { 0 } * 1_000_000 +
            parts.getOrElse(1) { 0 } * 1_000 +
            parts.getOrElse(2) { 0 }
    }

    /** Reads CFBundleShortVersionString via PlistBuddy (Xcode's Info.plist is binary). */
    private object VersionProbe {
        fun versionOf(app: Path): String? = try {
            val plist = app.resolve("Contents/Info.plist")
            if (!Files.isRegularFile(plist)) {
                null
            } else {
                val result = Shell.run(
                    "/usr/libexec/PlistBuddy",
                    listOf("-c", "Print :CFBundleShortVersionString", plist.toString()),
                    timeoutMs = 5_000,
                )
                result.stdout.trim().takeIf { result.exitCode == 0 && it.isNotEmpty() }
            }
        } catch (_: Exception) {
            null
        }
    }
}
