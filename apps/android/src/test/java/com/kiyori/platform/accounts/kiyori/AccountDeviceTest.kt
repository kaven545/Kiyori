package com.kiyori.platform.accounts.kiyori

import java.time.Instant
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Test

class AccountDeviceTest {
    @Test fun omittedAndExplicitNullDeviceFieldsAreEquivalent() {
        val device = JSONObject().put("id", "a").put("label", "Tablet")
        val expected = AccountDevice("a", "Tablet", false, false, null)
        assertEquals(expected, AccountDevice.fromJson(device))
        for (key in listOf("license_id", "revoked_at", "last_seen_at")) device.put(key, JSONObject.NULL)
        assertEquals(expected, AccountDevice.fromJson(device))
    }

    @Test fun revokedDeviceRetainsBindingAndActivityFacts() {
        val device = JSONObject("""{"id":"b","label":"Phone","license_id":"license","revoked_at":"2026-12-08T08:01:00Z","last_seen_at":"2026-12-08T08:00:00Z"}""")
        assertEquals(AccountDevice("b", "Phone", true, true, Instant.parse("2026-12-08T08:00:00Z")), AccountDevice.fromJson(device))
    }

    @Test fun sessionAndActivityJsonHandleNullOptionalFields() {
        val webSession = JSONObject(
            """{"id":"s1","device_id":null,"device_name":"","kind":"web","current":false,
                "created_at":"2026-12-10T01:00:00Z","expires_at":"2027-01-09T01:00:00Z","last_seen_at":null}""",
        )
        assertEquals(
            AccountSession(
                id = "s1",
                deviceId = null,
                deviceName = "",
                kind = "web",
                current = false,
                createdAt = Instant.parse("2026-12-10T01:00:00Z"),
                expiresAt = Instant.parse("2027-01-09T01:00:00Z"),
                lastSeenAt = null,
            ),
            AccountSession.fromJson(webSession),
        )
        val event = JSONObject("""{"id":"42","action":"user.email.change","actor_kind":"user","at":"2026-12-10T02:30:00Z"}""")
        assertEquals(
            AccountActivityEvent("42", "user.email.change", "user", Instant.parse("2026-12-10T02:30:00Z")),
            AccountActivityEvent.fromJson(event),
        )
    }
}
