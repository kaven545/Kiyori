package com.kiyori.runtime.tools.builtin.standard

import java.time.ZoneId
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DeviceControlSupportTest {

    @Test
    fun `torch observation store never fabricates state and tracks callback transitions`() = runBlocking {
        val store = TorchObservationStore()

        // Cold start: unknown before any callback
        val initial = store.current("0")
        assertEquals(TorchAvailability.UNKNOWN, initial.availability)
        assertNull(initial.enabled)
        assertEquals("unknown", initial.stateWire)

        // Strength callback alone does not prove torch emission when enabled is unknown
        store.onTorchStrengthLevelChanged("0", 3)
        assertNull(store.current("0").enabled)
        assertEquals("unknown", store.current("0").stateWire)

        // Delayed hardware callback confirms turn-on
        val preRev = store.current("0").revision
        val waiter = async { store.awaitTargetConfirmation("0", preRev, expectedEnabled = true, timeoutMs = 400L) }
        delay(40L)
        store.onTorchModeChanged("0", true)
        val (obsOn, confirmedOn) = waiter.await()
        assertTrue(confirmedOn)
        assertEquals(true, obsOn.enabled)
        assertEquals("on", obsOn.stateWire)

        // Turning off clears previous strength observation
        store.onTorchModeChanged("0", false)
        val obsOff = store.current("0")
        assertEquals(false, obsOff.enabled)
        assertNull(obsOff.strength)
        assertEquals("off", obsOff.stateWire)

        // Unavailable clears enabled state
        store.onTorchModeUnavailable("0")
        val obsUnavail = store.current("0")
        assertEquals(TorchAvailability.UNAVAILABLE, obsUnavail.availability)
        assertNull(obsUnavail.enabled)
        assertEquals("unavailable", obsUnavail.stateWire)

        // Timeout without new callback returns confirmed = false without mutating observation
        val revBeforeTimeout = store.current("1").revision
        val (obsTimeout, confirmedTimeout) =
            store.awaitTargetConfirmation("1", revBeforeTimeout, expectedEnabled = true, timeoutMs = 60L)
        assertFalse(confirmedTimeout)
        assertNull(obsTimeout.enabled)
        assertEquals("unknown", obsTimeout.stateWire)
    }

    @Test
    fun `timezone converter handles summer and winter DST for New York, London, Sydney, and Kathmandu`() {
        // America/New_York: summer EDT (-04:00) vs winter EST (-05:00)
        val nySummer = TimezoneConverter.convert("America/New_York", "2026-07-01T12:00:00Z")
        assertEquals("2026-07-01 08:00:00", nySummer.getString("formatted"))
        assertEquals("-04:00", nySummer.getString("utc_offset"))
        assertTrue(nySummer.getBoolean("is_dst"))
        assertEquals("America/New_York", nySummer.getString("iana_timezone"))

        val nyWinter = TimezoneConverter.convert("America/New_York", "2026-01-15T12:00:00Z")
        assertEquals("2026-01-15 07:00:00", nyWinter.getString("formatted"))
        assertEquals("-05:00", nyWinter.getString("utc_offset"))
        assertFalse(nyWinter.getBoolean("is_dst"))

        // Europe/London: summer BST (+01:00) vs winter GMT (+00:00)
        val londonSummer = TimezoneConverter.convert("london", "2026-07-01T12:00:00Z")
        assertEquals("2026-07-01 13:00:00", londonSummer.getString("formatted"))
        assertEquals("+01:00", londonSummer.getString("utc_offset"))
        assertTrue(londonSummer.getBoolean("is_dst"))

        val londonWinter = TimezoneConverter.convert("Europe/London", "2026-01-15T12:00:00Z")
        assertEquals("2026-01-15 12:00:00", londonWinter.getString("formatted"))
        assertEquals("+00:00", londonWinter.getString("utc_offset"))
        assertFalse(londonWinter.getBoolean("is_dst"))

        // Australia/Sydney: January is southern hemisphere summer AEDT (+11:00), July is AEST (+10:00)
        val sydneyJan = TimezoneConverter.convert("Australia/Sydney", "2026-01-15T00:00:00Z")
        assertEquals("+11:00", sydneyJan.getString("utc_offset"))
        assertTrue(sydneyJan.getBoolean("is_dst"))
        val sydneyJul = TimezoneConverter.convert("Australia/Sydney", "2026-07-01T00:00:00Z")
        assertEquals("+10:00", sydneyJul.getString("utc_offset"))
        assertFalse(sydneyJul.getBoolean("is_dst"))

        // Asia/Kathmandu: non-whole-hour +05:45
        val kathmandu = TimezoneConverter.convert("Asia/Kathmandu", "2026-07-01T00:00:00Z")
        assertEquals("2026-07-01 05:45:00", kathmandu.getString("formatted"))
        assertEquals("+05:45", kathmandu.getString("utc_offset"))

        // Fixed offset stays fixed year-round
        val fixed = TimezoneConverter.convert("-05:00", "2026-07-01T12:00:00Z")
        assertEquals("2026-07-01 07:00:00", fixed.getString("formatted"))
        assertEquals("-05:00", fixed.getString("utc_offset"))
        assertFalse(fixed.getBoolean("is_dst"))

        // Legacy CST preserved with ambiguity note
        val cst = TimezoneConverter.convert("CST", "2026-07-01T00:00:00Z")
        assertEquals("+08:00", cst.getString("utc_offset"))
        assertTrue(cst.optString("note").contains("ambiguous", ignoreCase = true))

        // Unix seconds vs milliseconds
        val fromSec = TimezoneConverter.convert("UTC", "1782907200", ZoneId.of("UTC"))
        val fromMs = TimezoneConverter.convert("UTC", "1782907200000", ZoneId.of("UTC"))
        assertEquals(fromSec.getString("formatted"), fromMs.getString("formatted"))
    }

    @Test(expected = IllegalArgumentException::class)
    fun `timezone converter rejects invalid time string instead of defaulting to now`() {
        TimezoneConverter.convert("UTC", "not-a-date")
    }

    @Test(expected = IllegalArgumentException::class)
    fun `timezone converter rejects unknown timezone`() {
        TimezoneConverter.convert("Mars/Olympus_Mons", "2026-07-01T12:00:00Z")
    }
}
