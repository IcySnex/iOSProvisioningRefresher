package com.iosprovisioningrefresher

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SigningTeamFinderTest {

    @Test
    fun `reads team id from RFC 2253 subject`() {
        assertEquals(
            "V876S56GC5",
            SigningTeamFinder.teamIdFromSubject("C=US,O=Kevin Batjuschkin,OU=V876S56GC5,CN=Apple Development: kevin (QJ83QQLPNF)")
        )
    }

    @Test
    fun `ignores OU values that are not team ids`() {
        assertNull(SigningTeamFinder.teamIdFromSubject("C=US,O=Some Org,OU=Engineering,CN=Something"))
    }

    @Test
    fun `subject without OU yields null`() {
        assertNull(SigningTeamFinder.teamIdFromSubject("CN=Apple Development: kevin (QJ83QQLPNF)"))
    }
}
