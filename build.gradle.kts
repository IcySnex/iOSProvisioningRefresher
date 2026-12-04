import org.jetbrains.intellij.platform.gradle.TestFrameworkType

plugins {
    id("java")
    id("org.jetbrains.kotlin.jvm")
    id("org.jetbrains.intellij.platform")
}

group = providers.gradleProperty("pluginGroup").get()
version = providers.gradleProperty("pluginVersion").get()

kotlin {
    // Required for compiling against the 2026.2+ IntelliJ Platform.
    jvmToolchain(25)
}

dependencies {
    intellijPlatform {
        // Rider 2026.2 (build 262) - supports Rider 2026.2 and 2026.3.
        // Rider resolves as a multi-OS archive by default (com.jetbrains.intellij.rider:riderRD).
        rider("2026.2.5")
        testFramework(TestFrameworkType.Platform)
    }

    testImplementation("junit:junit:4.13.2")
}

intellijPlatform {
    pluginConfiguration {
        name = "iOS Provisioning Refresher"
        version = project.version.toString()
        // The description lives in plugin.xml (CDATA) - it contains XML-hostile characters.

        ideaVersion {
            sinceBuild = "262"
            untilBuild = "263.*"
        }
    }

    pluginVerification {
        ides {
            recommended()
        }
    }
}
