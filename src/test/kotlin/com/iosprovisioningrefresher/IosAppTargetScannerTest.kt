package com.iosprovisioningrefresher

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.nio.file.Files

class IosAppTargetScannerTest {

    @get:Rule
    val temp = TemporaryFolder()

    private fun csproj(name: String, content: String) {
        val dir = temp.newFolder(name)
        Files.writeString(dir.toPath().resolve("$name.csproj"), content)
    }

    @Test
    fun `detects ios csproj with ApplicationId`() {
        csproj(
            "Tintelo.iOS", """
                <Project Sdk="Microsoft.NET.Sdk">
                  <PropertyGroup>
                    <TargetFramework>net10.0-ios27.1</TargetFramework>
                    <ApplicationId>com.tintelo.app</ApplicationId>
                  </PropertyGroup>
                </Project>
            """.trimIndent()
        )

        val targets = IosAppTargetScanner.scan(temp.root.toPath())

        assertEquals(1, targets.size)
        assertEquals("com.tintelo.app", targets[0].bundleId)
    }

    @Test
    fun `ignores non-ios projects`() {
        csproj(
            "Tintelo.Core", """
                <Project Sdk="Microsoft.NET.Sdk">
                  <PropertyGroup>
                    <TargetFramework>net10.0</TargetFramework>
                  </PropertyGroup>
                </Project>
            """.trimIndent()
        )

        assertTrue(IosAppTargetScanner.scan(temp.root.toPath()).isEmpty())
    }

    @Test
    fun `falls back to Info plist for bundle id`() {
        val dir = temp.newFolder("Tintelo.iOS")
        val path = dir.toPath()
        Files.writeString(
            path.resolve("Tintelo.iOS.csproj"),
            """<Project Sdk="Microsoft.NET.Sdk"><PropertyGroup><TargetFramework>net10.0-ios</TargetFramework></PropertyGroup></Project>"""
        )
        Files.writeString(
            path.resolve("Info.plist"),
            """
                <?xml version="1.0" encoding="UTF-8"?>
                <plist version="1.0"><dict>
                    <key>CFBundleIdentifier</key>
                    <string>com.tintelo.app</string>
                </dict></plist>
            """.trimIndent()
        )

        val targets = IosAppTargetScanner.scan(temp.root.toPath())

        assertEquals(1, targets.size)
        assertEquals("com.tintelo.app", targets[0].bundleId)
    }

    @Test
    fun `rejects unresolved msbuild variable in Info plist`() {
        val dir = temp.newFolder("Tintelo.iOS")
        val path = dir.toPath()
        Files.writeString(
            path.resolve("Tintelo.iOS.csproj"),
            """<Project Sdk="Microsoft.NET.Sdk"><PropertyGroup><TargetFramework>net10.0-ios</TargetFramework></PropertyGroup></Project>"""
        )
        Files.writeString(
            path.resolve("Info.plist"),
            """
                <?xml version="1.0" encoding="UTF-8"?>
                <plist version="1.0"><dict>
                    <key>CFBundleIdentifier</key>
                    <string>$(ApplicationId)</string>
                </dict></plist>
            """.trimIndent()
        )

        assertTrue(IosAppTargetScanner.scan(temp.root.toPath()).isEmpty())
    }

    @Test
    fun `override bundle id wins over autodetection`() {
        csproj(
            "Tintelo.iOS", """
                <Project Sdk="Microsoft.NET.Sdk">
                  <PropertyGroup>
                    <TargetFramework>net10.0-ios</TargetFramework>
                    <ApplicationId>com.tintelo.app</ApplicationId>
                  </PropertyGroup>
                </Project>
            """.trimIndent()
        )

        val targets = IosAppTargetScanner.scan(temp.root.toPath(), overrideBundleId = "com.other.app")

        assertEquals(1, targets.size)
        assertEquals("com.other.app", targets[0].bundleId)
    }

    @Test
    fun `multi-target frameworks containing ios are detected`() {
        csproj(
            "Tintelo.App", """
                <Project Sdk="Microsoft.NET.Sdk">
                  <PropertyGroup>
                    <TargetFrameworks>net10.0;net10.0-ios</TargetFrameworks>
                    <ApplicationId>com.tintelo.app</ApplicationId>
                  </PropertyGroup>
                </Project>
            """.trimIndent()
        )

        assertEquals(1, IosAppTargetScanner.scan(temp.root.toPath()).size)
    }

    @Test
    fun `detectTarget returns null without a bundle id source`() {
        val dir = temp.newFolder("Broken")
        val path = dir.toPath().resolve("Broken.csproj")
        Files.writeString(
            path,
            """<Project Sdk="Microsoft.NET.Sdk"><PropertyGroup><TargetFramework>net10.0-ios</TargetFramework></PropertyGroup></Project>"""
        )

        assertNull(IosAppTargetScanner.detectTarget(path))
    }
}
