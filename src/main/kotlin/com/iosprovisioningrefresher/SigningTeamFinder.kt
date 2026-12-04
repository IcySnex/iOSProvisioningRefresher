package com.iosprovisioningrefresher

import java.io.ByteArrayInputStream
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import java.util.Base64

/**
 * Finds the local development team id from the keychain's "Apple Development" certificate
 * (the subject OU field). Used as a last resort when no provisioning profile exists yet to
 * tell us which team to sign with - e.g. on a fresh machine or after a profile store cleanup.
 */
object SigningTeamFinder {

    private val PEM_BLOCK_RE = Regex("-----BEGIN CERTIFICATE-----([\\s\\S]*?)-----END CERTIFICATE-----")
    private val OU_RE = Regex("(?:^|,)OU=([A-Z0-9]{10})(?:,|$)")

    /** Team id from the first "Apple Development" certificate in the keychain, if any. */
    fun developmentTeamId(): String? = try {
        val certs = Shell.run(
            "security", listOf("find-certificate", "-a", "-c", "Apple Development", "-p"),
            timeoutMs = 10_000,
        )
        if (certs.exitCode != 0) null else parseTeamIds(certs.stdout).firstOrNull()
    } catch (_: Exception) {
        null
    }

    /** Extracts team ids (subject OU) from all certificates in a PEM blob. */
    fun parseTeamIds(pemText: String): List<String> {
        val factory = CertificateFactory.getInstance("X.509")
        val ids = mutableListOf<String>()
        for (block in PEM_BLOCK_RE.findAll(pemText)) {
            try {
                val der = Base64.getDecoder().decode(block.groupValues[1].replace(Regex("\\s"), ""))
                val certificate = factory.generateCertificate(ByteArrayInputStream(der)) as X509Certificate
                teamIdFromSubject(certificate.subjectX500Principal.name)?.let { ids.add(it) }
            } catch (_: Exception) {
                // Skip unparseable blocks.
            }
        }
        return ids.distinct()
    }

    /** Reads the team id from an RFC 2253 subject like `C=US,O=...,OU=V876S56GC5,CN=...`. */
    fun teamIdFromSubject(subject: String): String? =
        OU_RE.find(subject)?.groupValues?.get(1)
}
