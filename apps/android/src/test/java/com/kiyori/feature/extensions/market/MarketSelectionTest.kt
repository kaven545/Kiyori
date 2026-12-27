package com.kiyori.feature.extensions.market

import com.ai.assistance.operit.data.api.ArtifactProjectDetailResponse
import com.ai.assistance.operit.data.api.ArtifactProjectVersionResponse
import com.ai.assistance.operit.data.api.MarketV2Artifact
import com.ai.assistance.operit.data.api.MarketV2Asset
import com.ai.assistance.operit.data.api.MarketV2Entry
import com.ai.assistance.operit.data.api.MarketV2Version
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class MarketSelectionTest {
    @get:Rule val temporary = TemporaryFolder()

    private val old = MarketV2Version(
        id = "A", version = "1", runtimePackageId = "demo_pkg",
        minAppVer = "1.12.0", maxAppVer = "1.99.99", apiVersion = "1.2.0"
    )
    private val current = old.copy(id = "B", version = "2", minAppVer = "2.0.0", maxAppVer = "2.99.99", apiVersion = "2.0.1")
    private val first = MarketV2Asset(id = "one", versionId = old.id, name = "demo.js", sha256 = "a".repeat(64))
    private val second = first.copy(id = "two", versionId = current.id, assetName = "new.ts", sha256 = "b".repeat(64))
    private val entry = MarketV2Entry(
        id = "entry", type = "script", artifact = MarketV2Artifact(runtimePkg = "Demo.Pkg"),
        latestVersion = current, versions = listOf(old, current), assets = listOf(first, second)
    )

    private fun url(id: String) = "https://market.invalid/assets/$id/download"

    // 模拟兼容映射将首行当作默认版本，避免构造持有认证与网络依赖的服务。
    private fun project(snapshot: MarketV2Entry): ArtifactProjectDetailResponse {
        val assets = snapshot.assets.associateBy { it.versionId }
        return ArtifactProjectDetailResponse(
            defaultVersionId = snapshot.versions.first().id,
            versions = snapshot.versions.map { version ->
                val asset = assets.getValue(version.id)
                ArtifactProjectVersionResponse(
                    entry = snapshot.copy(latestVersion = version, assets = listOf(asset)),
                    projectId = requireNotNull(snapshot.artifact).projectId, version = version.version,
                    type = snapshot.type, versionId = version.id, runtimePackageId = version.runtimePackageId,
                    minSupportedAppVersion = version.minAppVer, maxSupportedAppVersion = version.maxAppVer,
                    apiVersion = version.apiVersion, assetId = asset.id, assetName = asset.assetName.ifBlank { asset.name },
                    sha256 = asset.sha256, downloadUrl = url(asset.id)
                )
            }
        )
    }

    private fun assertInstalled(snapshot: MarketV2Entry, expected: MarketV2Asset) {
        val root = temporary.newFolder()
        val calls = mutableListOf<String>()
        val result = installSelectedMarketArtifact(snapshot, ::project, ::url, install = { versions, target ->
            assertEquals(snapshot.versions.map { it.id }, versions.map { it.versionId })
            assertEquals(expected.versionId, target.versionId)
            assertEquals(expected.sha256, target.sha256)
            calls += target.downloadUrl
            "installed"
        }, mark = { runtimeId, selected ->
            calls += runtimeId
            writeMarketInstallMarker(root, selected)
        })
        assertEquals("installed", result)
        assertEquals(listOf(url(expected.id), "demo_pkg"), calls)
        assertEquals(MarketInstallMarker(entry.id, expected.versionId), readMarketInstallMarker(root))
    }

    private fun assertRejected(
        snapshot: MarketV2Entry,
        map: (MarketV2Entry) -> ArtifactProjectDetailResponse = ::project
    ) {
        val root = temporary.newFolder()
        var installs = 0
        assertThrows(IllegalArgumentException::class.java) {
            installSelectedMarketArtifact(snapshot, map, ::url, install = { _, _ -> installs++ },
                mark = { _, selected -> writeMarketInstallMarker(root, selected) })
        }
        assertEquals(0, installs)
        assertNull(readMarketInstallMarker(root))
    }

    @Test fun reversedListsAndHistoricalChoiceKeepDownloadDigestAndMarkerTogether() {
        assertInstalled(entry.copy(versions = listOf(old.copy(minAppVer = "3.0.0"), current)), second)
        val reversed = entry.copy(versions = entry.versions.reversed(), assets = entry.assets.reversed())
        val historical = MarketSelectionRules.forDisplay(reversed, old)
        assertEquals(reversed.versions, historical.versions)
        assertInstalled(historical, first)
        val toolpkg = second.copy(assetName = "demo.toolpkg")
        assertInstalled(entry.copy(type = "package", assets = listOf(toolpkg, first)), toolpkg)
    }

    @Test fun missingDuplicateOrInconsistentDeclarationsDoNotReachInstallation() {
        assertRejected(entry.copy(latestVersion = null))
        assertRejected(entry.copy(versions = listOf(old)))
        val duplicate = entry.copy(versions = listOf(old, old, current))
        assertRejected(MarketSelectionRules.forDisplay(duplicate, old))
        val conflict = entry.copy(latestVersion = current.copy(apiVersion = "1.2.0"))
        assertRejected(MarketSelectionRules.forDisplay(conflict, current))
        assertRejected(entry.copy(artifact = MarketV2Artifact(runtimePkg = "other")))
    }

    @Test fun assetIdentityCannotBeInferredFromFirstOrLastRow() {
        assertFalse(entry.copy(assets = listOf(first)).canInstallFromUnifiedMarket())
        assertTrue(entry.copy(assets = listOf(first.copy(id = ""), second)).canInstallFromUnifiedMarket())
        assertRejected(entry.copy(assets = listOf(first)))
        assertRejected(entry.copy(assets = entry.assets + second.copy(id = "extra")))
        assertRejected(entry.copy(assets = listOf(first.copy(id = second.id), second)))
        assertRejected(entry.copy(assets = listOf(first, second.copy(sha256 = ""))))
        assertRejected(entry.copy(assets = listOf(first, second.copy(id = ".."))))
        assertRejected(entry.copy(assets = listOf(first, second.copy(assetName = "other.toolpkg"))))
    }

    @Test fun unsupportedSelectedHostOrApiIsRejectedEvenWithCompatibleFirstRow() {
        for (bad in listOf(current.copy(minAppVer = "3.0.0"), current.copy(apiVersion = "3.0.0"))) {
            assertRejected(entry.copy(versions = listOf(old, bad), latestVersion = bad))
        }
    }

    @Test fun missingAmbiguousOrMismatchedMappedTargetCannotReachDownload() {
        val rows = project(entry).versions
        val selected = rows.last()
        for (versions in listOf(
            listOf(rows.first()), rows + selected, listOf(selected.copy(sha256 = first.sha256)),
            listOf(selected.copy(downloadUrl = url(first.id))), listOf(selected.copy(runtimePackageId = "other")),
            listOf(selected.copy(projectId = "other")), listOf(selected.copy(version = old.version)),
            listOf(selected.copy(entry = selected.entry.copy(assets = listOf(first))))
        )) {
            assertRejected(entry) { ArtifactProjectDetailResponse(versions = versions) }
        }
    }

    @Test fun originalListsCannotChangeAnInFlightSelection() {
        val versions = entry.versions.toMutableList()
        val assets = entry.assets.toMutableList()
        val snapshot = MarketSelectionRules.select(entry.copy(versions = versions, assets = assets), current.id)
        versions.clear()
        assets.clear()
        assertEquals(entry.versions, snapshot.entry.versions)
        assertEquals(second.id, snapshot.projectVersion(project(snapshot.entry).versions, ::url).assetId)
    }
}
