package com.kiyori.feature.extensions.market

import com.ai.assistance.operit.data.api.ArtifactProjectVersionResponse
import com.ai.assistance.operit.data.api.MarketV2Asset
import com.ai.assistance.operit.data.api.MarketV2Entry
import com.ai.assistance.operit.data.api.MarketV2Version
import com.ai.assistance.operit.ui.features.packages.market.PublishArtifactType
import com.ai.assistance.operit.ui.features.packages.market.isCompatibleWithCurrentHost
import com.kiyori.capability.extensions.market.sameArtifactRuntimePackageId

internal object MarketSelectionRules {
    private val sha256 = Regex("[a-fA-F0-9]{64}")

    // 保留原始候选集。切回默认版时也不能用历史行覆盖同 ID 但内容不同的声明。
    fun forDisplay(original: MarketV2Entry, version: MarketV2Version): MarketV2Entry =
        if (original.latestVersion?.id == version.id) original else original.copy(latestVersion = version)

    fun select(entry: MarketV2Entry, selectedVersionId: String): MarketArtifactSelection {
        val snapshot = entry.copy(versions = entry.versions.toList(), assets = entry.assets.toList())
        val artifact = requireNotNull(snapshot.artifact) { "Missing market artifact" }
        val type = requireNotNull(PublishArtifactType.fromWireValue(snapshot.type)) { "Invalid artifact type" }
        require(snapshot.id.isNotBlank() && selectedVersionId.isNotBlank() && selectedVersionId == selectedVersionId.trim()) {
            "Missing or invalid market identity"
        }
        val version = requireNotNull(snapshot.versions.singleOrNull { it.id == selectedVersionId }) {
            "Missing or ambiguous artifact version"
        }
        require(version == snapshot.latestVersion) { "Artifact version differs from the selected declaration" }
        require(snapshot.isCompatibleWithCurrentHost()) { "Incompatible market artifact" }
        val runtimeId = artifact.runtimePkg.orEmpty()
        require(
            version.runtimePackageId.isNotBlank() &&
                (runtimeId.isBlank() || sameArtifactRuntimePackageId(version.runtimePackageId, runtimeId)) &&
                (artifact.projectId.isBlank() || version.projectId.isBlank() || version.projectId == artifact.projectId)
        ) { "Inconsistent artifact identity" }

        val asset = requireNotNull(snapshot.assets.singleOrNull { it.versionId == version.id }) {
            "Missing or ambiguous artifact asset"
        }
        require(
            // 下载 URL 以单个路径段追加 ID，点段会改变实际目标。
            asset.id.isNotBlank() && asset.id == asset.id.trim() && asset.id != "." && asset.id != ".." &&
                snapshot.assets.count { it.id.trim() == asset.id } == 1 && sha256.matches(asset.sha256)
        ) { "Missing or invalid artifact asset identity" }
        val extension = asset.assetName.ifBlank { asset.name }.substringAfterLast('.', "").lowercase()
        val supported = when (type) {
            PublishArtifactType.PACKAGE -> extension == "toolpkg"
            PublishArtifactType.SCRIPT -> extension in setOf("js", "ts", "hjson")
        }
        require(supported) { "Unsupported market artifact format" }
        return MarketArtifactSelection(snapshot, version, asset)
    }
}

internal class MarketArtifactSelection(
    val entry: MarketV2Entry,
    private val version: MarketV2Version,
    private val asset: MarketV2Asset
) {
    // 兼容层的 defaultVersionId 来自列表首项，只按本次选择匹配，保留其他节点供本地变体识别。
    fun projectVersion(
        versions: List<ArtifactProjectVersionResponse>,
        downloadUrlForAsset: (String) -> String
    ): ArtifactProjectVersionResponse {
        val target = requireNotNull(versions.singleOrNull { it.versionId == version.id }) {
            "Missing or ambiguous project version"
        }
        require(
            target.entry.id == entry.id && target.type == entry.type && target.projectId == entry.artifact?.projectId &&
                target.entry.latestVersion == version && target.version == version.version &&
                target.runtimePackageId == version.runtimePackageId && target.entry.assets.singleOrNull() == asset &&
                target.assetId == asset.id && target.sha256 == asset.sha256 &&
                target.downloadUrl.isNotBlank() && target.downloadUrl == downloadUrlForAsset(asset.id) &&
                target.assetName == asset.assetName.ifBlank { asset.name } &&
                target.minSupportedAppVersion == version.minAppVer && target.maxSupportedAppVersion == version.maxAppVer &&
                target.apiVersion == version.apiVersion
        ) { "Project version differs from the selected artifact" }
        return target
    }
}
