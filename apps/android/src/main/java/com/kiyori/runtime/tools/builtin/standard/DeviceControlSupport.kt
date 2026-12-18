package com.kiyori.runtime.tools.builtin.standard

import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import org.json.JSONObject

internal enum class TorchAvailability {
    UNKNOWN,
    AVAILABLE,
    UNAVAILABLE,
}

internal data class TorchObservation(
    val availability: TorchAvailability = TorchAvailability.UNKNOWN,
    val enabled: Boolean? = null,
    val strength: Int? = null,
    val revision: Long = 0L,
    val observedAtEpochMs: Long? = null,
) {
    val stateWire: String
        get() =
            when (availability) {
                TorchAvailability.UNAVAILABLE -> "unavailable"
                TorchAvailability.UNKNOWN -> "unknown"
                TorchAvailability.AVAILABLE ->
                    when (enabled) {
                        true -> "on"
                        false -> "off"
                        null -> "unknown"
                    }
            }
}

/**
 * Process-wide flashlight hardware observation store.
 *
 * Only CameraManager.TorchCallback events (or test doubles) may update observations.
 * Write commands must NEVER overwrite [observations] with their requested target; instead
 * they serialize via [mutexFor] and wait briefly for the hardware callback to observe the
 * resulting state.
 */
internal class TorchObservationStore(
    private val clockMs: () -> Long = System::currentTimeMillis,
) {
    private val revisionCounter = AtomicLong(0L)
    private val observations = ConcurrentHashMap<String, TorchObservation>()
    private val writeMutexes = ConcurrentHashMap<String, Mutex>()

    fun mutexFor(cameraId: String): Mutex = writeMutexes.computeIfAbsent(cameraId) { Mutex() }

    fun current(cameraId: String): TorchObservation = observations[cameraId] ?: TorchObservation()

    fun onTorchModeChanged(cameraId: String, enabled: Boolean) {
        val rev = revisionCounter.incrementAndGet()
        val now = clockMs()
        observations.compute(cameraId) { _, previous ->
            TorchObservation(
                availability = TorchAvailability.AVAILABLE,
                enabled = enabled,
                strength = if (enabled) previous?.strength else null,
                revision = rev,
                observedAtEpochMs = now,
            )
        }
    }

    fun onTorchModeUnavailable(cameraId: String) {
        val rev = revisionCounter.incrementAndGet()
        val now = clockMs()
        observations[cameraId] =
            TorchObservation(
                availability = TorchAvailability.UNAVAILABLE,
                enabled = null,
                strength = null,
                revision = rev,
                observedAtEpochMs = now,
            )
    }

    fun onTorchStrengthLevelChanged(cameraId: String, newStrengthLevel: Int) {
        val rev = revisionCounter.incrementAndGet()
        val now = clockMs()
        observations.compute(cameraId) { _, previous ->
            // Strength level callback alone does not prove torch emission if availability/enabled is unknown.
            val prev = previous ?: TorchObservation()
            prev.copy(
                strength = newStrengthLevel,
                revision = rev,
                observedAtEpochMs = now,
            )
        }
    }

    suspend fun awaitInitialObservation(cameraId: String, timeoutMs: Long = 250L): TorchObservation {
        val currentObs = current(cameraId)
        if (currentObs.revision > 0L) return currentObs
        val deadline = clockMs() + timeoutMs
        while (clockMs() < deadline) {
            delay(20L)
            val updated = current(cameraId)
            if (updated.revision > 0L) return updated
        }
        return current(cameraId)
    }

    suspend fun awaitTargetConfirmation(
        cameraId: String,
        preRevision: Long,
        expectedEnabled: Boolean,
        timeoutMs: Long = 350L,
    ): Pair<TorchObservation, Boolean> {
        val deadline = clockMs() + timeoutMs
        while (true) {
            val obs = current(cameraId)
            if (obs.revision > preRevision && obs.availability == TorchAvailability.AVAILABLE && obs.enabled == expectedEnabled) {
                return obs to true
            }
            if (obs.revision > preRevision && obs.availability == TorchAvailability.UNAVAILABLE) {
                return obs to false
            }
            if (clockMs() >= deadline) {
                val matched = obs.availability == TorchAvailability.AVAILABLE && obs.enabled == expectedEnabled && obs.revision > preRevision
                return obs to matched
            }
            delay(20L)
        }
    }
}

/**
 * Pure JVM/Android IANA timezone & DST converter backed by `java.time.ZoneId` / `ZoneRules`.
 */
internal object TimezoneConverter {
    private val CITY_AND_ALIAS_TO_IANA: Map<String, String> =
        mapOf(
            "utc" to "UTC",
            "gmt" to "UTC",
            "z" to "UTC",
            "asia/beijing" to "Asia/Shanghai",
            "beijing" to "Asia/Shanghai",
            "shanghai" to "Asia/Shanghai",
            "china" to "Asia/Shanghai",
            "hong_kong" to "Asia/Hong_Kong",
            "hongkong" to "Asia/Hong_Kong",
            "taipei" to "Asia/Taipei",
            "singapore" to "Asia/Singapore",
            "tokyo" to "Asia/Tokyo",
            "jst" to "Asia/Tokyo",
            "seoul" to "Asia/Seoul",
            "kst" to "Asia/Seoul",
            "kolkata" to "Asia/Kolkata",
            "mumbai" to "Asia/Kolkata",
            "ist" to "Asia/Kolkata",
            "kathmandu" to "Asia/Kathmandu",
            "dubai" to "Asia/Dubai",
            "london" to "Europe/London",
            "uk" to "Europe/London",
            "paris" to "Europe/Paris",
            "berlin" to "Europe/Berlin",
            "moscow" to "Europe/Moscow",
            "new_york" to "America/New_York",
            "nyc" to "America/New_York",
            "chicago" to "America/Chicago",
            "denver" to "America/Denver",
            "los_angeles" to "America/Los_Angeles",
            "la" to "America/Los_Angeles",
            "san_francisco" to "America/Los_Angeles",
            "sydney" to "Australia/Sydney",
            "auckland" to "Pacific/Auckland",
            // Legacy fixed abbreviations preserved explicitly
            "cst" to "+08:00",
            "est" to "-05:00",
            "edt" to "-04:00",
            "pst" to "-08:00",
            "pdt" to "-07:00",
            "cet" to "+01:00",
            "cest" to "+02:00",
            "bst" to "+01:00",
        )

    private val FIXED_OFFSET_REGEX = Regex("^(?:(?:utc|gmt))?([+-])(\\d{1,2})(?::?(\\d{2}))?$", RegexOption.IGNORE_CASE)
    private val EPOCH_REGEX = Regex("^-?\\d{1,16}$")

    fun resolveZoneId(rawTimezone: String): Pair<ZoneId, String?> {
        val trimmed = rawTimezone.trim()
        require(trimmed.isNotEmpty()) { "target_timezone is required" }

        val normalizedKey = trimmed.lowercase(Locale.ROOT).replace(Regex("\\s+"), "_")
        val ambiguityNote =
            if (normalizedKey == "cst") {
                "CST is ambiguous; preserved legacy China Standard Time (+08:00). Prefer IANA names like Asia/Shanghai or America/Chicago."
            } else {
                null
            }

        val mapped = CITY_AND_ALIAS_TO_IANA[normalizedKey]
        if (mapped != null) {
            return ZoneId.of(mapped) to ambiguityNote
        }

        val offsetMatch = FIXED_OFFSET_REGEX.matchEntire(trimmed)
        if (offsetMatch != null) {
            val sign = if (offsetMatch.groupValues[1] == "-") -1 else 1
            val hours = offsetMatch.groupValues[2].toInt()
            val mins = offsetMatch.groupValues[3].ifEmpty { "0" }.toInt()
            require(hours in 0..18 && mins in 0..59 && !(hours == 18 && mins > 0)) {
                "Invalid UTC offset '$trimmed'"
            }
            val totalSeconds = sign * (hours * 3600 + mins * 60)
            return ZoneOffset.ofTotalSeconds(totalSeconds) to null
        }

        // Case-insensitive match against standard IANA zone IDs
        val direct = runCatching { ZoneId.of(trimmed) }.getOrNull()
        if (direct != null) {
            return direct to null
        }
        val matchedAvailable =
            ZoneId.getAvailableZoneIds().firstOrNull { it.equals(trimmed, ignoreCase = true) }
        if (matchedAvailable != null) {
            return ZoneId.of(matchedAvailable) to null
        }

        throw IllegalArgumentException(
            "Unsupported timezone '$trimmed'. Use an IANA timezone (e.g. Asia/Shanghai, America/New_York, Europe/London) or fixed offset (e.g. +08:00, -05:00)."
        )
    }

    fun parseInstant(rawTime: String?, defaultZone: ZoneId = ZoneId.systemDefault()): Instant {
        val trimmed = rawTime?.trim().orEmpty()
        if (trimmed.isEmpty()) return Instant.now()

        if (EPOCH_REGEX.matches(trimmed)) {
            val num = trimmed.toLongOrNull() ?: throw IllegalArgumentException("Invalid epoch timestamp '$trimmed'")
            val absDigits = trimmed.removePrefix("-").length
            return if (absDigits <= 10) Instant.ofEpochSecond(num) else Instant.ofEpochMilli(num)
        }

        runCatching { return Instant.parse(trimmed) }
        runCatching { return OffsetDateTime.parse(trimmed).toInstant() }
        runCatching { return ZonedDateTime.parse(trimmed).toInstant() }

        // Support space-separated ISO date-time with offset or local time
        val normalizedT = trimmed.replace(' ', 'T')
        runCatching { return OffsetDateTime.parse(normalizedT).toInstant() }
        runCatching { return Instant.parse(normalizedT) }

        // Local date-time without offset: interpret in defaultZone
        try {
            val ldt = LocalDateTime.parse(normalizedT)
            return ldt.atZone(defaultZone).toInstant()
        } catch (_: DateTimeParseException) {
            // Try date-only (YYYY-MM-DD)
        }
        try {
            val ld = LocalDate.parse(trimmed)
            return ld.atStartOfDay(defaultZone).toInstant()
        } catch (_: DateTimeParseException) {
            throw IllegalArgumentException(
                "Invalid time '$trimmed'. Expected ISO 8601 string (e.g. 2026-07-01T12:00:00Z) or Unix timestamp (s/ms)."
            )
        }
    }

    fun convert(
        targetTimezone: String,
        rawTime: String? = null,
        sourceDefaultZone: ZoneId = ZoneId.systemDefault(),
    ): JSONObject {
        val (zoneId, ambiguityNote) = resolveZoneId(targetTimezone)
        val instant = parseInstant(rawTime, sourceDefaultZone)
        val zoned = instant.atZone(zoneId)
        val offset = zoned.offset
        val offsetStr = if (offset == ZoneOffset.UTC) "+00:00" else offset.id
        val isDst = zoneId.rules.isDaylightSavings(instant)
        val formatted = zoned.format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss", Locale.ROOT))
        val isoWithOffset =
            zoned.format(DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss", Locale.ROOT)) + offsetStr

        return JSONObject()
            .put("source_iso", instant.toString())
            .put("target_timezone", targetTimezone.trim())
            .put("iana_timezone", zoneId.id)
            .put("utc_offset", offsetStr)
            .put("offset_seconds", offset.totalSeconds)
            .put("is_dst", isDst)
            .put("formatted", formatted)
            .put("iso_with_offset", isoWithOffset)
            .put("weekday_index", zoned.dayOfWeek.value % 7) // 0=Sunday..6=Saturday matching JS Date.getDay()
            .put("timestamp", instant.toEpochMilli())
            .apply {
                if (ambiguityNote != null) put("note", ambiguityNote)
            }
    }
}
