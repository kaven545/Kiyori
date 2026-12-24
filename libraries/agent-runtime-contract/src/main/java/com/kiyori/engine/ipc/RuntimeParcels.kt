package com.kiyori.engine.ipc

import android.os.Parcel
import android.os.ParcelFileDescriptor
import android.os.Parcelable

object AgentRuntimeContractVersion {
    const val MAJOR: Int = 1
    const val MINOR: Int = 2
    const val MAX_CONTROL_STRING_LENGTH: Int = 1024
    const val MAX_CAPABILITIES_COUNT: Int = 64
    const val MAX_PROTOCOL_FRAME_BYTES: Int = 4 * 1024 * 1024
    const val MAX_PENDING_BYTES: Int = 8 * 1024 * 1024
    const val MAX_STDERR_RING_BYTES: Int = 64 * 1024
    const val MAX_AUTH_PIPE_BYTES: Int = 16 * 1024
    const val PERMISSION_BIND_CODEX_RUNTIME: String = "com.kiyori.permission.BIND_CODEX_RUNTIME"
    const val CODEX_RUNTIME_SERVICE_ACTION: String = "com.kiyori.engine.action.BIND_CODEX_RUNTIME"
}

private fun requireBounded(name: String, value: String, maxLen: Int = AgentRuntimeContractVersion.MAX_CONTROL_STRING_LENGTH) {
    require(value.length <= maxLen) { "$name exceeds max length $maxLen" }
}

data class ClientHello(
    val clientPackage: String,
    val clientVersion: String,
    val contractMajor: Int = AgentRuntimeContractVersion.MAJOR,
    val contractMinor: Int = AgentRuntimeContractVersion.MINOR,
    val requestNonce: String,
) : Parcelable {
    init {
        requireBounded("clientPackage", clientPackage, 256)
        requireBounded("clientVersion", clientVersion, 64)
        requireBounded("requestNonce", requestNonce, 128)
    }

    override fun describeContents(): Int = 0

    override fun writeToParcel(dest: Parcel, flags: Int) {
        dest.writeString(clientPackage)
        dest.writeString(clientVersion)
        dest.writeInt(contractMajor)
        dest.writeInt(contractMinor)
        dest.writeString(requestNonce)
    }

    companion object CREATOR : Parcelable.Creator<ClientHello> {
        override fun createFromParcel(source: Parcel): ClientHello =
            ClientHello(
                clientPackage = source.readString().orEmpty(),
                clientVersion = source.readString().orEmpty(),
                contractMajor = source.readInt(),
                contractMinor = source.readInt(),
                requestNonce = source.readString().orEmpty(),
            )

        override fun newArray(size: Int): Array<ClientHello?> = arrayOfNulls(size)
    }
}

data class RuntimeHello(
    val contractMajor: Int,
    val contractMinor: Int,
    val runtimeId: String,
    val companionVersion: String,
    val cliVersion: String,
    val protocolSchemaDigest: String,
    val hostEpoch: Long,
    val binaryReady: Boolean,
    val statusCode: String,
    val supportedCapabilities: List<String>,
) : Parcelable {
    init {
        requireBounded("runtimeId", runtimeId, 128)
        requireBounded("companionVersion", companionVersion, 64)
        requireBounded("cliVersion", cliVersion, 64)
        requireBounded("protocolSchemaDigest", protocolSchemaDigest, 128)
        requireBounded("statusCode", statusCode, 64)
        require(supportedCapabilities.size <= AgentRuntimeContractVersion.MAX_CAPABILITIES_COUNT) {
            "supportedCapabilities exceeds max count"
        }
        supportedCapabilities.forEach { requireBounded("capability", it, 64) }
    }

    override fun describeContents(): Int = 0

    override fun writeToParcel(dest: Parcel, flags: Int) {
        dest.writeInt(contractMajor)
        dest.writeInt(contractMinor)
        dest.writeString(runtimeId)
        dest.writeString(companionVersion)
        dest.writeString(cliVersion)
        dest.writeString(protocolSchemaDigest)
        dest.writeLong(hostEpoch)
        dest.writeInt(if (binaryReady) 1 else 0)
        dest.writeString(statusCode)
        dest.writeStringList(supportedCapabilities)
    }

    companion object CREATOR : Parcelable.Creator<RuntimeHello> {
        override fun createFromParcel(source: Parcel): RuntimeHello =
            RuntimeHello(
                contractMajor = source.readInt(),
                contractMinor = source.readInt(),
                runtimeId = source.readString().orEmpty(),
                companionVersion = source.readString().orEmpty(),
                cliVersion = source.readString().orEmpty(),
                protocolSchemaDigest = source.readString().orEmpty(),
                hostEpoch = source.readLong(),
                binaryReady = source.readInt() != 0,
                statusCode = source.readString().orEmpty(),
                supportedCapabilities = source.createStringArrayList().orEmpty(),
            )

        override fun newArray(size: Int): Array<RuntimeHello?> = arrayOfNulls(size)
    }
}

data class RuntimeOpenSpec(
    val sessionId: String,
    val hostEpoch: Long,
    val registrationPartitionId: String,
    val fundingMode: String,
    val securityLevel: String,
    val enableWorkspaceTools: Boolean,
    val maxFrameBytes: Int = AgentRuntimeContractVersion.MAX_PROTOCOL_FRAME_BYTES,
) : Parcelable {
    init {
        require(sessionId.isNotBlank()) { "sessionId must not be blank" }
        requireBounded("sessionId", sessionId, 128)
        require(registrationPartitionId.isNotBlank()) { "registrationPartitionId must not be blank" }
        requireBounded("registrationPartitionId", registrationPartitionId, 128)
        requireBounded("fundingMode", fundingMode, 64)
        requireBounded("securityLevel", securityLevel, 32)
        require(maxFrameBytes in 4096..AgentRuntimeContractVersion.MAX_PROTOCOL_FRAME_BYTES) {
            "maxFrameBytes out of bounds"
        }
    }

    override fun describeContents(): Int = 0

    override fun writeToParcel(dest: Parcel, flags: Int) {
        dest.writeString(sessionId)
        dest.writeLong(hostEpoch)
        dest.writeString(registrationPartitionId)
        dest.writeString(fundingMode)
        dest.writeString(securityLevel)
        dest.writeInt(if (enableWorkspaceTools) 1 else 0)
        dest.writeInt(maxFrameBytes)
    }

    companion object CREATOR : Parcelable.Creator<RuntimeOpenSpec> {
        override fun createFromParcel(source: Parcel): RuntimeOpenSpec =
            RuntimeOpenSpec(
                sessionId = source.readString().orEmpty(),
                hostEpoch = source.readLong(),
                registrationPartitionId = source.readString().orEmpty(),
                fundingMode = source.readString().orEmpty(),
                securityLevel = source.readString().orEmpty(),
                enableWorkspaceTools = source.readInt() != 0,
                maxFrameBytes = source.readInt(),
            )

        override fun newArray(size: Int): Array<RuntimeOpenSpec?> = arrayOfNulls(size)
    }
}

data class RuntimeChannel(
    val sessionId: String,
    val hostEpoch: Long,
    val accepted: Boolean,
    val errorCode: String?,
    val protocolReadFd: ParcelFileDescriptor?,
    val protocolWriteFd: ParcelFileDescriptor?,
    val toolReadFd: ParcelFileDescriptor?,
    val toolWriteFd: ParcelFileDescriptor?,
) : Parcelable, AutoCloseable {
    init {
        requireBounded("sessionId", sessionId, 128)
        errorCode?.let { requireBounded("errorCode", it, 64) }
    }

    override fun close() {
        closeQuietly(protocolReadFd)
        closeQuietly(protocolWriteFd)
        closeQuietly(toolReadFd)
        closeQuietly(toolWriteFd)
    }

    override fun describeContents(): Int = Parcelable.CONTENTS_FILE_DESCRIPTOR

    override fun writeToParcel(dest: Parcel, flags: Int) {
        dest.writeString(sessionId)
        dest.writeLong(hostEpoch)
        dest.writeInt(if (accepted) 1 else 0)
        dest.writeString(errorCode)
        writeFd(dest, protocolReadFd, flags)
        writeFd(dest, protocolWriteFd, flags)
        writeFd(dest, toolReadFd, flags)
        writeFd(dest, toolWriteFd, flags)
    }

    companion object CREATOR : Parcelable.Creator<RuntimeChannel> {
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

        override fun createFromParcel(source: Parcel): RuntimeChannel =
            RuntimeChannel(
                sessionId = source.readString().orEmpty(),
                hostEpoch = source.readLong(),
                accepted = source.readInt() != 0,
                errorCode = source.readString(),
                protocolReadFd = readFd(source),
                protocolWriteFd = readFd(source),
                toolReadFd = readFd(source),
                toolWriteFd = readFd(source),
            )

        override fun newArray(size: Int): Array<RuntimeChannel?> = arrayOfNulls(size)
    }
}
