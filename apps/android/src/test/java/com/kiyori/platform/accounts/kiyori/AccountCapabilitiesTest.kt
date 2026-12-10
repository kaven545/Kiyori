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

    @Test
    fun enterpriseSelfServiceCapabilitiesDefaultOffAndParseWhenPresent() {
        val legacy = AccountCapabilities.fromRegistrationPolicy(JSONObject("""{"email_registration_enabled":true}"""))
        assertFalse(legacy.emailChange)
        assertFalse(legacy.deviceManagement)
        assertFalse(legacy.sessionManagement)
        assertFalse(legacy.activityLog)
        assertFalse(legacy.moduleCatalog)

        val enterprise = AccountCapabilities.fromRegistrationPolicy(
            JSONObject(
                """{"email_registration_enabled":true,"email_binding_enabled":true,"email_change_enabled":true,
                    "self_service_bindings":true,"account_management_enabled":true,"email_recovery_enabled":true,
                    "device_management_enabled":true,"session_management_enabled":true,"activity_log_enabled":true,
                    "module_catalog_enabled":true}""",
            ),
        )
        assertTrue(enterprise.emailChange)
        assertTrue(enterprise.deviceManagement)
        assertTrue(enterprise.sessionManagement)
        assertTrue(enterprise.activityLog)
        assertTrue(enterprise.moduleCatalog)
    }
}
