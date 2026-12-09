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
}
