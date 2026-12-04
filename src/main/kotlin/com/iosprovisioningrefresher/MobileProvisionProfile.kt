package com.iosprovisioningrefresher

import java.nio.file.Files
import java.nio.file.Path
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

/**
 * A development provisioning profile parsed from a `.mobileprovision` file.
 *
 * The file is a CMS blob with an XML property list embedded; the parser extracts the plist
 * and reads only the fields we need, so no `security cms` subprocess is required and the
 * fast path stays at a few milliseconds.
 */
data class MobileProvisionProfile(
    val file: Path,
    val uuid: String,
    val name: String,
    /** Full application identifier, e.g. `ABCDE12345.com.tintelo.app`. */
    val applicationIdentifier: String,
    val teamIdentifier: String?,
    val expirationDate: Instant,
    val provisionedDevices: List<String>,
) {
    /** The bundle identifier part of [applicationIdentifier], e.g. `com.tintelo.app`. */
    val bundleId: String
        get() = applicationIdentifier.substringAfter('.', applicationIdentifier)

    /** Whether the profile carries any device list at all (development profiles do). */
    val hasDeviceList: Boolean
        get() = provisionedDevices.isNotEmpty()

    /** Whether [deviceUdid] is covered by this profile (UDIDs are compared case-insensitively). */
    fun covers(deviceUdid: String): Boolean =
        provisionedDevices.any { it.equals(deviceUdid, ignoreCase = true) }

    fun isExpiredAt(now: Instant): Boolean = !expirationDate.isAfter(now)

    companion object {
        private const val PLIST_END = "</plist>"

        private val UUID_RE = Regex("<key>UUID</key>\\s*<string>([^<]*)</string>")
        private val NAME_RE = Regex("<key>Name</key>\\s*<string>([^<]*)</string>")
        private val EXPIRATION_RE = Regex("<key>ExpirationDate</key>\\s*<date>([^<]*)</date>")
        private val APP_ID_RE = Regex("<key>application-identifier</key>\\s*<string>([^<]*)</string>")
        private val TEAM_RE = Regex("<key>TeamIdentifier</key>\\s*<array>\\s*<string>([^<]*)</string>")
        private val DEVICES_RE = Regex("<key>ProvisionedDevices</key>\\s*<array>(.*?)</array>", RegexOption.DOT_MATCHES_ALL)
        private val STRING_RE = Regex("<string>([^<]*)</string>")

        fun parse(file: Path): MobileProvisionProfile? = try {
            parse(Files.readAllBytes(file), file)
        } catch (_: Exception) {
            null
        }

        fun parse(bytes: ByteArray, file: Path): MobileProvisionProfile? {
            // ISO_8859_1 keeps byte-to-char mapping stable for the surrounding binary CMS data.
            val xml = extractPlistXml(String(bytes, Charsets.ISO_8859_1)) ?: return null
            return parsePlist(xml, file)
        }

        fun extractPlistXml(raw: String): String? {
            val start = raw.indexOf("<?xml")
            if (start < 0) return null
            val end = raw.indexOf(PLIST_END, start)
            if (end < 0) return null
            return raw.substring(start, end + PLIST_END.length)
        }

        fun parsePlist(xml: String, file: Path): MobileProvisionProfile? {
            val uuid = UUID_RE.find(xml)?.groupValues?.get(1) ?: return null
            val expiration = EXPIRATION_RE.find(xml)?.groupValues?.get(1)?.let { parseDate(it) } ?: return null
            val applicationIdentifier = APP_ID_RE.find(xml)?.groupValues?.get(1) ?: return null

            val devicesXml = DEVICES_RE.find(xml)?.groupValues?.get(1).orEmpty()
            val devices = STRING_RE.findAll(devicesXml).map { it.groupValues[1] }.toList()

            return MobileProvisionProfile(
                file = file,
                uuid = uuid,
                name = NAME_RE.find(xml)?.groupValues?.get(1).orEmpty(),
                applicationIdentifier = applicationIdentifier,
                teamIdentifier = TEAM_RE.find(xml)?.groupValues?.get(1),
                expirationDate = expiration,
                provisionedDevices = devices,
            )
        }

        fun parseDate(text: String): Instant = try {
            Instant.parse(text)
        } catch (_: Exception) {
            LocalDateTime.parse(text, DateTimeFormatter.ISO_LOCAL_DATE_TIME).toInstant(ZoneOffset.UTC)
        }
    }
}
