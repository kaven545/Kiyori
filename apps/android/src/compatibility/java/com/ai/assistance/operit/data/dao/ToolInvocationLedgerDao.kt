package com.ai.assistance.operit.data.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import com.ai.assistance.operit.data.model.ToolInvocationLedgerEntity

@Dao
interface ToolInvocationLedgerDao {
    /** 仅由 ProviderExecutionRepository 的同一 Room 事务在校验 Rust 转换后使用。 */
    @Update
    suspend fun updateCoordinatedInvocation(invocation: ToolInvocationLedgerEntity): Int
    @Query(
        """
        SELECT * FROM tool_invocation_ledger
        WHERE provider = :provider
            AND remoteResponseId = :remoteResponseId
            AND callId = :callId
        LIMIT 1
        """
    )
    suspend fun getInvocation(
        provider: String,
        remoteResponseId: String,
        callId: String,
    ): ToolInvocationLedgerEntity?

    @Query(
        """
        SELECT * FROM tool_invocation_ledger
        WHERE localExecutionId = :localExecutionId
        ORDER BY createdAt ASC
        """
    )
    suspend fun getInvocationsForExecution(
        localExecutionId: String,
    ): List<ToolInvocationLedgerEntity>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertIgnoringDuplicate(invocation: ToolInvocationLedgerEntity): Long

}

sealed interface ToolInvocationRegistration {
    val invocation: ToolInvocationLedgerEntity

    data class Created(override val invocation: ToolInvocationLedgerEntity) :
        ToolInvocationRegistration

    data class Existing(override val invocation: ToolInvocationLedgerEntity) :
        ToolInvocationRegistration
}
