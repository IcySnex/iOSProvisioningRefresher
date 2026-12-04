package com.iosprovisioningrefresher

import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption

import com.intellij.execution.configurations.GeneralCommandLine

/**
 * Materializes the bundled skeleton Xcode project and runs it through `xcodebuild`
 * with automatic signing. Building the skeleton for the app's bundle identifier is
 * exactly what Xcode does behind the scenes: it registers the App ID if needed and
 * issues a fresh development provisioning profile.
 */
object SkeletonProject {

    const val PROJECT_DIR_NAME = "SkeletonApp"
    private const val PROJECT_FILE = "SkeletonApp.xcodeproj"

    private val RESOURCE_FILES = listOf(
        "SkeletonApp.xcodeproj/project.pbxproj" to "skeleton/SkeletonApp.xcodeproj/project.pbxproj",
        "SkeletonApp.xcodeproj/xcshareddata/xcschemes/SkeletonApp.xcscheme" to
            "skeleton/SkeletonApp.xcodeproj/xcshareddata/xcschemes/SkeletonApp.xcscheme",
        "main.swift" to "skeleton/main.swift",
    )

    /** Directory of the generated skeleton project (created on first use). */
    fun projectDir(supportDir: Path): Path = supportDir.resolve(PROJECT_DIR_NAME)

    /** Copies the bundled skeleton into [supportDir] if it is not there yet. */
    fun ensure(supportDir: Path): Path {
        val dir = projectDir(supportDir)
        for ((relative, resource) in RESOURCE_FILES) {
            val target = dir.resolve(relative)
            if (Files.isRegularFile(target)) continue
            Files.createDirectories(target.parent)
            val stream = SkeletonProject::class.java.classLoader.getResourceAsStream(resource)
                ?: throw IllegalStateException("Bundled skeleton resource missing: $resource")
            stream.use { input ->
                Files.copy(input, target, StandardCopyOption.REPLACE_EXISTING)
            }
        }
        return dir
    }

    /**
     * Runs `xcodebuild` on the skeleton with automatic signing for [bundleId].
     * The caller is responsible for having materialized the project via [ensure].
     *
     * [destinationDeviceId] is the UDID of a physical device to build for. Xcode only
     * registers devices that appear as a concrete build destination - with
     * `generic/platform=iOS` the issued profile never gains new devices.
     */
    fun build(
        skeletonDir: Path,
        bundleId: String,
        developmentTeam: String?,
        xcodeProjectPath: Path?,
        logFile: Path,
        destinationDeviceId: String? = null,
        developerDir: Path? = null,
        timeoutMs: Int = 5 * 60 * 1000,
    ): CmdResult {
        val projectFile = xcodeProjectPath ?: skeletonDir.resolve(PROJECT_FILE)
        val destination = destinationDeviceId?.let { "id=$it" } ?: "generic/platform=iOS"
        val args = mutableListOf(
            "xcodebuild",
            "-project", projectFile.toString(),
            "-scheme", "SkeletonApp",
            "-configuration", "Release",
            "-destination", destination,
            "-derivedDataPath", skeletonDir.resolve("DerivedData").toString(),
            "CODE_SIGN_STYLE=Automatic",
            "PRODUCT_BUNDLE_IDENTIFIER=$bundleId",
        )
        if (!developmentTeam.isNullOrBlank()) {
            args += "DEVELOPMENT_TEAM=$developmentTeam"
        }
        args += listOf(
            "-allowProvisioningUpdates",
            "-allowProvisioningDeviceRegistration",
            // 'clean' so the signing step always re-executes; an incremental no-op build
            // would never revisit provisioning.
            "clean",
            "build",
        )

        val cmdLine = GeneralCommandLine(args.first()).withParameters(args.drop(1)).withCharset(Charsets.UTF_8)
        cmdLine.withWorkDirectory(skeletonDir.toString())
        developerDir?.let { cmdLine.withEnvironment(mapOf("DEVELOPER_DIR" to it.toString())) }

        val result = Shell.run(cmdLine, timeoutMs = timeoutMs)
        try {
            Files.createDirectories(logFile.parent)
            Files.writeString(logFile, result.output)
        } catch (_: Exception) {
            // Logging is best effort.
        }
        return result
    }
}
