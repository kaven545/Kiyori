package com.ai.assistance.operit.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.ai.assistance.operit.data.dao.ChatContentDao
import com.ai.assistance.operit.data.dao.ChatDao
import com.ai.assistance.operit.data.dao.ConversationAuditDao
import com.ai.assistance.operit.data.dao.MessageDao
import com.ai.assistance.operit.data.dao.MessageProviderStateDao
import com.ai.assistance.operit.data.dao.MessageVariantDao
import com.ai.assistance.operit.data.dao.ProviderExecutionDao
import com.ai.assistance.operit.data.dao.ToolInvocationLedgerDao
import com.ai.assistance.operit.data.model.ChatEntity
import com.ai.assistance.operit.data.model.ConversationAuditEntity
import com.ai.assistance.operit.data.model.ConversationAuditEventEntity
import com.ai.assistance.operit.data.model.ConversationAuditEventPayloadEntity
import com.ai.assistance.operit.data.model.ConversationAuditPayloadEntity
import com.ai.assistance.operit.data.model.ConversationAuditSealEntity
import com.ai.assistance.operit.data.model.ConversationMessageProjectionEntity
import com.ai.assistance.operit.data.model.ConversationMessageRevisionEntity
import com.ai.assistance.operit.data.model.MessageEntity
import com.ai.assistance.operit.data.model.MessageProviderStateEntity
import com.ai.assistance.operit.data.model.MessageVariantEntity
import com.ai.assistance.operit.data.model.ProviderExecutionEntity
import com.ai.assistance.operit.data.model.ProviderExecutionEventEntity
import com.ai.assistance.operit.data.model.ToolInvocationLedgerEntity
import com.kiyori.data.agent.AgentProject
import com.kiyori.data.agent.AgentProjectChat
import com.kiyori.data.agent.AgentProjectDao
import com.kiyori.data.agent.AgentProjectFolder
import com.kiyori.data.agent.ChatGoal
import com.kiyori.data.agent.ChatTask
import com.kiyori.data.agent.ConversationPlanDao
import com.kiyori.data.agent.ConversationTurnStepDao
import com.kiyori.data.agent.ConversationTurnStepEntity
import com.kiyori.data.agent.SubagentSessionDao
import com.kiyori.data.agent.SubagentSessionEntity
import com.kiyori.data.engines.ArtifactLinkEntity
import com.kiyori.data.engines.ArtifactObjectEntity
import com.kiyori.data.engines.EngineActionEntity
import com.kiyori.data.engines.EngineArtifactEntity
import com.kiyori.data.engines.EngineBindingEntity
import com.kiyori.data.engines.EngineDao
import com.kiyori.data.engines.EngineItemEntity
import com.kiyori.data.engines.EngineRunEntity
import com.kiyori.data.engines.RuntimeOperationEntity
import com.kiyori.data.engines.RuntimeSupportDao
import com.kiyori.data.engines.TurnTargetEntity
import com.kiyori.data.engines.WorkspaceRootEntity

/** 应用数据库，包含聊天表和消息表 */
@Database(
    entities = [
        ChatEntity::class,
        MessageEntity::class,
        MessageVariantEntity::class,
        ProviderExecutionEntity::class,
        ProviderExecutionEventEntity::class,
        MessageProviderStateEntity::class,
        ToolInvocationLedgerEntity::class,
        ConversationAuditEntity::class,
        ConversationAuditEventEntity::class,
        ConversationAuditPayloadEntity::class,
        ConversationAuditEventPayloadEntity::class,
        ConversationMessageRevisionEntity::class,
        ConversationMessageProjectionEntity::class,
        ConversationAuditSealEntity::class,
        AgentProject::class,
        AgentProjectFolder::class,
        AgentProjectChat::class,
        ChatGoal::class,
        ChatTask::class,
        SubagentSessionEntity::class,
        ConversationTurnStepEntity::class,
        EngineBindingEntity::class,
        EngineRunEntity::class,
        EngineItemEntity::class,
        EngineActionEntity::class,
        EngineArtifactEntity::class,
        WorkspaceRootEntity::class,
        TurnTargetEntity::class,
        ArtifactObjectEntity::class,
        ArtifactLinkEntity::class,
        RuntimeOperationEntity::class,
    ],
    version = AppDatabase.CURRENT_SCHEMA_VERSION,
    exportSchema = false
)
abstract class AppDatabase : RoomDatabase() {

    /** 获取聊天DAO */
    abstract fun chatDao(): ChatDao

    /** 获取消息DAO */
    abstract fun messageDao(): MessageDao

    abstract fun messageVariantDao(): MessageVariantDao

    abstract fun chatContentDao(): ChatContentDao

    abstract fun providerExecutionDao(): ProviderExecutionDao

    abstract fun messageProviderStateDao(): MessageProviderStateDao

    abstract fun toolInvocationLedgerDao(): ToolInvocationLedgerDao

    abstract fun conversationAuditDao(): ConversationAuditDao

    abstract fun agentProjectDao(): AgentProjectDao
    abstract fun conversationPlanDao(): ConversationPlanDao
    abstract fun subagentSessionDao(): SubagentSessionDao
    abstract fun conversationTurnStepDao(): ConversationTurnStepDao
    abstract fun engineDao(): EngineDao
    abstract fun runtimeSupportDao(): RuntimeSupportDao

    companion object {
        @Volatile
        private var INSTANCE: AppDatabase? = null

        // 定义从版本1到2的迁移
        private val MIGRATION_1_2 =
            object : Migration(1, 2) {
                override fun migrate(db: SupportSQLiteDatabase) {
                    // 创建chats表
                    db.execSQL(
                        """
                            CREATE TABLE IF NOT EXISTS `chats` (
                                `id` TEXT NOT NULL,
                                `title` TEXT NOT NULL,
                                `createdAt` INTEGER NOT NULL,
                                `updatedAt` INTEGER NOT NULL,
                                `inputTokens` INTEGER NOT NULL DEFAULT 0,
                                `outputTokens` INTEGER NOT NULL DEFAULT 0,
                                PRIMARY KEY(`id`)
                            )
                        """.trimIndent()
                    )

                    // 创建messages表
                    db.execSQL(
                        """
                            CREATE TABLE IF NOT EXISTS `messages` (
                                `messageId` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                                `chatId` TEXT NOT NULL,
                                `sender` TEXT NOT NULL,
                                `content` TEXT NOT NULL,
                                `timestamp` INTEGER NOT NULL,
                                `orderIndex` INTEGER NOT NULL,
                                FOREIGN KEY(`chatId`) REFERENCES `chats`(`id`) ON DELETE CASCADE
                            )
                        """.trimIndent()
                    )

                    // 为messages表创建索引
                    db.execSQL("CREATE INDEX IF NOT EXISTS `index_messages_chatId` ON `messages` (`chatId`)")
                }

            }

        // 定义从版本10到11的迁移
        private val MIGRATION_10_11 =
            object : Migration(10, 11) {
                override fun migrate(db: SupportSQLiteDatabase) {
                    // 向chats表添加workspaceEnv列
                    try {
                        db.execSQL("ALTER TABLE chats ADD COLUMN `workspaceEnv` TEXT")
                    } catch (_: Exception) {

                    }
                }
            }

        // 定义从版本11到12的迁移
        private val MIGRATION_11_12 =
            object : Migration(11, 12) {
                override fun migrate(db: SupportSQLiteDatabase) {
                    // 向chats表添加characterGroupId列（用于绑定群组角色卡）
                    try {
                        db.execSQL("ALTER TABLE chats ADD COLUMN `characterGroupId` TEXT")
                    } catch (_: Exception) {

                    }
                }
            }

        private val MIGRATION_12_13 =
            object : Migration(12, 13) {
                override fun migrate(db: SupportSQLiteDatabase) {
                    try {
                        db.execSQL("ALTER TABLE messages ADD COLUMN `inputTokens` INTEGER NOT NULL DEFAULT 0")
                    } catch (_: Exception) {
                    }
                    try {
                        db.execSQL("ALTER TABLE messages ADD COLUMN `outputTokens` INTEGER NOT NULL DEFAULT 0")
                    } catch (_: Exception) {
                    }
                    try {
                        db.execSQL("ALTER TABLE messages ADD COLUMN `cachedInputTokens` INTEGER NOT NULL DEFAULT 0")
                    } catch (_: Exception) {
                    }
                    try {
                        db.execSQL("ALTER TABLE messages ADD COLUMN `sentAt` INTEGER NOT NULL DEFAULT 0")
                    } catch (_: Exception) {
                    }
                    try {
                        db.execSQL("ALTER TABLE messages ADD COLUMN `outputDurationMs` INTEGER NOT NULL DEFAULT 0")
                    } catch (_: Exception) {
                    }
                    try {
                        db.execSQL("ALTER TABLE messages ADD COLUMN `waitDurationMs` INTEGER NOT NULL DEFAULT 0")
                    } catch (_: Exception) {
                    }
                }
            }

        private val MIGRATION_13_14 =
            object : Migration(13, 14) {
                override fun migrate(db: SupportSQLiteDatabase) {
                    db.execSQL("DROP TABLE IF EXISTS `problem_records`")
                }
            }

        private val MIGRATION_14_15 =
            object : Migration(14, 15) {
                override fun migrate(db: SupportSQLiteDatabase) {
                    db.execSQL(
                        "ALTER TABLE messages ADD COLUMN `selectedVariantIndex` INTEGER NOT NULL DEFAULT 0"
                    )
                    db.execSQL(
                        """
                            CREATE TABLE IF NOT EXISTS `message_variants` (
                                `variantId` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                                `chatId` TEXT NOT NULL,
                                `messageTimestamp` INTEGER NOT NULL,
                                `variantIndex` INTEGER NOT NULL,
                                `content` TEXT NOT NULL,
                                `roleName` TEXT NOT NULL DEFAULT '',
                                `provider` TEXT NOT NULL DEFAULT '',
                                `modelName` TEXT NOT NULL DEFAULT '',
                                `inputTokens` INTEGER NOT NULL DEFAULT 0,
                                `outputTokens` INTEGER NOT NULL DEFAULT 0,
                                `cachedInputTokens` INTEGER NOT NULL DEFAULT 0,
                                `sentAt` INTEGER NOT NULL DEFAULT 0,
                                `outputDurationMs` INTEGER NOT NULL DEFAULT 0,
                                `waitDurationMs` INTEGER NOT NULL DEFAULT 0,
                                FOREIGN KEY(`chatId`) REFERENCES `chats`(`id`) ON DELETE CASCADE
                            )
                        """.trimIndent()
                    )
                    db.execSQL(
                        "CREATE INDEX IF NOT EXISTS `index_message_variants_chatId_messageTimestamp` ON `message_variants` (`chatId`, `messageTimestamp`)"
                    )
                    db.execSQL(
                        "CREATE UNIQUE INDEX IF NOT EXISTS `index_message_variants_chatId_messageTimestamp_variantIndex` ON `message_variants` (`chatId`, `messageTimestamp`, `variantIndex`)"
                    )
                }
            }

        private val MIGRATION_15_16 =
            object : Migration(15, 16) {
                override fun migrate(db: SupportSQLiteDatabase) {
                    db.execSQL(
                        "ALTER TABLE messages ADD COLUMN `displayMode` TEXT NOT NULL DEFAULT 'NORMAL'"
                    )
                }
            }

        private val MIGRATION_16_17 =
            object : Migration(16, 17) {
                override fun migrate(db: SupportSQLiteDatabase) {
                    db.execSQL(
                        "CREATE INDEX IF NOT EXISTS `index_messages_chatId_timestamp` ON `messages` (`chatId`, `timestamp`)"
                    )
                }
            }

        private val MIGRATION_17_18 =
            object : Migration(17, 18) {
                override fun migrate(db: SupportSQLiteDatabase) {
                    db.execSQL(
                        "ALTER TABLE messages ADD COLUMN `isFavorite` INTEGER NOT NULL DEFAULT 0"
                    )
                }
            }

        private val MIGRATION_18_19 =
            object : Migration(18, 19) {
                override fun migrate(db: SupportSQLiteDatabase) {
                    db.execSQL(
                        "ALTER TABLE messages ADD COLUMN `completedAt` INTEGER NOT NULL DEFAULT 0"
                    )
                    db.execSQL(
                        "ALTER TABLE message_variants ADD COLUMN `completedAt` INTEGER NOT NULL DEFAULT 0"
                    )
                }
            }

        private val MIGRATION_19_20 =
            object : Migration(19, 20) {
                override fun migrate(db: SupportSQLiteDatabase) {
                    db.execSQL("ALTER TABLE chats ADD COLUMN `pinned` INTEGER NOT NULL DEFAULT 0")
                }
            }

        internal val MIGRATION_20_21 =
            object : Migration(20, 21) {
                override fun migrate(db: SupportSQLiteDatabase) {
                    db.execSQL(
                        """
                            CREATE TABLE IF NOT EXISTS `provider_executions` (
                                `localExecutionId` TEXT NOT NULL,
                                `chatId` TEXT NOT NULL,
                                `messageTimestamp` INTEGER NOT NULL,
                                `variantIndex` INTEGER NOT NULL,
                                `hopOrdinal` INTEGER NOT NULL,
                                `provider` TEXT NOT NULL,
                                `modelName` TEXT NOT NULL,
                                `transportKind` TEXT NOT NULL,
                                `requestFingerprint` TEXT NOT NULL,
                                `status` TEXT NOT NULL,
                                `remoteResponseId` TEXT,
                                `lastAppliedSequence` INTEGER NOT NULL,
                                `terminalEventType` TEXT,
                                `resumeCount` INTEGER NOT NULL,
                                `lastErrorCode` TEXT,
                                `lastErrorMessage` TEXT,
                                `createdAt` INTEGER NOT NULL,
                                `updatedAt` INTEGER NOT NULL,
                                `completedAt` INTEGER,
                                PRIMARY KEY(`localExecutionId`),
                                FOREIGN KEY(`chatId`) REFERENCES `chats`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
                            )
                        """.trimIndent()
                    )
                    db.execSQL(
                        "CREATE INDEX IF NOT EXISTS `index_provider_executions_chatId` ON `provider_executions` (`chatId`)"
                    )
                    db.execSQL(
                        "CREATE INDEX IF NOT EXISTS `index_provider_executions_chatId_messageTimestamp_variantIndex` ON `provider_executions` (`chatId`, `messageTimestamp`, `variantIndex`)"
                    )
                    db.execSQL(
                        "CREATE UNIQUE INDEX IF NOT EXISTS `index_provider_executions_provider_remoteResponseId` ON `provider_executions` (`provider`, `remoteResponseId`)"
                    )
                    db.execSQL(
                        "CREATE INDEX IF NOT EXISTS `index_provider_executions_status_updatedAt` ON `provider_executions` (`status`, `updatedAt`)"
                    )

                    db.execSQL(
                        """
                            CREATE TABLE IF NOT EXISTS `provider_execution_events` (
                                `eventId` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                                `localExecutionId` TEXT NOT NULL,
                                `remoteResponseId` TEXT NOT NULL,
                                `sequenceNumber` INTEGER NOT NULL,
                                `eventType` TEXT NOT NULL,
                                `payloadJson` TEXT NOT NULL,
                                `payloadSha256` TEXT NOT NULL,
                                `receivedAt` INTEGER NOT NULL,
                                FOREIGN KEY(`localExecutionId`) REFERENCES `provider_executions`(`localExecutionId`) ON UPDATE NO ACTION ON DELETE CASCADE
                            )
                        """.trimIndent()
                    )
                    db.execSQL(
                        "CREATE INDEX IF NOT EXISTS `index_provider_execution_events_localExecutionId` ON `provider_execution_events` (`localExecutionId`)"
                    )
                    db.execSQL(
                        "CREATE UNIQUE INDEX IF NOT EXISTS `index_provider_execution_events_localExecutionId_sequenceNumber` ON `provider_execution_events` (`localExecutionId`, `sequenceNumber`)"
                    )
                    db.execSQL(
                        "CREATE UNIQUE INDEX IF NOT EXISTS `index_provider_execution_events_remoteResponseId_sequenceNumber` ON `provider_execution_events` (`remoteResponseId`, `sequenceNumber`)"
                    )

                    db.execSQL(
                        """
                            CREATE TABLE IF NOT EXISTS `message_provider_states` (
                                `chatId` TEXT NOT NULL,
                                `messageTimestamp` INTEGER NOT NULL,
                                `variantIndex` INTEGER NOT NULL,
                                `latestExecutionId` TEXT NOT NULL,
                                `provider` TEXT NOT NULL,
                                `modelName` TEXT NOT NULL,
                                `remoteResponseId` TEXT,
                                `status` TEXT NOT NULL,
                                `lastAppliedSequence` INTEGER NOT NULL,
                                `terminalEventType` TEXT,
                                `outputItemsJson` TEXT NOT NULL,
                                `functionCallOutputsJson` TEXT NOT NULL,
                                `usageJson` TEXT,
                                `createdAt` INTEGER NOT NULL,
                                `updatedAt` INTEGER NOT NULL,
                                PRIMARY KEY(`chatId`, `messageTimestamp`, `variantIndex`),
                                FOREIGN KEY(`chatId`) REFERENCES `chats`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE,
                                FOREIGN KEY(`latestExecutionId`) REFERENCES `provider_executions`(`localExecutionId`) ON UPDATE NO ACTION ON DELETE CASCADE
                            )
                        """.trimIndent()
                    )
                    db.execSQL(
                        "CREATE INDEX IF NOT EXISTS `index_message_provider_states_chatId` ON `message_provider_states` (`chatId`)"
                    )
                    db.execSQL(
                        "CREATE UNIQUE INDEX IF NOT EXISTS `index_message_provider_states_latestExecutionId` ON `message_provider_states` (`latestExecutionId`)"
                    )
                    db.execSQL(
                        "CREATE INDEX IF NOT EXISTS `index_message_provider_states_provider_remoteResponseId` ON `message_provider_states` (`provider`, `remoteResponseId`)"
                    )

                    db.execSQL(
                        """
                            CREATE TABLE IF NOT EXISTS `tool_invocation_ledger` (
                                `provider` TEXT NOT NULL,
                                `remoteResponseId` TEXT NOT NULL,
                                `callId` TEXT NOT NULL,
                                `localExecutionId` TEXT NOT NULL,
                                `toolName` TEXT NOT NULL,
                                `argumentsJson` TEXT NOT NULL,
                                `argumentsSha256` TEXT NOT NULL,
                                `status` TEXT NOT NULL,
                                `resultJson` TEXT,
                                `errorMessage` TEXT,
                                `createdAt` INTEGER NOT NULL,
                                `updatedAt` INTEGER NOT NULL,
                                `startedAt` INTEGER,
                                `completedAt` INTEGER,
                                PRIMARY KEY(`provider`, `remoteResponseId`, `callId`),
                                FOREIGN KEY(`localExecutionId`) REFERENCES `provider_executions`(`localExecutionId`) ON UPDATE NO ACTION ON DELETE CASCADE
                            )
                        """.trimIndent()
                    )
                    db.execSQL(
                        "CREATE INDEX IF NOT EXISTS `index_tool_invocation_ledger_localExecutionId` ON `tool_invocation_ledger` (`localExecutionId`)"
                    )
                    db.execSQL(
                        "CREATE INDEX IF NOT EXISTS `index_tool_invocation_ledger_status_updatedAt` ON `tool_invocation_ledger` (`status`, `updatedAt`)"
                    )
                }
            }

        internal val MIGRATION_21_22 =
            object : Migration(21, 22) {
                override fun migrate(db: SupportSQLiteDatabase) {
                    db.execSQL(
                        """
                            CREATE TABLE IF NOT EXISTS `conversation_audits` (
                                `chatId` TEXT NOT NULL,
                                `schemaVersion` INTEGER NOT NULL,
                                `completenessStatus` TEXT NOT NULL,
                                `eventCount` INTEGER NOT NULL,
                                `lastSequenceNumber` INTEGER NOT NULL,
                                `chainHeadSha256` TEXT NOT NULL,
                                `latestSealSequenceNumber` INTEGER NOT NULL,
                                `createdAt` INTEGER NOT NULL,
                                `updatedAt` INTEGER NOT NULL,
                                `lastFailureCode` TEXT,
                                `legacyReconstructionLevel` TEXT,
                                PRIMARY KEY(`chatId`),
                                FOREIGN KEY(`chatId`) REFERENCES `chats`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
                            )
                        """.trimIndent()
                    )
                    db.execSQL(
                        "CREATE INDEX IF NOT EXISTS `index_conversation_audits_completenessStatus` ON `conversation_audits` (`completenessStatus`)"
                    )
                    db.execSQL(
                        "CREATE INDEX IF NOT EXISTS `index_conversation_audits_updatedAt` ON `conversation_audits` (`updatedAt`)"
                    )

                    db.execSQL(
                        """
                            CREATE TABLE IF NOT EXISTS `conversation_audit_events` (
                                `eventId` TEXT NOT NULL,
                                `chatId` TEXT NOT NULL,
                                `sequenceNumber` INTEGER NOT NULL,
                                `occurredAt` INTEGER NOT NULL,
                                `recordedAt` INTEGER NOT NULL,
                                `category` TEXT NOT NULL,
                                `eventType` TEXT NOT NULL,
                                `actor` TEXT NOT NULL,
                                `summary` TEXT NOT NULL,
                                `messageTimestamp` INTEGER,
                                `variantIndex` INTEGER,
                                `localExecutionId` TEXT,
                                `providerCallId` TEXT,
                                `parentEventId` TEXT,
                                `sourceChatId` TEXT,
                                `sourceEventId` TEXT,
                                `previousEventSha256` TEXT NOT NULL,
                                `eventSha256` TEXT NOT NULL,
                                `visibility` TEXT NOT NULL,
                                `terminalState` TEXT,
                                PRIMARY KEY(`eventId`),
                                FOREIGN KEY(`chatId`) REFERENCES `chats`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
                            )
                        """.trimIndent()
                    )
                    db.execSQL(
                        "CREATE UNIQUE INDEX IF NOT EXISTS `index_conversation_audit_events_chatId_sequenceNumber` ON `conversation_audit_events` (`chatId`, `sequenceNumber`)"
                    )
                    db.execSQL(
                        "CREATE INDEX IF NOT EXISTS `index_conversation_audit_events_chatId_category_sequenceNumber` ON `conversation_audit_events` (`chatId`, `category`, `sequenceNumber`)"
                    )
                    db.execSQL(
                        "CREATE INDEX IF NOT EXISTS `index_conversation_audit_events_chatId_messageTimestamp_variantIndex` ON `conversation_audit_events` (`chatId`, `messageTimestamp`, `variantIndex`)"
                    )
                    db.execSQL(
                        "CREATE INDEX IF NOT EXISTS `index_conversation_audit_events_localExecutionId` ON `conversation_audit_events` (`localExecutionId`)"
                    )
                    db.execSQL(
                        "CREATE INDEX IF NOT EXISTS `index_conversation_audit_events_providerCallId` ON `conversation_audit_events` (`providerCallId`)"
                    )
                    db.execSQL(
                        "CREATE INDEX IF NOT EXISTS `index_conversation_audit_events_parentEventId` ON `conversation_audit_events` (`parentEventId`)"
                    )
                    db.execSQL(
                        "CREATE INDEX IF NOT EXISTS `index_conversation_audit_events_sourceChatId_sourceEventId` ON `conversation_audit_events` (`sourceChatId`, `sourceEventId`)"
                    )

                    db.execSQL(
                        """
                            CREATE TABLE IF NOT EXISTS `conversation_audit_payloads` (
                                `payloadSha256` TEXT NOT NULL,
                                `relativePath` TEXT NOT NULL,
                                `plainByteCount` INTEGER NOT NULL,
                                `storedByteCount` INTEGER NOT NULL,
                                `mediaType` TEXT NOT NULL,
                                `encoding` TEXT NOT NULL,
                                `compression` TEXT NOT NULL,
                                `encryptionAlgorithm` TEXT NOT NULL,
                                `keyAlias` TEXT NOT NULL,
                                `nonceBase64` TEXT NOT NULL,
                                `createdAt` INTEGER NOT NULL,
                                PRIMARY KEY(`payloadSha256`)
                            )
                        """.trimIndent()
                    )

                    db.execSQL(
                        """
                            CREATE TABLE IF NOT EXISTS `conversation_audit_event_payloads` (
                                `eventId` TEXT NOT NULL,
                                `payloadSha256` TEXT NOT NULL,
                                `label` TEXT NOT NULL,
                                `ordinal` INTEGER NOT NULL,
                                `role` TEXT NOT NULL,
                                PRIMARY KEY(`eventId`, `label`, `ordinal`),
                                FOREIGN KEY(`eventId`) REFERENCES `conversation_audit_events`(`eventId`) ON UPDATE NO ACTION ON DELETE CASCADE,
                                FOREIGN KEY(`payloadSha256`) REFERENCES `conversation_audit_payloads`(`payloadSha256`) ON UPDATE NO ACTION ON DELETE RESTRICT
                            )
                        """.trimIndent()
                    )
                    db.execSQL(
                        "CREATE INDEX IF NOT EXISTS `index_conversation_audit_event_payloads_eventId` ON `conversation_audit_event_payloads` (`eventId`)"
                    )
                    db.execSQL(
                        "CREATE INDEX IF NOT EXISTS `index_conversation_audit_event_payloads_payloadSha256` ON `conversation_audit_event_payloads` (`payloadSha256`)"
                    )

                    db.execSQL(
                        """
                            CREATE TABLE IF NOT EXISTS `conversation_message_revisions` (
                                `revisionId` TEXT NOT NULL,
                                `chatId` TEXT NOT NULL,
                                `messageTimestamp` INTEGER NOT NULL,
                                `variantIndex` INTEGER NOT NULL,
                                `revisionNumber` INTEGER NOT NULL,
                                `sender` TEXT NOT NULL,
                                `contentPayloadSha256` TEXT NOT NULL,
                                `previousRevisionId` TEXT,
                                `auditEventId` TEXT NOT NULL,
                                `source` TEXT NOT NULL,
                                `createdAt` INTEGER NOT NULL,
                                PRIMARY KEY(`revisionId`),
                                FOREIGN KEY(`chatId`) REFERENCES `chats`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE,
                                FOREIGN KEY(`auditEventId`) REFERENCES `conversation_audit_events`(`eventId`) ON UPDATE NO ACTION ON DELETE CASCADE,
                                FOREIGN KEY(`contentPayloadSha256`) REFERENCES `conversation_audit_payloads`(`payloadSha256`) ON UPDATE NO ACTION ON DELETE RESTRICT
                            )
                        """.trimIndent()
                    )
                    db.execSQL(
                        "CREATE UNIQUE INDEX IF NOT EXISTS `index_conversation_message_revisions_chatId_messageTimestamp_variantIndex_revisionNumber` ON `conversation_message_revisions` (`chatId`, `messageTimestamp`, `variantIndex`, `revisionNumber`)"
                    )
                    db.execSQL(
                        "CREATE INDEX IF NOT EXISTS `index_conversation_message_revisions_auditEventId` ON `conversation_message_revisions` (`auditEventId`)"
                    )
                    db.execSQL(
                        "CREATE INDEX IF NOT EXISTS `index_conversation_message_revisions_contentPayloadSha256` ON `conversation_message_revisions` (`contentPayloadSha256`)"
                    )

                    db.execSQL(
                        """
                            CREATE TABLE IF NOT EXISTS `conversation_message_projections` (
                                `chatId` TEXT NOT NULL,
                                `messageTimestamp` INTEGER NOT NULL,
                                `variantIndex` INTEGER NOT NULL,
                                `currentRevisionId` TEXT NOT NULL,
                                `estimatedTokenCount` INTEGER NOT NULL,
                                `updatedAt` INTEGER NOT NULL,
                                PRIMARY KEY(`chatId`, `messageTimestamp`, `variantIndex`),
                                FOREIGN KEY(`chatId`) REFERENCES `chats`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE,
                                FOREIGN KEY(`currentRevisionId`) REFERENCES `conversation_message_revisions`(`revisionId`) ON UPDATE NO ACTION ON DELETE CASCADE
                            )
                        """.trimIndent()
                    )
                    db.execSQL(
                        "CREATE UNIQUE INDEX IF NOT EXISTS `index_conversation_message_projections_currentRevisionId` ON `conversation_message_projections` (`currentRevisionId`)"
                    )

                    db.execSQL(
                        """
                            CREATE TABLE IF NOT EXISTS `conversation_audit_seals` (
                                `sealId` TEXT NOT NULL,
                                `chatId` TEXT NOT NULL,
                                `sequenceNumber` INTEGER NOT NULL,
                                `rootSha256` TEXT NOT NULL,
                                `signatureAlgorithm` TEXT NOT NULL,
                                `signatureBase64` TEXT NOT NULL,
                                `publicKeyBase64` TEXT NOT NULL,
                                `reason` TEXT NOT NULL,
                                `createdAt` INTEGER NOT NULL,
                                PRIMARY KEY(`sealId`),
                                FOREIGN KEY(`chatId`) REFERENCES `chats`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
                            )
                        """.trimIndent()
                    )
                    db.execSQL(
                        "CREATE UNIQUE INDEX IF NOT EXISTS `index_conversation_audit_seals_chatId_sequenceNumber` ON `conversation_audit_seals` (`chatId`, `sequenceNumber`)"
                    )

                    db.execSQL(
                        """
                            INSERT INTO conversation_audits (
                                chatId,
                                schemaVersion,
                                completenessStatus,
                                eventCount,
                                lastSequenceNumber,
                                chainHeadSha256,
                                latestSealSequenceNumber,
                                createdAt,
                                updatedAt,
                                lastFailureCode,
                                legacyReconstructionLevel
                            )
                            SELECT
                                chats.id,
                                1,
                                CASE
                                    WHEN EXISTS (
                                        SELECT 1
                                        FROM provider_executions
                                        WHERE provider_executions.chatId = chats.id
                                    ) THEN 'PARTIAL'
                                    ELSE 'BASIC'
                                END,
                                0,
                                0,
                                '',
                                0,
                                chats.createdAt,
                                chats.updatedAt,
                                NULL,
                                CASE
                                    WHEN EXISTS (
                                        SELECT 1
                                        FROM provider_executions
                                        WHERE provider_executions.chatId = chats.id
                                    ) THEN 'PARTIAL'
                                    ELSE 'BASIC'
                                END
                            FROM chats
                        """.trimIndent()
                    )
                }
            }

        internal val MIGRATION_22_23 =
            object : Migration(22, 23) {
                override fun migrate(db: SupportSQLiteDatabase) {
                    val columns =
                        listOf(
                            "providerRequestCount",
                            "providerUsageRequestCount",
                            "providerCacheMetricRequestCount",
                            "providerTotalInputTokens",
                            "providerUncachedInputTokens",
                            "providerCacheReadTokens",
                            "providerCacheWriteTokens",
                            "providerOutputTokens",
                            "providerReasoningTokens",
                        )
                    listOf("chats", "messages", "message_variants").forEach { table ->
                        columns.forEach { column ->
                            db.execSQL(
                                "ALTER TABLE `$table` ADD COLUMN `$column` " +
                                    "INTEGER NOT NULL DEFAULT 0"
                            )
                        }
                    }
                }
            }

        internal val MIGRATION_23_24 =
            object : Migration(23, 24) {
                override fun migrate(db: SupportSQLiteDatabase) {
                    listOf("chats", "messages", "message_variants").forEach { table ->
                        db.execSQL(
                            "ALTER TABLE `$table` ADD COLUMN " +
                                "`providerCacheMetricPromptTokens` INTEGER NOT NULL DEFAULT 0"
                        )
                        // 版本 23 只保存了缓存指标请求数，没有保存对应的 prompt 分母。
                        // 若继续保留旧计数，历史记录会被误解为 provider 已报告 0 命中。
                        db.execSQL(
                            "UPDATE `$table` SET `providerCacheMetricRequestCount` = 0"
                        )
                    }
                }
            }

        internal val MIGRATION_24_25 =
            object : Migration(24, 25) {
                override fun migrate(db: SupportSQLiteDatabase) {
                    // 旧零值无法证明字段曾被报告，保留未知覆盖，不反推历史事实。
                    listOf("chats", "messages", "message_variants").forEach { table ->
                        listOf("providerReasoningMetricRequestCount", "providerCacheWriteMetricRequestCount").forEach { column ->
                            db.execSQL("ALTER TABLE `$table` ADD COLUMN `$column` INTEGER NOT NULL DEFAULT 0")
                        }
                    }
                }
            }

        internal val MIGRATION_25_26 =
            object : Migration(25, 26) {
                override fun migrate(db: SupportSQLiteDatabase) {
                    // 原行/结果/身份不变。旧 RUNNING 没有可证明的 owner 回执，保留未知而不重跑。
                    listOf("operationId", "resourceIdentity", "authorizationGeneration").forEach { column ->
                        db.execSQL("ALTER TABLE `tool_invocation_ledger` ADD COLUMN `$column` TEXT NOT NULL DEFAULT ''")
                    }
                    db.execSQL("ALTER TABLE `tool_invocation_ledger` ADD COLUMN `executionAttempt` INTEGER NOT NULL DEFAULT 0")
                    db.execSQL("UPDATE `tool_invocation_ledger` SET `status` = 'UNKNOWN', `errorMessage` = 'TOOL_OWNER_RESTARTED', `executionAttempt` = 1 WHERE `status` = 'RUNNING'")
                }
            }

        internal val MIGRATION_30_31 = object : Migration(30, 31) {
            override fun migrate(db: SupportSQLiteDatabase) {
                // 清理旧的审批流任务表与资料引用表，切换为项目多路径 + 对话目标/AI规划任务模型。
                db.execSQL("DROP TABLE IF EXISTS `agent_project_materials`")
                db.execSQL("DROP TABLE IF EXISTS `agent_tasks`")

                // 1. 重建 agent_projects（去掉 archived / revision / workspaceSource，新增 createdAt / description）
                db.execSQL(
                    """CREATE TABLE `agent_projects_v31` (
                        `projectId` TEXT NOT NULL,
                        `title` TEXT NOT NULL,
                        `description` TEXT NOT NULL,
                        `createdAt` INTEGER NOT NULL,
                        `updatedAt` INTEGER NOT NULL,
                        PRIMARY KEY(`projectId`)
                    )"""
                )
                db.execSQL(
                    """INSERT INTO `agent_projects_v31` (`projectId`, `title`, `description`, `createdAt`, `updatedAt`)
                       SELECT `projectId`, `title`, `instructions`, `updatedAt`, `updatedAt` FROM `agent_projects`"""
                )

                // 2. 重建 agent_project_chats（projectId 外键升级为 ON DELETE CASCADE，支持安全删除项目）
                db.execSQL(
                    """CREATE TABLE `agent_project_chats_v31` (
                        `chatId` TEXT NOT NULL,
                        `projectId` TEXT NOT NULL,
                        PRIMARY KEY(`chatId`),
                        FOREIGN KEY(`projectId`) REFERENCES `agent_projects`(`projectId`) ON UPDATE NO ACTION ON DELETE CASCADE,
                        FOREIGN KEY(`chatId`) REFERENCES `chats`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
                    )"""
                )
                db.execSQL(
                    """INSERT INTO `agent_project_chats_v31` (`chatId`, `projectId`)
                       SELECT l.`chatId`, l.`projectId`
                       FROM `agent_project_chats` l
                       JOIN `agent_projects_v31` p ON p.`projectId` = l.`projectId`
                       JOIN `chats` c ON c.`id` = l.`chatId`"""
                )

                // 先收集旧项目关联对话里已有的有效工作区路径，稍后回填到 agent_project_folders
                val backfilledFolders = mutableListOf<Triple<String, String, Long>>()
                db.query(
                    """SELECT l.`projectId`, c.`workspace`, p.`updatedAt`
                       FROM `agent_project_chats_v31` l
                       JOIN `chats` c ON c.`id` = l.`chatId`
                       JOIN `agent_projects_v31` p ON p.`projectId` = l.`projectId`
                       WHERE c.`workspace` IS NOT NULL AND c.`workspace` <> ''
                       ORDER BY l.`projectId` ASC, c.`updatedAt` DESC"""
                ).use { cursor ->
                    val seen = hashSetOf<Pair<String, String>>()
                    while (cursor.moveToNext()) {
                        val projectId = cursor.getString(0)
                        val normalized = com.kiyori.data.agent.normalizeProjectFolderPath(cursor.getString(1))
                        val ts = cursor.getLong(2)
                        if (normalized != null && seen.add(projectId to normalized)) {
                            backfilledFolders.add(Triple(projectId, normalized, ts))
                        }
                    }
                }

                db.execSQL("DROP TABLE `agent_project_chats`")
                db.execSQL("DROP TABLE `agent_projects`")
                db.execSQL("ALTER TABLE `agent_projects_v31` RENAME TO `agent_projects`")
                db.execSQL("ALTER TABLE `agent_project_chats_v31` RENAME TO `agent_project_chats`")
                db.execSQL("CREATE INDEX `index_agent_projects_updatedAt_projectId` ON `agent_projects` (`updatedAt` DESC, `projectId` ASC)")
                db.execSQL("CREATE INDEX `index_agent_project_chats_projectId` ON `agent_project_chats` (`projectId`)")

                // 3. 新建 agent_project_folders（项目绑定 1..N 个文件夹绝对路径）
                db.execSQL(
                    """CREATE TABLE `agent_project_folders` (
                        `projectId` TEXT NOT NULL,
                        `path` TEXT NOT NULL,
                        `sortOrder` INTEGER NOT NULL,
                        `createdAt` INTEGER NOT NULL,
                        PRIMARY KEY(`projectId`, `path`),
                        FOREIGN KEY(`projectId`) REFERENCES `agent_projects`(`projectId`) ON UPDATE NO ACTION ON DELETE CASCADE
                    )"""
                )
                db.execSQL("CREATE INDEX `index_agent_project_folders_projectId_sortOrder` ON `agent_project_folders` (`projectId`, `sortOrder`)")
                val orderByProject = hashMapOf<String, Int>()
                for ((projectId, path, ts) in backfilledFolders) {
                    val sortOrder = orderByProject.getOrDefault(projectId, 0)
                    orderByProject[projectId] = sortOrder + 1
                    db.execSQL(
                        "INSERT OR IGNORE INTO `agent_project_folders` (`projectId`, `path`, `sortOrder`, `createdAt`) VALUES (?, ?, ?, ?)",
                        arrayOf<Any>(projectId, path, sortOrder, ts),
                    )
                }

                // 4. 新建 chat_goals（每个对话至多 1 个 Goal）
                db.execSQL(
                    """CREATE TABLE `chat_goals` (
                        `chatId` TEXT NOT NULL,
                        `title` TEXT NOT NULL,
                        `details` TEXT NOT NULL,
                        `status` TEXT NOT NULL,
                        `updatedBy` TEXT NOT NULL,
                        `createdAt` INTEGER NOT NULL,
                        `updatedAt` INTEGER NOT NULL,
                        PRIMARY KEY(`chatId`),
                        FOREIGN KEY(`chatId`) REFERENCES `chats`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
                    )"""
                )

                // 5. 新建 chat_tasks（每个对话 0..N 个由 AI 规划的任务）
                db.execSQL(
                    """CREATE TABLE `chat_tasks` (
                        `taskId` TEXT NOT NULL,
                        `chatId` TEXT NOT NULL,
                        `title` TEXT NOT NULL,
                        `note` TEXT NOT NULL,
                        `status` TEXT NOT NULL,
                        `sortOrder` INTEGER NOT NULL,
                        `createdBy` TEXT NOT NULL,
                        `createdAt` INTEGER NOT NULL,
                        `updatedAt` INTEGER NOT NULL,
                        PRIMARY KEY(`taskId`),
                        FOREIGN KEY(`chatId`) REFERENCES `chats`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
                    )"""
                )
                db.execSQL("CREATE INDEX `index_chat_tasks_chatId_sortOrder` ON `chat_tasks` (`chatId`, `sortOrder`)")
                db.execSQL("CREATE INDEX `index_chat_tasks_chatId_status` ON `chat_tasks` (`chatId`, `status`)")
            }
        }

        internal val MIGRATION_31_32 = object : Migration(31, 32) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `chats` ADD COLUMN `archived` INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE `chats` ADD COLUMN `archivedAt` INTEGER DEFAULT NULL")
                db.execSQL("ALTER TABLE `chats` ADD COLUMN `planModeEnabled` INTEGER NOT NULL DEFAULT 0")
            }
        }

        internal val MIGRATION_32_33 = object : Migration(32, 33) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `chats` ADD COLUMN `subagentModeEnabled` INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE `chats` ADD COLUMN `isSubagent` INTEGER NOT NULL DEFAULT 0")
                db.execSQL(
                    """CREATE TABLE IF NOT EXISTS `subagent_sessions` (
                        `childChatId` TEXT NOT NULL,
                        `parentChatId` TEXT NOT NULL,
                        `rootChatId` TEXT NOT NULL,
                        `depth` INTEGER NOT NULL,
                        `mode` TEXT NOT NULL,
                        `spawnType` TEXT NOT NULL,
                        `taskLabel` TEXT NOT NULL,
                        `agentName` TEXT,
                        `status` TEXT NOT NULL,
                        `readOnlyTools` INTEGER NOT NULL DEFAULT 0,
                        `assignedModelConfigId` TEXT,
                        `assignedModelIndex` INTEGER,
                        `assignedModelLabel` TEXT,
                        `forkFromMessageTimestamp` INTEGER,
                        `settledDurationMs` INTEGER NOT NULL DEFAULT 0,
                        `activeTurnStartedAt` INTEGER,
                        `lastTurnSummary` TEXT,
                        `lastError` TEXT,
                        `pendingApprovalTool` TEXT,
                        `createdAt` INTEGER NOT NULL,
                        `updatedAt` INTEGER NOT NULL,
                        `teamId` TEXT,
                        `teamRole` TEXT,
                        PRIMARY KEY(`childChatId`),
                        FOREIGN KEY(`childChatId`) REFERENCES `chats`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
                    )"""
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_subagent_sessions_parentChatId` ON `subagent_sessions` (`parentChatId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_subagent_sessions_rootChatId` ON `subagent_sessions` (`rootChatId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_subagent_sessions_rootChatId_createdAt` ON `subagent_sessions` (`rootChatId`, `createdAt`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_subagent_sessions_status` ON `subagent_sessions` (`status`)")
            }
        }

        internal val MIGRATION_33_34 = object : Migration(33, 34) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "ALTER TABLE `subagent_sessions` ADD COLUMN `permissionProfile` TEXT NOT NULL DEFAULT 'workspace_write'"
                )
                db.execSQL(
                    "ALTER TABLE `subagent_sessions` ADD COLUMN `approvalMode` TEXT NOT NULL DEFAULT 'inherit'"
                )
                db.execSQL(
                    "ALTER TABLE `subagent_sessions` ADD COLUMN `allowedToolsJson` TEXT"
                )
                db.execSQL(
                    "ALTER TABLE `subagent_sessions` ADD COLUMN `deniedToolsJson` TEXT"
                )
                db.execSQL(
                    "UPDATE `subagent_sessions` SET `permissionProfile` = 'read_only' WHERE `readOnlyTools` = 1"
                )
                db.execSQL(
                    """CREATE TABLE IF NOT EXISTS `conversation_turn_steps` (
                        `stepId` TEXT NOT NULL,
                        `chatId` TEXT NOT NULL,
                        `turnIndex` INTEGER NOT NULL,
                        `stepIndex` INTEGER NOT NULL,
                        `triggerMessageTimestamp` INTEGER NOT NULL,
                        `triggerPreview` TEXT,
                        `stepType` TEXT NOT NULL,
                        `startedAt` INTEGER NOT NULL,
                        `completedAt` INTEGER NOT NULL,
                        `contextTokens` INTEGER NOT NULL DEFAULT 0,
                        `outputTokens` INTEGER NOT NULL DEFAULT 0,
                        `cachedInputTokens` INTEGER NOT NULL DEFAULT 0,
                        `reasoningTokens` INTEGER NOT NULL DEFAULT 0,
                        `firstTokenLatencyMs` INTEGER,
                        `modelDurationMs` INTEGER NOT NULL DEFAULT 0,
                        `toolDurationMs` INTEGER NOT NULL DEFAULT 0,
                        `totalDurationMs` INTEGER NOT NULL DEFAULT 0,
                        `outputSpeedTokPerSec` REAL,
                        `toolCount` INTEGER NOT NULL DEFAULT 0,
                        `failedToolCount` INTEGER NOT NULL DEFAULT 0,
                        `toolsSummaryJson` TEXT,
                        `answerPreview` TEXT,
                        `providerModel` TEXT,
                        `errorMessage` TEXT,
                        PRIMARY KEY(`stepId`),
                        FOREIGN KEY(`chatId`) REFERENCES `chats`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
                    )"""
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_conversation_turn_steps_chatId_triggerMessageTimestamp_stepIndex` ON `conversation_turn_steps` (`chatId`, `triggerMessageTimestamp`, `stepIndex`)"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_conversation_turn_steps_chatId_startedAt` ON `conversation_turn_steps` (`chatId`, `startedAt`)"
                )
            }
        }

        internal val MIGRATION_34_35 = object : Migration(34, 35) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """CREATE TABLE IF NOT EXISTS `engine_bindings` (
                        `chatId` TEXT NOT NULL,
                        `bindingId` TEXT NOT NULL,
                        `engineId` TEXT NOT NULL,
                        `fundingKind` TEXT NOT NULL,
                        `modelLabel` TEXT NOT NULL,
                        `revision` INTEGER NOT NULL,
                        `parentChatId` TEXT,
                        `updatedAt` INTEGER NOT NULL,
                        PRIMARY KEY(`chatId`),
                        FOREIGN KEY(`chatId`) REFERENCES `chats`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
                    )"""
                )
                db.execSQL(
                    "CREATE UNIQUE INDEX IF NOT EXISTS `index_engine_bindings_bindingId` ON `engine_bindings` (`bindingId`)"
                )
                db.execSQL(
                    """CREATE TABLE IF NOT EXISTS `engine_runs` (
                        `runId` TEXT NOT NULL,
                        `bindingId` TEXT NOT NULL,
                        `bindingRevision` INTEGER NOT NULL,
                        `messageTimestamp` INTEGER,
                        `variantIndex` INTEGER NOT NULL,
                        `phase` TEXT NOT NULL,
                        `nextOrdinal` INTEGER NOT NULL DEFAULT 0,
                        `terminalCode` TEXT,
                        `createdAt` INTEGER NOT NULL,
                        `updatedAt` INTEGER NOT NULL,
                        PRIMARY KEY(`runId`),
                        FOREIGN KEY(`bindingId`) REFERENCES `engine_bindings`(`bindingId`) ON UPDATE NO ACTION ON DELETE CASCADE
                    )"""
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_engine_runs_bindingId_phase` ON `engine_runs` (`bindingId`, `phase`)"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_engine_runs_phase_updatedAt` ON `engine_runs` (`phase`, `updatedAt`)"
                )
                db.execSQL(
                    """CREATE TABLE IF NOT EXISTS `engine_items` (
                        `runId` TEXT NOT NULL,
                        `itemKey` TEXT NOT NULL,
                        `ordinal` INTEGER NOT NULL,
                        `kind` TEXT NOT NULL,
                        `state` TEXT NOT NULL,
                        `safeSummary` TEXT NOT NULL,
                        `updatedAt` INTEGER NOT NULL,
                        PRIMARY KEY(`runId`, `itemKey`),
                        FOREIGN KEY(`runId`) REFERENCES `engine_runs`(`runId`) ON UPDATE NO ACTION ON DELETE CASCADE
                    )"""
                )
                db.execSQL(
                    "CREATE UNIQUE INDEX IF NOT EXISTS `index_engine_items_runId_ordinal` ON `engine_items` (`runId`, `ordinal`)"
                )
                db.execSQL(
                    """CREATE TABLE IF NOT EXISTS `engine_actions` (
                        `actionKey` TEXT NOT NULL,
                        `runId` TEXT NOT NULL,
                        `kind` TEXT NOT NULL,
                        `payloadDigest` TEXT NOT NULL,
                        `state` TEXT NOT NULL,
                        `attempt` INTEGER NOT NULL DEFAULT 0,
                        `resultCode` TEXT,
                        `updatedAt` INTEGER NOT NULL,
                        PRIMARY KEY(`actionKey`),
                        FOREIGN KEY(`runId`) REFERENCES `engine_runs`(`runId`) ON UPDATE NO ACTION ON DELETE CASCADE
                    )"""
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_engine_actions_runId_state` ON `engine_actions` (`runId`, `state`)"
                )
            }
        }

        internal val MIGRATION_35_36 = object : Migration(35, 36) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `engine_runs` ADD COLUMN `localCommitId` TEXT")
                db.execSQL("ALTER TABLE `engine_runs` ADD COLUMN `projectionRevision` INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE `engine_runs` ADD COLUMN `deliveryState` TEXT NOT NULL DEFAULT 'LEGACY_UNKNOWN'")
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_engine_runs_deliveryState_updatedAt` ON `engine_runs` (`deliveryState`, `updatedAt`)"
                )
                db.execSQL(
                    """CREATE TABLE IF NOT EXISTS `engine_artifacts` (
                        `opaqueArtifactId` TEXT NOT NULL,
                        `runId` TEXT NOT NULL,
                        `chatId` TEXT NOT NULL,
                        `messageTimestamp` INTEGER,
                        `variantIndex` INTEGER NOT NULL DEFAULT 0,
                        `actionKey` TEXT NOT NULL,
                        `ordinal` INTEGER NOT NULL DEFAULT 0,
                        `actionType` TEXT NOT NULL,
                        `verifyState` TEXT NOT NULL,
                        `fileName` TEXT NOT NULL,
                        `sizeBytes` INTEGER NOT NULL DEFAULT 0,
                        `payloadRef` TEXT NOT NULL,
                        `createdAt` INTEGER NOT NULL,
                        `updatedAt` INTEGER NOT NULL,
                        PRIMARY KEY(`opaqueArtifactId`),
                        FOREIGN KEY(`runId`) REFERENCES `engine_runs`(`runId`) ON UPDATE NO ACTION ON DELETE CASCADE
                    )"""
                )
                db.execSQL(
                    "CREATE UNIQUE INDEX IF NOT EXISTS `index_engine_artifacts_run_action_ord` ON `engine_artifacts` (`runId`, `actionKey`, `ordinal`)"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_engine_artifacts_chat_msg_var` ON `engine_artifacts` (`chatId`, `messageTimestamp`, `variantIndex`)"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_engine_artifacts_runId_createdAt` ON `engine_artifacts` (`runId`, `createdAt`)"
                )
            }
        }

        internal val MIGRATION_36_37 = object : Migration(36, 37) {
            override fun migrate(db: SupportSQLiteDatabase) {
                // Content revision columns for CAS delivery protection on messages & variants (Chapter 08.2–08.3)
                db.execSQL("ALTER TABLE `messages` ADD COLUMN `contentRevision` INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE `message_variants` ADD COLUMN `contentRevision` INTEGER NOT NULL DEFAULT 0")

                // 1. workspace_roots: stable rootKey independent of display order
                db.execSQL(
                    """CREATE TABLE IF NOT EXISTS `workspace_roots` (
                        `rootKey` TEXT NOT NULL,
                        `ownerScopeRef` TEXT NOT NULL,
                        `backendKind` TEXT NOT NULL,
                        `locatorRef` TEXT NOT NULL,
                        `volumeOrHostRef` TEXT NOT NULL,
                        `revision` INTEGER NOT NULL DEFAULT 1,
                        `state` TEXT NOT NULL DEFAULT 'ACTIVE',
                        `createdAt` INTEGER NOT NULL,
                        `updatedAt` INTEGER NOT NULL,
                        PRIMARY KEY(`rootKey`)
                    )"""
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_workspace_roots_owner_state` ON `workspace_roots` (`ownerScopeRef`, `state`)"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_workspace_roots_locatorRef` ON `workspace_roots` (`locatorRef`)"
                )

                // 2. turn_targets: immutable ownership anchor from turn/run to (messageId, variantId, contentRevision)
                db.execSQL(
                    """CREATE TABLE IF NOT EXISTS `turn_targets` (
                        `turnKey` TEXT NOT NULL,
                        `chatId` TEXT NOT NULL,
                        `hostedRunId` TEXT,
                        `messageId` INTEGER NOT NULL,
                        `variantId` INTEGER,
                        `variantIndexAtStart` INTEGER NOT NULL DEFAULT 0,
                        `messageTimestamp` INTEGER NOT NULL,
                        `generation` INTEGER NOT NULL DEFAULT 1,
                        `lastProjectionRev` INTEGER NOT NULL DEFAULT 0,
                        `expectedMessageRev` INTEGER NOT NULL DEFAULT 0,
                        `expectedVariantRev` INTEGER,
                        `ownerState` TEXT NOT NULL DEFAULT 'ACTIVE',
                        `updatedAt` INTEGER NOT NULL,
                        PRIMARY KEY(`turnKey`),
                        FOREIGN KEY(`chatId`) REFERENCES `chats`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
                    )"""
                )
                db.execSQL(
                    "CREATE UNIQUE INDEX IF NOT EXISTS `index_turn_targets_hostedRunId` ON `turn_targets` (`hostedRunId`)"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_turn_targets_chat_message` ON `turn_targets` (`chatId`, `messageId`)"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_turn_targets_chat_ts` ON `turn_targets` (`chatId`, `messageTimestamp`)"
                )

                // 3. artifact_objects: unified managed artifact registry for both Kiyori and external engines
                db.execSQL(
                    """CREATE TABLE IF NOT EXISTS `artifact_objects` (
                        `artifactId` TEXT NOT NULL,
                        `chatId` TEXT NOT NULL,
                        `turnKey` TEXT NOT NULL,
                        `originKey` TEXT NOT NULL,
                        `kind` TEXT NOT NULL,
                        `payloadRef` TEXT NOT NULL,
                        `mime` TEXT NOT NULL,
                        `byteCount` INTEGER NOT NULL DEFAULT 0,
                        `digestRef` TEXT,
                        `state` TEXT NOT NULL DEFAULT 'STAGING',
                        `createdAt` INTEGER NOT NULL,
                        `updatedAt` INTEGER NOT NULL,
                        PRIMARY KEY(`artifactId`),
                        FOREIGN KEY(`chatId`) REFERENCES `chats`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
                    )"""
                )
                db.execSQL(
                    "CREATE UNIQUE INDEX IF NOT EXISTS `index_artifact_objects_turn_origin` ON `artifact_objects` (`turnKey`, `originKey`)"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_artifact_objects_chat_state` ON `artifact_objects` (`chatId`, `state`)"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_artifact_objects_payloadRef` ON `artifact_objects` (`payloadRef`)"
                )

                // 4. artifact_links: cross-route artifact <-> turn / export receipt relations
                db.execSQL(
                    """CREATE TABLE IF NOT EXISTS `artifact_links` (
                        `linkId` TEXT NOT NULL,
                        `artifactId` TEXT NOT NULL,
                        `targetTurnKey` TEXT NOT NULL,
                        `actionKey` TEXT NOT NULL,
                        `receiptId` TEXT,
                        `relation` TEXT NOT NULL,
                        `targetRef` TEXT,
                        `state` TEXT NOT NULL DEFAULT 'PUBLISHED',
                        `createdAt` INTEGER NOT NULL,
                        PRIMARY KEY(`linkId`),
                        FOREIGN KEY(`artifactId`) REFERENCES `artifact_objects`(`artifactId`) ON UPDATE NO ACTION ON DELETE CASCADE
                    )"""
                )
                db.execSQL(
                    "CREATE UNIQUE INDEX IF NOT EXISTS `index_artifact_links_unique_rel` ON `artifact_links` (`artifactId`, `targetTurnKey`, `actionKey`, `relation`)"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_artifact_links_targetTurnKey` ON `artifact_links` (`targetTurnKey`)"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_artifact_links_receiptId` ON `artifact_links` (`receiptId`)"
                )

                // 5. runtime_operations: durable idempotent multi-store operation journal
                db.execSQL(
                    """CREATE TABLE IF NOT EXISTS `runtime_operations` (
                        `opKey` TEXT NOT NULL,
                        `scopeRef` TEXT NOT NULL,
                        `turnKey` TEXT,
                        `kind` TEXT NOT NULL,
                        `argsDigest` TEXT NOT NULL,
                        `stage` TEXT NOT NULL,
                        `payloadRef` TEXT,
                        `revision` INTEGER NOT NULL DEFAULT 1,
                        `attempts` INTEGER NOT NULL DEFAULT 0,
                        `nextCheckAt` INTEGER,
                        `updatedAt` INTEGER NOT NULL,
                        PRIMARY KEY(`opKey`)
                    )"""
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_runtime_operations_stage_check` ON `runtime_operations` (`stage`, `nextCheckAt`)"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_runtime_operations_turnKey` ON `runtime_operations` (`turnKey`)"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_runtime_operations_scope_kind` ON `runtime_operations` (`scopeRef`, `kind`)"
                )
            }
        }

        internal val MIGRATION_29_30 = object : Migration(29, 30) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE agent_tasks ADD COLUMN searchGoal TEXT")
                // 按 rowid 分批关闭游标再写入，只保留本批目标。异常旧行保留原文，不建立猜测的索引。
                var after = Long.MIN_VALUE
                do {
                    val goals = mutableListOf<Pair<Long, String?>>()
                    db.query(
                        """SELECT rowid, CASE WHEN length(CAST(checkpoint AS BLOB)) <= 1048576
                           THEN checkpoint END FROM agent_tasks WHERE rowid > ? ORDER BY rowid LIMIT 32""",
                        arrayOf<Any>(after),
                    ).use { rows ->
                        while (rows.moveToNext()) {
                            after = rows.getLong(0)
                            val goal = if (rows.isNull(1)) null else com.kiyori.data.agent.migratedTaskGoal(rows.getString(1))
                            goals.add(after to goal)
                        }
                    }
                    for ((id, goal) in goals) if (goal != null) {
                        db.execSQL("UPDATE agent_tasks SET searchGoal=? WHERE rowid=?", arrayOf<Any>(goal, id))
                    }
                } while (goals.size == 32)
            }
        }

        internal val MIGRATION_28_29 = object : Migration(28, 29) {
            override fun migrate(db: SupportSQLiteDatabase) {
                // 旧项目没有默认值。资料依附原会话关联，解绑只清除引用，不触碰外部文件。
                db.execSQL("ALTER TABLE agent_projects ADD COLUMN workspaceSource TEXT")
                db.execSQL(
                    """CREATE TABLE agent_project_materials (
                        chatId TEXT NOT NULL, relativePath TEXT NOT NULL, projectId TEXT NOT NULL,
                        workspace TEXT NOT NULL, environment TEXT, digest TEXT NOT NULL, observedAt INTEGER NOT NULL,
                        PRIMARY KEY(chatId, relativePath),
                        FOREIGN KEY(chatId) REFERENCES agent_project_chats(chatId) ON UPDATE NO ACTION ON DELETE CASCADE,
                        FOREIGN KEY(projectId) REFERENCES agent_projects(projectId) ON UPDATE NO ACTION ON DELETE NO ACTION
                    )"""
                )
                db.execSQL("CREATE INDEX index_agent_project_materials_projectId_observedAt ON agent_project_materials(projectId, observedAt)")
                db.execSQL("CREATE INDEX index_agent_tasks_updatedAt_taskId ON agent_tasks(updatedAt DESC, taskId ASC)")
                db.execSQL("CREATE INDEX index_agent_projects_archived_updatedAt_projectId ON agent_projects(archived ASC, updatedAt DESC, projectId ASC)")
            }
        }

        internal val MIGRATION_27_28 = object : Migration(27, 28) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """CREATE TABLE agent_projects (
                        projectId TEXT NOT NULL PRIMARY KEY, title TEXT NOT NULL, instructions TEXT NOT NULL,
                        revision INTEGER NOT NULL, archived INTEGER NOT NULL, updatedAt INTEGER NOT NULL
                    )"""
                )
                db.execSQL(
                    """CREATE TABLE agent_project_chats (
                        chatId TEXT NOT NULL PRIMARY KEY, projectId TEXT NOT NULL,
                        FOREIGN KEY(projectId) REFERENCES agent_projects(projectId) ON UPDATE NO ACTION ON DELETE NO ACTION,
                        FOREIGN KEY(chatId) REFERENCES chats(id) ON UPDATE NO ACTION ON DELETE CASCADE
                    )"""
                )
                db.execSQL("CREATE INDEX index_agent_project_chats_projectId ON agent_project_chats(projectId)")
                // 老任务没有项目身份，不能用迁移时的分组或路径猜测归属。
                db.execSQL("ALTER TABLE agent_tasks ADD COLUMN projectId TEXT")
                db.execSQL("CREATE INDEX index_agent_tasks_projectId_updatedAt ON agent_tasks(projectId,updatedAt)")
            }
        }

        internal val MIGRATION_26_27 = object : Migration(26, 27) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """CREATE TABLE agent_tasks (
                        taskId TEXT NOT NULL PRIMARY KEY, chatId TEXT NOT NULL, revision INTEGER NOT NULL,
                        phase TEXT NOT NULL, checkpoint TEXT NOT NULL, updatedAt INTEGER NOT NULL,
                        FOREIGN KEY(chatId) REFERENCES chats(id) ON UPDATE NO ACTION ON DELETE CASCADE
                    )"""
                )
                db.execSQL("CREATE INDEX index_agent_tasks_chatId_updatedAt ON agent_tasks(chatId,updatedAt)")
            }
        }

        // 定义从版本2到3的迁移
        private val MIGRATION_2_3 =
            object : Migration(2, 3) {
                override fun migrate(db: SupportSQLiteDatabase) {
                    // 向chats表添加group列
                    db.execSQL("ALTER TABLE chats ADD COLUMN `group` TEXT")
                }
            }

        // 定义从版本3到4的迁移
        private val MIGRATION_3_4 =
            object : Migration(3, 4) {
                override fun migrate(db: SupportSQLiteDatabase) {
                    // 向chats表添加displayOrder列，并用updatedAt填充现有数据
                    db.execSQL(
                        "ALTER TABLE chats ADD COLUMN `displayOrder` INTEGER NOT NULL DEFAULT 0"
                    )
                    db.execSQL("UPDATE chats SET displayOrder = updatedAt")
                }
            }

        // 定义从版本4到5的迁移
        private val MIGRATION_4_5 =
            object : Migration(4, 5) {
                override fun migrate(db: SupportSQLiteDatabase) {
                    // 向chats表添加workspace列
                    db.execSQL("ALTER TABLE chats ADD COLUMN `workspace` TEXT")
                }
            }

        // 定义从版本5到6的迁移
        private val MIGRATION_5_6 =
            object : Migration(5, 6) {
                override fun migrate(db: SupportSQLiteDatabase) {
                    // 检查currentWindowSize列是否已存在，如果不存在则添加
                    try {
                        db.execSQL("ALTER TABLE chats ADD COLUMN `currentWindowSize` INTEGER NOT NULL DEFAULT 0")
                    } catch (_: Exception) {

                    }
                }
            }

        // 定义从版本6到7的迁移
        private val MIGRATION_6_7 =
            object : Migration(6, 7) {
                override fun migrate(db: SupportSQLiteDatabase) {
                    // 向messages表添加roleName列
                    db.execSQL("ALTER TABLE messages ADD COLUMN `roleName` TEXT NOT NULL DEFAULT ''")
                }
            }

        // 定义从版本7到8的迁移
        private val MIGRATION_7_8 =
            object : Migration(7, 8) {
                override fun migrate(db: SupportSQLiteDatabase) {
                    // 向chats表添加parentChatId列
                    db.execSQL("ALTER TABLE chats ADD COLUMN `parentChatId` TEXT")
                    // 向chats表添加characterCardName列（用于绑定角色卡）
                    db.execSQL("ALTER TABLE chats ADD COLUMN `characterCardName` TEXT")
                }
            }

        // 定义从版本8到9的迁移
        private val MIGRATION_8_9 =
            object : Migration(8, 9) {
                override fun migrate(db: SupportSQLiteDatabase) {
                    // 向messages表添加provider列（供应商）
                    db.execSQL("ALTER TABLE messages ADD COLUMN `provider` TEXT NOT NULL DEFAULT ''")
                    // 向messages表添加modelName列（模型名称）
                    db.execSQL("ALTER TABLE messages ADD COLUMN `modelName` TEXT NOT NULL DEFAULT ''")
                }
            }

        // 定义从版本9到10的迁移
        private val MIGRATION_9_10 =
            object : Migration(9, 10) {
                override fun migrate(db: SupportSQLiteDatabase) {
                    // 向chats表添加locked列（锁定聊天，禁止删除）
                    try {
                        db.execSQL("ALTER TABLE chats ADD COLUMN `locked` INTEGER NOT NULL DEFAULT 0")
                    } catch (_: Exception) {

                    }
                }
            }

        // Room 和备份预检共用版本。两处分别写数字会导致新建库无法从同版本备份恢复。
        const val CURRENT_SCHEMA_VERSION: Int = 37

        internal val ALL_MIGRATIONS: Array<Migration> = arrayOf(
            MIGRATION_1_2,
            MIGRATION_2_3,
            MIGRATION_3_4,
            MIGRATION_4_5,
            MIGRATION_5_6,
            MIGRATION_6_7,
            MIGRATION_7_8,
            MIGRATION_8_9,
            MIGRATION_9_10,
            MIGRATION_10_11,
            MIGRATION_11_12,
            MIGRATION_12_13,
            MIGRATION_13_14,
            MIGRATION_14_15,
            MIGRATION_15_16,
            MIGRATION_16_17,
            MIGRATION_17_18,
            MIGRATION_18_19,
            MIGRATION_19_20,
            MIGRATION_20_21,
            MIGRATION_21_22,
            MIGRATION_22_23,
            MIGRATION_23_24,
            MIGRATION_24_25,
            MIGRATION_25_26,
            MIGRATION_26_27,
            MIGRATION_27_28,
            MIGRATION_28_29,
            MIGRATION_29_30,
            MIGRATION_30_31,
            MIGRATION_31_32,
            MIGRATION_32_33,
            MIGRATION_33_34,
            MIGRATION_34_35,
            MIGRATION_35_36,
            MIGRATION_36_37
        )

        /**
         * Opens an isolated copy of a staged database file using Room with all registered
         * migrations to prove full application-level schema compatibility, Room identity hash
         * integrity, and migration executability BEFORE touching the live database.
         */
        fun validateStagedRoomMigrationCopy(context: Context, stagedCopyFile: java.io.File) {
            val probeDb = Room.databaseBuilder(
                context.applicationContext,
                AppDatabase::class.java,
                stagedCopyFile.absolutePath
            )
                .addMigrations(*ALL_MIGRATIONS)
                .build()
            try {
                val db = probeDb.openHelper.writableDatabase
                val integrity = db.query("PRAGMA integrity_check").use { cursor ->
                    if (cursor.moveToFirst()) cursor.getString(0) else null
                }
                if (!integrity.equals("ok", ignoreCase = true)) {
                    throw IllegalArgumentException("Migrated staged Room DB failed integrity_check: $integrity")
                }
                // Verify core domain tables are queryable after migration.
                db.query("SELECT COUNT(*) FROM `chats`").use { it.moveToFirst() }
                db.query("SELECT COUNT(*) FROM `messages`").use { it.moveToFirst() }
                // 同版文件即使保留了 Room 身份记录也可能丢表，替换正式库前验证项目、路径、目标与任务表。
                db.query("SELECT projectId, title, description, createdAt, updatedAt FROM agent_projects LIMIT 0").use { it.moveToFirst() }
                db.query("SELECT projectId, path, sortOrder, createdAt FROM agent_project_folders LIMIT 0").use { it.moveToFirst() }
                db.query("SELECT chatId, projectId FROM agent_project_chats LIMIT 0").use { it.moveToFirst() }
                db.query("SELECT chatId, title, details, status, updatedBy, createdAt, updatedAt FROM chat_goals LIMIT 0").use { it.moveToFirst() }
                db.query("SELECT taskId, chatId, title, note, status, sortOrder, createdBy, createdAt, updatedAt FROM chat_tasks LIMIT 0").use { it.moveToFirst() }
                db.query("SELECT childChatId, permissionProfile, approvalMode, allowedToolsJson, deniedToolsJson FROM subagent_sessions LIMIT 0").use { it.moveToFirst() }
                db.query("SELECT stepId, chatId, turnIndex, stepIndex, triggerMessageTimestamp, stepType, startedAt, completedAt FROM conversation_turn_steps LIMIT 0").use { it.moveToFirst() }
                db.query("SELECT chatId, bindingId, engineId, fundingKind, modelLabel, revision, parentChatId, updatedAt FROM engine_bindings LIMIT 0").use { it.moveToFirst() }
                db.query("SELECT runId, bindingId, bindingRevision, messageTimestamp, variantIndex, phase, nextOrdinal, terminalCode, localCommitId, projectionRevision, deliveryState, createdAt, updatedAt FROM engine_runs LIMIT 0").use { it.moveToFirst() }
                db.query("SELECT runId, itemKey, ordinal, kind, state, safeSummary, updatedAt FROM engine_items LIMIT 0").use { it.moveToFirst() }
                db.query("SELECT actionKey, runId, kind, payloadDigest, state, attempt, resultCode, updatedAt FROM engine_actions LIMIT 0").use { it.moveToFirst() }
                db.query("SELECT opaqueArtifactId, runId, chatId, messageTimestamp, variantIndex, actionKey, ordinal, actionType, verifyState, fileName, sizeBytes, payloadRef, createdAt, updatedAt FROM engine_artifacts LIMIT 0").use { it.moveToFirst() }
                db.query("SELECT messageId, contentRevision FROM messages LIMIT 0").use { it.moveToFirst() }
                db.query("SELECT variantId, contentRevision FROM message_variants LIMIT 0").use { it.moveToFirst() }
                db.query("SELECT rootKey, ownerScopeRef, backendKind, locatorRef, volumeOrHostRef, revision, state, createdAt, updatedAt FROM workspace_roots LIMIT 0").use { it.moveToFirst() }
                db.query("SELECT turnKey, chatId, hostedRunId, messageId, variantId, variantIndexAtStart, messageTimestamp, generation, lastProjectionRev, expectedMessageRev, expectedVariantRev, ownerState, updatedAt FROM turn_targets LIMIT 0").use { it.moveToFirst() }
                db.query("SELECT artifactId, chatId, turnKey, originKey, kind, payloadRef, mime, byteCount, digestRef, state, createdAt, updatedAt FROM artifact_objects LIMIT 0").use { it.moveToFirst() }
                db.query("SELECT linkId, artifactId, targetTurnKey, actionKey, receiptId, relation, targetRef, state, createdAt FROM artifact_links LIMIT 0").use { it.moveToFirst() }
                db.query("SELECT opKey, scopeRef, turnKey, kind, argsDigest, stage, payloadRef, revision, attempts, nextCheckAt, updatedAt FROM runtime_operations LIMIT 0").use { it.moveToFirst() }
                for (table in listOf("agent_project_folders", "agent_project_chats", "chat_goals", "chat_tasks", "subagent_sessions", "conversation_turn_steps", "engine_bindings", "engine_runs", "engine_items", "engine_actions", "engine_artifacts", "turn_targets", "artifact_objects", "artifact_links")) {
                    db.query("PRAGMA foreign_key_check($table)").use { cursor ->
                        require(!cursor.moveToFirst()) { "Backup contains an invalid reference in $table" }
                    }
                }
            } finally {
                runCatching { probeDb.close() }
            }
        }

        /** 获取数据库实例，单例模式 */
        fun getDatabase(context: Context): AppDatabase {
            // 维护窗口、重启锁定或未完成恢复状态下禁止打开正式业务库（R3-01 / R3-03）。
            com.kiyori.data.backup.DataMaintenanceCoordinator.assertDatabaseOpenAllowed("app_database_open")
            return INSTANCE
                ?: synchronized(this) {
                    com.kiyori.data.backup.DataMaintenanceCoordinator.assertDatabaseOpenAllowed("app_database_open")
                    // 等锁期间另一个调用可能已完成初始化，必须复用它发布的 Room 实例。
                    // 否则聊天 DAO 与审计事务会持有不同连接 owner，在嵌套写入时互相锁住。
                    INSTANCE?.let { return@synchronized it }
                    // 打开正式数据库前先检查并自动恢复任何被进程崩溃中断的恢复事务；
                    // 若日志损坏或回滚不完整，recovery 会锁定 RECOVERY_REQUIRED 并由下方断言阻止建空库。
                    val recovery = com.kiyori.data.backup.RestoreTransactionRecovery
                        .runStartupRecoveryIfNeeded(context.applicationContext)
                    if (!recovery.allowsNormalAccess) {
                        com.kiyori.data.backup.DataMaintenanceCoordinator.assertDatabaseOpenAllowed("app_database_open")
                    }
                    val instance =
                        Room.databaseBuilder(
                            context.applicationContext,
                            AppDatabase::class.java,
                            "app_database"
                        )
                            .addMigrations(*ALL_MIGRATIONS) // 添加新的迁移
                            .build()
                    INSTANCE = instance
                    instance
                }
        }

        fun closeDatabase() {
            synchronized(this) {
                try {
                    INSTANCE?.close()
                } finally {
                    INSTANCE = null
                }
            }
        }
    }
}
