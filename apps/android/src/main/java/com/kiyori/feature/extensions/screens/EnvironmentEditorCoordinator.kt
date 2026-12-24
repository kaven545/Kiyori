package com.kiyori.feature.extensions.screens

import com.ai.assistance.operit.core.tools.EnvVarScope
import com.kiyori.data.preferences.EnvironmentEditConflictException
import com.kiyori.data.preferences.EnvironmentValueEdit
import kotlinx.coroutines.CancellationException

internal enum class EnvironmentCommitFailureKind {
    CONFLICT,
    IO_ERROR,
}

internal sealed interface EnvironmentCommitResult {
    data class AllSaved(
        val savedEdits: Map<PackageEnvironmentVariableKey, EnvironmentValueEdit>,
    ) : EnvironmentCommitResult

    /**
     * 双存储顺序提交时，若全局存储已提交而包级存储失败/冲突，只将已成功部分合入基线，
     * 未成功部分留在草稿，支持“仅重试未保存项”或“重新加载最新值”。
     */
    data class PartialFailure(
        val savedEdits: Map<PackageEnvironmentVariableKey, EnvironmentValueEdit>,
        val unsavedEdits: Map<PackageEnvironmentVariableKey, EnvironmentValueEdit>,
        val failedScope: EnvVarScope,
        val failureKind: EnvironmentCommitFailureKind,
    ) : EnvironmentCommitResult

    data class Failed(
        val unsavedEdits: Map<PackageEnvironmentVariableKey, EnvironmentValueEdit>,
        val failedScope: EnvVarScope,
        val failureKind: EnvironmentCommitFailureKind,
    ) : EnvironmentCommitResult
}

/**
 * 统一的双存储提交协调器（EnvPreferences + ToolPkgHostEnvironmentRepository）。
 * 不向调用方暴露任何敏感字段原文，仅返回受影响的键集合与固定失败分类。
 */
internal suspend fun commitDualStoreEnvironmentEdits(
    edits: Map<PackageEnvironmentVariableKey, EnvironmentValueEdit>,
    commitGlobal: suspend (Map<String, EnvironmentValueEdit>) -> Unit,
    commitPackage: suspend (Map<Pair<String, String>, EnvironmentValueEdit>) -> Unit,
): EnvironmentCommitResult {
    if (edits.isEmpty()) return EnvironmentCommitResult.AllSaved(emptyMap())

    val globalEdits = edits.filterKeys { it.scope == EnvVarScope.GLOBAL }
    val packageEdits = edits.filterKeys { it.scope == EnvVarScope.PACKAGE }

    val saved = LinkedHashMap<PackageEnvironmentVariableKey, EnvironmentValueEdit>()

    if (globalEdits.isNotEmpty()) {
        try {
            commitGlobal(globalEdits.mapKeys { it.key.variableName })
            saved.putAll(globalEdits)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (conflict: EnvironmentEditConflictException) {
            return EnvironmentCommitResult.Failed(
                unsavedEdits = edits,
                failedScope = EnvVarScope.GLOBAL,
                failureKind = EnvironmentCommitFailureKind.CONFLICT,
            )
        } catch (_: Exception) {
            return EnvironmentCommitResult.Failed(
                unsavedEdits = edits,
                failedScope = EnvVarScope.GLOBAL,
                failureKind = EnvironmentCommitFailureKind.IO_ERROR,
            )
        }
    }

    if (packageEdits.isNotEmpty()) {
        try {
            commitPackage(
                packageEdits.mapKeys { requireNotNull(it.key.ownerPackageName) to it.key.variableName }
            )
            saved.putAll(packageEdits)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (conflict: EnvironmentEditConflictException) {
            return if (saved.isNotEmpty()) {
                EnvironmentCommitResult.PartialFailure(
                    savedEdits = saved,
                    unsavedEdits = packageEdits,
                    failedScope = EnvVarScope.PACKAGE,
                    failureKind = EnvironmentCommitFailureKind.CONFLICT,
                )
            } else {
                EnvironmentCommitResult.Failed(
                    unsavedEdits = packageEdits,
                    failedScope = EnvVarScope.PACKAGE,
                    failureKind = EnvironmentCommitFailureKind.CONFLICT,
                )
            }
        } catch (_: Exception) {
            return if (saved.isNotEmpty()) {
                EnvironmentCommitResult.PartialFailure(
                    savedEdits = saved,
                    unsavedEdits = packageEdits,
                    failedScope = EnvVarScope.PACKAGE,
                    failureKind = EnvironmentCommitFailureKind.IO_ERROR,
                )
            } else {
                EnvironmentCommitResult.Failed(
                    unsavedEdits = packageEdits,
                    failedScope = EnvVarScope.PACKAGE,
                    failureKind = EnvironmentCommitFailureKind.IO_ERROR,
                )
            }
        }
    }

    return EnvironmentCommitResult.AllSaved(savedEdits = saved)
}

internal fun applyCommittedEditsToBaseline(
    baseline: Map<PackageEnvironmentVariableKey, String>,
    savedEdits: Map<PackageEnvironmentVariableKey, EnvironmentValueEdit>,
): Map<PackageEnvironmentVariableKey, String> {
    if (savedEdits.isEmpty()) return baseline
    return baseline + savedEdits.mapValues { it.value.value }
}
