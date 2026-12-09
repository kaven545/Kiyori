package com.kiyori.platform.accounts.kiyori

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AccountCapabilitiesTest {
    @Test
    fun invitationOnlyServerReportsAnUpgradeRequirement() {
        val capabilities = AccountCapabilities.fromRegistrationPolicy(JSONObject("""{"registration_enabled":true}"""))
        assertEquals(RegistrationAvailability.SERVER_UPGRADE_REQUIRED, capabilities.registration)
        assertTrue(capabilities.administratorMigration)
        assertFalse(capabilities.emailRecovery)
    }

    @Test
    fun closedRegistrationCanStillAllowRecoveryAndManagement() {
        val capabilities = AccountCapabilities.fromRegistrationPolicy(
            JSONObject(
                """{"registration_enabled":false,"registration_status":"closed","email_registration_enabled":false,
                    "account_management_enabled":true,"email_recovery_enabled":true}""",
            ),
        )
        assertEquals(RegistrationAvailability.CLOSED, capabilities.registration)
        assertTrue(capabilities.emailRecovery)
        assertTrue(capabilities.accountManagement)
    }

    @Test
    fun absentEmailTransportAndOpenRegistrationAreDistinct() {
        val flags = JSONObject("""{"registration_status":"email_unavailable","email_registration_enabled":false}""")
        assertEquals(RegistrationAvailability.EMAIL_UNAVAILABLE, AccountCapabilities.fromRegistrationPolicy(flags).registration)
        flags.put("email_registration_enabled", true).put("registration_status", "open")
        assertEquals(RegistrationAvailability.OPEN, AccountCapabilities.fromRegistrationPolicy(flags).registration)
    }
}
