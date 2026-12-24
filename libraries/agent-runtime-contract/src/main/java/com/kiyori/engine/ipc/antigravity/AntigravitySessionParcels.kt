package com.kiyori.engine.ipc.antigravity

import android.os.IBinder
import android.os.Parcel
import android.os.ParcelFileDescriptor
import android.os.Parcelable
import com.kiyori.engine.ipc.AgentRuntimeContractVersion
import org.json.JSONArray
import org.json.JSONObject

object AntigravitySessionContract {
    const val SESSION_SERVICE: String = "$COMPONENT.AntigravitySessionService"
    const val SESSION_BIND_ACTION: String = "com.kiyori.engine.action.BIND_ANTIGRAVITY_SESSION"
    const val MAJOR: Int = 1
    const val MINOR: Int = 2
    const val MAX_CATALOG_JSON_BYTES: Int = 256 * 1024
    val SAFE_SCOPE_KEY: Regex = Regex("^[A-Za-z0-9._-]{1,96}$")
    val RELAY_SECRET_REGEX: Regex = Regex("^[a-f0-9]{48}$")
}

private fun requireBoundedAgy(name: String, value: String, maxLen: Int = 512) {
    require(value.length <= maxLen) { "$name exceeds max length $maxLen" }
}

data class AntigravityClientHello(
    val clientPackage: String,
    val clientVersion: String,
    val contractMajor: Int = AntigravitySessionContract.MAJOR,
    val contractMinor: Int = AntigravitySessionContract.MINOR,
    val requestNonce: String,
) : Parcelable {
    init {
        requireBoundedAgy("clientPackage", clientPackage, 256)
        requireBoundedAgy("clientVersion", clientVersion, 64)
        requireBoundedAgy("requestNonce", requestNonce, 128)
    }

    override fun describeContents(): Int = 0

    override fun writeToParcel(dest: Parcel, flags: Int) {
        dest.writeString(clientPackage)
        dest.writeString(clientVersion)
        dest.writeInt(contractMajor)
        dest.writeInt(contractMinor)
        dest.writeString(requestNonce)
    }

    companion object CREATOR : Parcelable.Creator<AntigravityClientHello> {
        override fun createFromParcel(source: Parcel): AntigravityClientHello =
            AntigravityClientHello(
                clientPackage = source.readString().orEmpty(),
                clientVersion = source.readString().orEmpty(),
                contractMajor = source.readInt(),
                contractMinor = source.readInt(),
                requestNonce = source.readString().orEmpty(),
            )

        override fun newArray(size: Int): Array<AntigravityClientHello?> = arrayOfNulls(size)
    }
}

data class AntigravitySessionHello(
    val contractMajor: Int,
    val contractMinor: Int,
    val runtimeId: String,
    val installationId: String,
    val companionVersion: String,
    val cliVersion: String,
    val hostEpoch: Long,
    val binaryReady: Boolean,
    val signedIn: Boolean,
    val registrationId: String,
    val grantEpoch: Long,
    val statusCode: String,
    val echoedNonce: String,
    val supportedCapabilities: List<String>,
) : Parcelable {
    init {
        requireBoundedAgy("runtimeId", runtimeId, 128)
        requireBoundedAgy("installationId", installationId, 128)
        requireBoundedAgy("companionVersion", companionVersion, 64)
        requireBoundedAgy("cliVersion", cliVersion, 64)
        requireBoundedAgy("registrationId", registrationId, 128)
        requireBoundedAgy("statusCode", statusCode, 64)
        requireBoundedAgy("echoedNonce", echoedNonce, 128)
        require(supportedCapabilities.size <= AgentRuntimeContractVersion.MAX_CAPABILITIES_COUNT) {
            "supportedCapabilities exceeds max count"
        }
        supportedCapabilities.forEach { requireBoundedAgy("capability", it, 64) }
    }

    override fun describeContents(): Int = 0

    override fun writeToParcel(dest: Parcel, flags: Int) {
        dest.writeInt(contractMajor)
        dest.writeInt(contractMinor)
        dest.writeString(runtimeId)
        dest.writeString(installationId)
        dest.writeString(companionVersion)
        dest.writeString(cliVersion)
        dest.writeLong(hostEpoch)
        dest.writeInt(if (binaryReady) 1 else 0)
        dest.writeInt(if (signedIn) 1 else 0)
        dest.writeString(registrationId)
        dest.writeLong(grantEpoch)
        dest.writeString(statusCode)
        dest.writeString(echoedNonce)
        dest.writeStringList(supportedCapabilities)
    }

    companion object CREATOR : Parcelable.Creator<AntigravitySessionHello> {
        override fun createFromParcel(source: Parcel): AntigravitySessionHello =
            AntigravitySessionHello(
                contractMajor = source.readInt(),
                contractMinor = source.readInt(),
                runtimeId = source.readString().orEmpty(),
                installationId = source.readString().orEmpty(),
                companionVersion = source.readString().orEmpty(),
                cliVersion = source.readString().orEmpty(),
                hostEpoch = source.readLong(),
                binaryReady = source.readInt() != 0,
                signedIn = source.readInt() != 0,
                registrationId = source.readString().orEmpty(),
                grantEpoch = source.readLong(),
                statusCode = source.readString().orEmpty(),
                echoedNonce = source.readString().orEmpty(),
                supportedCapabilities = source.createStringArrayList().orEmpty(),
            )

        override fun newArray(size: Int): Array<AntigravitySessionHello?> = arrayOfNulls(size)
    }
}

data class AntigravityCatalogResult(
    val accepted: Boolean,
    val errorCode: String?,
    val cliVersion: String,
    val installationId: String,
    val registrationId: String,
    val grantEpoch: Long,
    val loadSessionSupported: Boolean,
    val resumeSessionSupported: Boolean,
    val promptImageSupported: Boolean,
    val catalogJson: String,
    val observedAtMillis: Long,
) : Parcelable {
    init {
        errorCode?.let { requireBoundedAgy("errorCode", it, 64) }
        requireBoundedAgy("cliVersion", cliVersion, 64)
        requireBoundedAgy("installationId", installationId, 128)
        requireBoundedAgy("registrationId", registrationId, 128)
        require(catalogJson.toByteArray(Charsets.UTF_8).size <= AntigravitySessionContract.MAX_CATALOG_JSON_BYTES) {
            "catalogJson exceeds max size"
        }
    }

    override fun describeContents(): Int = 0

    override fun writeToParcel(dest: Parcel, flags: Int) {
        dest.writeInt(if (accepted) 1 else 0)
        dest.writeString(errorCode)
        dest.writeString(cliVersion)
        dest.writeString(installationId)
        dest.writeString(registrationId)
        dest.writeLong(grantEpoch)
        dest.writeInt(if (loadSessionSupported) 1 else 0)
        dest.writeInt(if (resumeSessionSupported) 1 else 0)
        dest.writeInt(if (promptImageSupported) 1 else 0)
        dest.writeString(catalogJson)
        dest.writeLong(observedAtMillis)
    }

    companion object CREATOR : Parcelable.Creator<AntigravityCatalogResult> {
        override fun createFromParcel(source: Parcel): AntigravityCatalogResult =
            AntigravityCatalogResult(
                accepted = source.readInt() != 0,
                errorCode = source.readString(),
                cliVersion = source.readString().orEmpty(),
                installationId = source.readString().orEmpty(),
                registrationId = source.readString().orEmpty(),
                grantEpoch = source.readLong(),
                loadSessionSupported = source.readInt() != 0,
                resumeSessionSupported = source.readInt() != 0,
                promptImageSupported = source.readInt() != 0,
                catalogJson = source.readString().orEmpty(),
                observedAtMillis = source.readLong(),
            )

        override fun newArray(size: Int): Array<AntigravityCatalogResult?> = arrayOfNulls(size)
    }
}

data class AntigravityTurnOpenSpec(
    val channelId: String,
    val hostEpoch: Long,
    val bindingScopeKey: String,
    val expectedRegistrationId: String,
    val expectedGrantEpoch: Long,
    val relayPort: Int,
    val relaySecret: String,
    val policyRevision: Long = 1L,
    val maxFrameBytes: Int = AgentRuntimeContractVersion.MAX_PROTOCOL_FRAME_BYTES,
    val clientDeathToken: IBinder? = null,
) : Parcelable {
    init {
        require(channelId.isNotBlank()) { "channelId must not be blank" }
        requireBoundedAgy("channelId", channelId, 128)
        require(AntigravitySessionContract.SAFE_SCOPE_KEY.matches(bindingScopeKey)) {
            "bindingScopeKey must be a bounded safe identifier"
        }
        requireBoundedAgy("expectedRegistrationId", expectedRegistrationId, 128)
        require(relayPort in 1..65535) { "relayPort out of range" }
        require(AntigravitySessionContract.RELAY_SECRET_REGEX.matches(relaySecret)) {
            "relaySecret invalid"
        }
        require(maxFrameBytes in 4096..AgentRuntimeContractVersion.MAX_PROTOCOL_FRAME_BYTES) {
            "maxFrameBytes out of bounds"
        }
    }

    override fun describeContents(): Int = 0

    override fun writeToParcel(dest: Parcel, flags: Int) {
        dest.writeString(channelId)
        dest.writeLong(hostEpoch)
        dest.writeString(bindingScopeKey)
        dest.writeString(expectedRegistrationId)
        dest.writeLong(expectedGrantEpoch)
        dest.writeInt(relayPort)
        dest.writeString(relaySecret)
        dest.writeLong(policyRevision)
        dest.writeInt(maxFrameBytes)
        dest.writeStrongBinder(clientDeathToken)
    }

    companion object CREATOR : Parcelable.Creator<AntigravityTurnOpenSpec> {
        override fun createFromParcel(source: Parcel): AntigravityTurnOpenSpec =
            AntigravityTurnOpenSpec(
                channelId = source.readString().orEmpty(),
                hostEpoch = source.readLong(),
                bindingScopeKey = source.readString().orEmpty(),
                expectedRegistrationId = source.readString().orEmpty(),
                expectedGrantEpoch = source.readLong(),
                relayPort = source.readInt(),
                relaySecret = source.readString().orEmpty(),
                policyRevision = source.readLong(),
                maxFrameBytes = source.readInt(),
                clientDeathToken = source.readStrongBinder(),
            )

        override fun newArray(size: Int): Array<AntigravityTurnOpenSpec?> = arrayOfNulls(size)
    }
}

data class AntigravityTurnChannel(
    val channelId: String,
    val hostEpoch: Long,
    val accepted: Boolean,
    val errorCode: String?,
    val workspaceCwd: String?,
    val protocolReadFd: ParcelFileDescriptor?,
    val protocolWriteFd: ParcelFileDescriptor?,
) : Parcelable, AutoCloseable {
    init {
        requireBoundedAgy("channelId", channelId, 128)
        errorCode?.let { requireBoundedAgy("errorCode", it, 64) }
        workspaceCwd?.let { requireBoundedAgy("workspaceCwd", it, 512) }
    }

    override fun close() {
        closeQuietly(protocolReadFd)
        closeQuietly(protocolWriteFd)
    }

    override fun describeContents(): Int = Parcelable.CONTENTS_FILE_DESCRIPTOR

    override fun writeToParcel(dest: Parcel, flags: Int) {
        dest.writeString(channelId)
        dest.writeLong(hostEpoch)
        dest.writeInt(if (accepted) 1 else 0)
        dest.writeString(errorCode)
        dest.writeString(workspaceCwd)
        writeFd(dest, protocolReadFd, flags)
        writeFd(dest, protocolWriteFd, flags)
    }

    companion object CREATOR : Parcelable.Creator<AntigravityTurnChannel> {
        private fun writeFd(dest: Parcel, fd: ParcelFileDescriptor?, flags: Int) {
            if (fd != null) {
                dest.writeInt(1)
                fd.writeToParcel(dest, flags)
            } else {
                dest.writeInt(0)
            }
        }

        private fun readFd(source: Parcel): ParcelFileDescriptor? =
            if (source.readInt() != 0) ParcelFileDescriptor.CREATOR.createFromParcel(source) else null

        fun closeQuietly(fd: ParcelFileDescriptor?) {
            try {
                fd?.close()
            } catch (_: Throwable) {
            }
        }

        override fun createFromParcel(source: Parcel): AntigravityTurnChannel =
            AntigravityTurnChannel(
                channelId = source.readString().orEmpty(),
                hostEpoch = source.readLong(),
                accepted = source.readInt() != 0,
                errorCode = source.readString(),
                workspaceCwd = source.readString(),
                protocolReadFd = readFd(source),
                protocolWriteFd = readFd(source),
            )

        override fun newArray(size: Int): Array<AntigravityTurnChannel?> = arrayOfNulls(size)
    }
}

/**
 * Pure sanitized catalog representation shared across companion probe and host UI/planner.
 */
data class AntigravityCatalogModel(
    val value: String,
    val displayName: String,
    val description: String? = null,
    val groupName: String? = null,
    val serverOrder: Int = 0,
    val isDefault: Boolean = false,
    val effortIds: List<String>? = null,
    val defaultEffort: String? = null,
)

data class AntigravityThoughtOption(
    val value: String,
    val displayName: String,
    val description: String? = null,
)

data class AntigravityCatalogSnapshot(
    val cliVersion: String,
    val installationId: String,
    val registrationId: String,
    val grantEpoch: Long,
    val observedAtMillis: Long,
    val loadSessionSupported: Boolean,
    val resumeSessionSupported: Boolean,
    val promptImageSupported: Boolean,
    val defaultModelValue: String?,
    val models: List<AntigravityCatalogModel>,
    val defaultThoughtLevel: String?,
    val thoughtLevels: List<AntigravityThoughtOption>,
    val supportsAuto: Boolean = false,
    val supportsHttpMcp: Boolean = false,
) {
    fun levelsFor(id: String?): List<AntigravityThoughtOption> {
        val model = models.firstOrNull { it.value == id } ?: return emptyList()
        // Earlier companions reported only the active model's options.
        val ids = model.effortIds ?: return if (id == defaultModelValue) thoughtLevels else emptyList()
        return thoughtLevels.filter { it.value in ids }
    }

    fun isExpired(nowMillis: Long, ttlMillis: Long = DEFAULT_TTL_MILLIS): Boolean =
        nowMillis - observedAtMillis > ttlMillis

    companion object {
        const val DEFAULT_TTL_MILLIS: Long = 5 * 60 * 1000L
    }
}

object AntigravityCatalogCodec {
    fun encode(
        defaultModelValue: String?,
        models: List<AntigravityCatalogModel>,
        defaultThoughtLevel: String?,
        thoughtLevels: List<AntigravityThoughtOption>,
        supportsAuto: Boolean = false,
        supportsHttpMcp: Boolean = false,
    ): String {
        val root = JSONObject().put("supportsAuto", supportsAuto).put("supportsHttpMcp", supportsHttpMcp)
        if (!defaultModelValue.isNullOrBlank()) root.put("defaultModel", defaultModelValue)
        if (!defaultThoughtLevel.isNullOrBlank()) root.put("defaultThoughtLevel", defaultThoughtLevel)
        val modelsArr = JSONArray()
        models.forEachIndexed { index, m ->
            modelsArr.put(
                JSONObject()
                    .put("value", m.value)
                    .put("name", m.displayName)
                    .put("order", index)
                    .apply {
                        m.effortIds?.let { put("efforts", JSONArray(it)) }
                        m.defaultEffort?.let { put("defaultEffort", it) }
                        m.description?.takeIf { it.isNotBlank() }?.let { put("description", it.take(256)) }
                        m.groupName?.takeIf { it.isNotBlank() }?.let { put("group", it.take(96)) }
                    },
            )
        }
        root.put("models", modelsArr)
        val thoughtsArr = JSONArray()
        thoughtLevels.forEach { t ->
            thoughtsArr.put(
                JSONObject()
                    .put("value", t.value)
                    .put("name", t.displayName)
                    .apply {
                        t.description?.takeIf { it.isNotBlank() }?.let { put("description", it.take(256)) }
                    },
            )
        }
        root.put("thoughtLevels", thoughtsArr)
        return root.toString()
    }

    fun decode(result: AntigravityCatalogResult): AntigravityCatalogSnapshot? {
        if (!result.accepted || result.catalogJson.isBlank()) return null
        val root = runCatching { JSONObject(result.catalogJson) }.getOrNull() ?: return null
        val defaultModel = root.optString("defaultModel").takeIf { it.isNotBlank() }
        val defaultThought = root.optString("defaultThoughtLevel").takeIf { it.isNotBlank() }
        val modelsArr = root.optJSONArray("models") ?: JSONArray()
        val seenModels = LinkedHashSet<String>()
        val models = mutableListOf<AntigravityCatalogModel>()
        for (i in 0 until modelsArr.length()) {
            val obj = modelsArr.optJSONObject(i) ?: continue
            val value = obj.optString("value").trim()
            if (value.isEmpty() || !seenModels.add(value)) continue
            models += AntigravityCatalogModel(
                value = value,
                displayName = obj.optString("name").ifBlank { value }.take(128),
                description = obj.optString("description").takeIf { it.isNotBlank() }?.take(256),
                groupName = obj.optString("group").takeIf { it.isNotBlank() }?.take(96),
                serverOrder = obj.optInt("order", i),
                isDefault = value == defaultModel,
                effortIds = obj.optJSONArray("efforts")?.let { ids ->
                    List(ids.length()) { ids.optString(it) }.filter { it.isNotBlank() }
                },
                defaultEffort = obj.optString("defaultEffort").takeIf { it.isNotBlank() },
            )
        }
        val thoughtsArr = root.optJSONArray("thoughtLevels") ?: JSONArray()
        val seenThoughts = LinkedHashSet<String>()
        val thoughtLevels = mutableListOf<AntigravityThoughtOption>()
        for (i in 0 until thoughtsArr.length()) {
            val obj = thoughtsArr.optJSONObject(i) ?: continue
            val value = obj.optString("value").trim()
            if (value.isEmpty() || !seenThoughts.add(value)) continue
            thoughtLevels += AntigravityThoughtOption(
                value = value,
                displayName = obj.optString("name").ifBlank { value }.take(96),
                description = obj.optString("description").takeIf { it.isNotBlank() }?.take(256),
            )
        }
        return AntigravityCatalogSnapshot(
            cliVersion = result.cliVersion,
            installationId = result.installationId,
            registrationId = result.registrationId,
            grantEpoch = result.grantEpoch,
            observedAtMillis = result.observedAtMillis,
            loadSessionSupported = result.loadSessionSupported,
            resumeSessionSupported = result.resumeSessionSupported,
            promptImageSupported = result.promptImageSupported,
            defaultModelValue = defaultModel,
            models = models,
            defaultThoughtLevel = defaultThought,
            thoughtLevels = thoughtLevels,
            supportsAuto = root.optBoolean("supportsAuto"),
            supportsHttpMcp = root.optBoolean("supportsHttpMcp"),
        )
    }
}
