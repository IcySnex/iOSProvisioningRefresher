package com.iosprovisioningrefresher

import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.isRegularFile
import kotlin.io.path.name

/** An iOS application project discovered in the IDE project. */
data class IosAppTarget(
    /** Bundle identifier, e.g. `com.tintelo.app`. */
    val bundleId: String,
    /** The `.csproj` (or project file) the target was detected from. */
    val projectFile: Path,
)

/**
 * Finds iOS app targets (e.g. `Tintelo.iOS`) and their bundle identifiers without any
 * IDE dependencies, so the logic is unit-testable.
 */
object IosAppTargetScanner {

    private const val MAX_DEPTH = 6
    private val SKIP_DIRS = setOf("bin", "obj", ".git", ".idea", ".vs", "node_modules", "packages")
    private val TARGET_FRAMEWORK_RE = Regex("<TargetFrameworks?>[^<]*-ios[^<]*</TargetFrameworks?>")
    private val APPLICATION_ID_RE = Regex("<ApplicationId>\\s*([^<\\s]+)\\s*</ApplicationId>")
    private val CF_BUNDLE_ID_RE = Regex("<key>CFBundleIdentifier</key>\\s*<string>\\s*([^<\\s]+)\\s*</string>")

    /**
     * @param overrideBundleId when set (via `.iosprovisioningrefresher.properties`), it wins
     *        over autodetection.
     */
    fun scan(baseDir: Path, overrideBundleId: String? = null): List<IosAppTarget> {
        overrideBundleId?.let { return listOf(IosAppTarget(it, baseDir)) }
        if (!Files.isDirectory(baseDir)) return emptyList()

        val targets = mutableListOf<IosAppTarget>()
        walk(baseDir, 0) { file ->
            if (file.name.endsWith(".csproj")) {
                detectTarget(file)?.let { targets += it }
            }
        }
        return targets
    }

    fun detectTarget(csproj: Path): IosAppTarget? {
        val text = readCapped(csproj) ?: return null
        if (!TARGET_FRAMEWORK_RE.containsMatchIn(text)) return null

        val bundleId = APPLICATION_ID_RE.find(text)?.groupValues?.get(1)
            ?: csproj.parent?.let { bundleIdFromInfoPlist(it) }
            ?: return null
        return IosAppTarget(bundleId, csproj)
    }

    /** Reads `CFBundleIdentifier` from an `Info.plist` next to the project file, if resolvable. */
    fun bundleIdFromInfoPlist(projectDir: Path): String? {
        val plist = projectDir.resolve("Info.plist")
        if (!plist.isRegularFile()) return null
        val text = readCapped(plist) ?: return null
        val value = CF_BUNDLE_ID_RE.find(text)?.groupValues?.get(1) ?: return null
        // Unresolved MSBuild variables cannot be used for profile matching.
        return if (value.contains('$')) null else value
    }

    private fun readCapped(path: Path, maxBytes: Long = 512 * 1024): String? = try {
        Files.newInputStream(path).use { input ->
            val bytes = input.readNBytes(maxBytes.toInt())
            String(bytes, Charsets.UTF_8)
        }
    } catch (_: Exception) {
        null
    }

    private fun walk(dir: Path, depth: Int, visit: (Path) -> Unit) {
        if (depth > MAX_DEPTH) return
        val children = try {
            Files.list(dir).use { it.toList() }
        } catch (_: Exception) {
            return
        }
        for (child in children) {
            if (Files.isDirectory(child) && !Files.isSymbolicLink(child)) {
                if (child.name.startsWith('.') || child.name in SKIP_DIRS) continue
                walk(child, depth + 1, visit)
            } else if (Files.isRegularFile(child)) {
                visit(child)
            }
        }
    }
}
