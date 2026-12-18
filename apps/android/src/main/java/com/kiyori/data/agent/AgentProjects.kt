package com.kiyori.data.agent

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Update
import androidx.room.withTransaction
import com.ai.assistance.operit.data.db.AppDatabase
import com.ai.assistance.operit.data.model.ChatEntity
import com.kiyori.platform.storage.WorkspaceEnvironment
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

internal const val PROJECT_TITLE_LIMIT = 80
internal const val PROJECT_DESCRIPTION_LIMIT = 1200
internal const val PROJECT_MAX_FOLDERS = 24
internal const val PROJECT_FOLDER_PATH_LIMIT = 1024

@Entity(
    tableName = "agent_projects",
    indices = [
        Index(value = ["updatedAt", "projectId"], orders = [Index.Order.DESC, Index.Order.ASC]),
    ],
)
data class AgentProject(
    @PrimaryKey val projectId: String,
    val title: String,
    val description: String = "",
    val createdAt: Long,
    val updatedAt: Long,
)

@Entity(
    tableName = "agent_project_folders",
    primaryKeys = ["projectId", "path"],
    foreignKeys = [
        ForeignKey(
            entity = AgentProject::class,
            parentColumns = ["projectId"],
            childColumns = ["projectId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index("projectId", "sortOrder")],
)
data class AgentProjectFolder(
    val projectId: String,
    val path: String,
    val sortOrder: Int = 0,
    val createdAt: Long = 0L,
)

@Entity(
    tableName = "agent_project_chats",
    foreignKeys = [
        ForeignKey(
            entity = AgentProject::class,
            parentColumns = ["projectId"],
            childColumns = ["projectId"],
            onDelete = ForeignKey.CASCADE,
        ),
        ForeignKey(
            entity = ChatEntity::class,
            parentColumns = ["id"],
            childColumns = ["chatId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index("projectId")],
)
data class AgentProjectChat(
    @PrimaryKey val chatId: String,
    val projectId: String,
)

data class ProjectCardSummary(
    val projectId: String,
    val title: String,
    val description: String,
    val createdAt: Long,
    val updatedAt: Long,
    val chatCount: Int,
    val folderCount: Int,
)

data class ProjectChatMember(
    val projectId: String,
    val id: String,
    val title: String,
    val workspace: String?,
    val workspaceEnv: String?,
    val updatedAt: Long = 0L,
    val locked: Boolean = false,
    val pinned: Boolean = false,
    val displayOrder: Long = 0L,
)

data class ChatProjectLink(
    val chatId: String,
    val projectId: String,
    val projectTitle: String,
)

data class ProjectWithFolders(
    val project: AgentProject,
    val folders: List<AgentProjectFolder>,
)

/**
 * 规范化并验证项目绑定的文件夹绝对路径。
 * 支持 Android 本地路径（/storage/...）、Linux 路径（/root/...）与远程 Unix 绝对路径（/home/...）。
 * 拒绝相对路径、控制字符和未消解的父级跳转片段。
 */
fun normalizeProjectFolderPath(raw: String): String? {
    val trimmed = raw.trim().replace('\\', '/')
    if (trimmed.isEmpty() || trimmed.length > PROJECT_FOLDER_PATH_LIMIT) return null
    if (!trimmed.startsWith("/")) return null
    if (trimmed.any { it.isISOControl() }) return null
    val collapsed = trimmed.replace(Regex("/+"), "/")
    val normalized = if (collapsed.length > 1) collapsed.trimEnd('/') else "/"
    val segments = normalized.split('/').filter { it.isNotEmpty() }
    if (segments.any { it == "." || it == ".." }) return null
    return normalized
}

fun normalizeProjectFolderPaths(rawPaths: List<String>): List<String> {
    val out = LinkedHashSet<String>()
    for (raw in rawPaths) {
        val normalized = normalizeProjectFolderPath(raw) ?: continue
        out.add(normalized)
        if (out.size >= PROJECT_MAX_FOLDERS) break
    }
    return out.toList()
}

@Dao
interface AgentProjectDao {
    @Insert
    suspend fun insertProject(project: AgentProject)

    @Update
    suspend fun updateProject(project: AgentProject): Int

    @Query("DELETE FROM agent_projects WHERE projectId = :projectId")
    suspend fun deleteProjectById(projectId: String): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertFolders(folders: List<AgentProjectFolder>)

    @Query("DELETE FROM agent_project_folders WHERE projectId = :projectId")
    suspend fun clearFolders(projectId: String)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun linkChat(link: AgentProjectChat)

    @Query("DELETE FROM agent_project_chats WHERE chatId = :chatId")
    suspend fun unlinkChat(chatId: String): Int

    @Query("SELECT * FROM agent_projects WHERE projectId = :projectId")
    suspend fun getProject(projectId: String): AgentProject?

    @Query("SELECT * FROM agent_projects WHERE projectId = :projectId")
    fun observeProject(projectId: String): Flow<AgentProject?>

    @Query("SELECT * FROM agent_projects ORDER BY updatedAt DESC, projectId ASC")
    fun observeAllProjects(): Flow<List<AgentProject>>

    @Query("SELECT * FROM agent_project_folders WHERE projectId = :projectId ORDER BY sortOrder ASC, path ASC")
    suspend fun getFolders(projectId: String): List<AgentProjectFolder>

    @Query("SELECT * FROM agent_project_folders WHERE projectId = :projectId ORDER BY sortOrder ASC, path ASC")
    fun observeFolders(projectId: String): Flow<List<AgentProjectFolder>>

    @Query("SELECT * FROM agent_project_folders ORDER BY projectId ASC, sortOrder ASC, path ASC")
    fun observeAllFolders(): Flow<List<AgentProjectFolder>>

    @Query(
        """
        SELECT p.projectId, p.title, p.description, p.createdAt, p.updatedAt,
          (SELECT COUNT(*) FROM agent_project_chats c
             JOIN chats ch ON ch.id = c.chatId
             WHERE c.projectId = p.projectId AND ch.archived = 0) AS chatCount,
          (SELECT COUNT(*) FROM agent_project_folders f WHERE f.projectId = p.projectId) AS folderCount
        FROM agent_projects p
        WHERE :query = ''
           OR instr(lower(p.title), lower(:query)) > 0
           OR instr(lower(p.description), lower(:query)) > 0
           OR EXISTS (
               SELECT 1 FROM agent_project_folders f
               WHERE f.projectId = p.projectId AND instr(lower(f.path), lower(:query)) > 0
           )
        ORDER BY p.updatedAt DESC, p.projectId ASC
        """
    )
    fun observeProjectSummaries(query: String): Flow<List<ProjectCardSummary>>

    @Query(
        """
        SELECT l.chatId, p.projectId, p.title AS projectTitle
        FROM agent_project_chats l
        JOIN agent_projects p ON p.projectId = l.projectId
        """
    )
    fun observeChatProjectLinks(): Flow<List<ChatProjectLink>>

    @Query(
        """
        SELECT p.* FROM agent_projects p
        JOIN agent_project_chats l ON p.projectId = l.projectId
        WHERE l.chatId = :chatId
        LIMIT 1
        """
    )
    fun observeProjectForChat(chatId: String): Flow<AgentProject?>

    @Query(
        """
        SELECT p.* FROM agent_projects p
        JOIN agent_project_chats l ON p.projectId = l.projectId
        WHERE l.chatId = :chatId
        LIMIT 1
        """
    )
    suspend fun getProjectForChat(chatId: String): AgentProject?

    @Query(
        """
        SELECT l.projectId, c.id, c.title, c.workspace, c.workspaceEnv, c.updatedAt, c.locked, c.pinned, c.displayOrder
        FROM agent_project_chats l
        JOIN chats c ON c.id = l.chatId
        WHERE c.archived = 0
        ORDER BY c.pinned DESC, c.displayOrder ASC, c.updatedAt DESC, c.id ASC
        """
    )
    fun observeAllProjectChats(): Flow<List<ProjectChatMember>>

    @Query(
        """
        SELECT l.projectId, c.id, c.title, c.workspace, c.workspaceEnv, c.updatedAt, c.locked, c.pinned, c.displayOrder
        FROM agent_project_chats l
        JOIN chats c ON c.id = l.chatId
        WHERE l.projectId = :projectId AND c.archived = 0
        ORDER BY c.pinned DESC, c.displayOrder ASC, c.updatedAt DESC, c.id ASC
        """
    )
    suspend fun getProjectChats(projectId: String): List<ProjectChatMember>

    @Query("UPDATE agent_projects SET updatedAt = :updatedAt WHERE projectId = :projectId")
    suspend fun touchProject(projectId: String, updatedAt: Long)
}

class AgentProjectRepository(private val database: AppDatabase) {
    private val dao get() = database.agentProjectDao()

    fun observeProjectSummaries(query: String = ""): Flow<List<ProjectCardSummary>> =
        dao.observeProjectSummaries(query.trim()).flowOn(Dispatchers.IO)

    fun observeAllProjects(): Flow<List<AgentProject>> =
        dao.observeAllProjects().flowOn(Dispatchers.IO)

    fun observeProjectsWithFolders(): Flow<List<ProjectWithFolders>> =
        combine(dao.observeAllProjects(), dao.observeAllFolders()) { projects, folders ->
            val byProject = folders.groupBy { it.projectId }
            projects.map { project ->
                ProjectWithFolders(
                    project = project,
                    folders = byProject[project.projectId].orEmpty(),
                )
            }
        }.flowOn(Dispatchers.IO)

    fun observeAllFolders(): Flow<Map<String, List<AgentProjectFolder>>> =
        dao.observeAllFolders().flowOn(Dispatchers.IO).let { flow ->
            combine(flow) { array -> array[0].groupBy { it.projectId } }
        }

    fun observeFolders(projectId: String): Flow<List<AgentProjectFolder>> =
        dao.observeFolders(projectId).flowOn(Dispatchers.IO)

    fun observeAllProjectChats(): Flow<Map<String, List<ProjectChatMember>>> =
        dao.observeAllProjectChats().flowOn(Dispatchers.IO).let { flow ->
            combine(flow) { array -> array[0].groupBy { it.projectId } }
        }

    fun observeChatProjectLinks(): Flow<Map<String, ChatProjectLink>> =
        dao.observeChatProjectLinks().flowOn(Dispatchers.IO).let { flow ->
            combine(flow) { array -> array[0].associateBy { it.chatId } }
        }

    fun observeProjectForChat(chatId: String): Flow<ProjectWithFolders?> =
        combine(dao.observeProjectForChat(chatId), dao.observeAllFolders()) { project, allFolders ->
            project?.let { p ->
                ProjectWithFolders(
                    project = p,
                    folders = allFolders.filter { it.projectId == p.projectId },
                )
            }
        }.flowOn(Dispatchers.IO)

    suspend fun getProject(projectId: String): AgentProject? = withContext(Dispatchers.IO) {
        dao.getProject(projectId)
    }

    suspend fun getProjectWithFolders(projectId: String): ProjectWithFolders? = withContext(Dispatchers.IO) {
        val project = dao.getProject(projectId) ?: return@withContext null
        ProjectWithFolders(project = project, folders = dao.getFolders(projectId))
    }

    suspend fun getProjectForChatWithFolders(chatId: String): ProjectWithFolders? = withContext(Dispatchers.IO) {
        val project = dao.getProjectForChat(chatId) ?: return@withContext null
        ProjectWithFolders(project = project, folders = dao.getFolders(project.projectId))
    }

    suspend fun createProject(
        title: String,
        folderPaths: List<String>,
        description: String = "",
        linkChatId: String? = null,
    ): AgentProject = withContext(Dispatchers.IO) {
        val cleanTitle = title.trim()
        val cleanDescription = description.trim()
        val cleanPaths = normalizeProjectFolderPaths(folderPaths)
        require(cleanTitle.isNotEmpty() && cleanTitle.length <= PROJECT_TITLE_LIMIT) {
            "Project title must be 1..$PROJECT_TITLE_LIMIT characters"
        }
        require(cleanDescription.length <= PROJECT_DESCRIPTION_LIMIT) {
            "Project description exceeds $PROJECT_DESCRIPTION_LIMIT characters"
        }
        require(cleanPaths.isNotEmpty()) {
            "Project must bind at least one valid absolute folder path"
        }
        val now = System.currentTimeMillis()
        val project = AgentProject(
            projectId = UUID.randomUUID().toString(),
            title = cleanTitle,
            description = cleanDescription,
            createdAt = now,
            updatedAt = now,
        )
        database.withTransaction {
            dao.insertProject(project)
            dao.insertFolders(
                cleanPaths.mapIndexed { index, path ->
                    AgentProjectFolder(
                        projectId = project.projectId,
                        path = path,
                        sortOrder = index,
                        createdAt = now,
                    )
                }
            )
            if (!linkChatId.isNullOrBlank()) {
                val chat = database.chatDao().getChatById(linkChatId)
                if (chat != null) {
                    dao.linkChat(AgentProjectChat(chatId = chat.id, projectId = project.projectId))
                }
            }
        }
        project
    }

    suspend fun updateProject(
        projectId: String,
        title: String,
        folderPaths: List<String>,
        description: String = "",
    ): AgentProject = withContext(Dispatchers.IO) {
        val cleanTitle = title.trim()
        val cleanDescription = description.trim()
        val cleanPaths = normalizeProjectFolderPaths(folderPaths)
        require(cleanTitle.isNotEmpty() && cleanTitle.length <= PROJECT_TITLE_LIMIT) {
            "Project title must be 1..$PROJECT_TITLE_LIMIT characters"
        }
        require(cleanDescription.length <= PROJECT_DESCRIPTION_LIMIT) {
            "Project description exceeds $PROJECT_DESCRIPTION_LIMIT characters"
        }
        require(cleanPaths.isNotEmpty()) {
            "Project must bind at least one valid absolute folder path"
        }
        val now = System.currentTimeMillis()
        database.withTransaction {
            val current = dao.getProject(projectId) ?: throw IllegalStateException("Project not found: $projectId")
            val updated = current.copy(
                title = cleanTitle,
                description = cleanDescription,
                updatedAt = now,
            )
            dao.updateProject(updated)
            dao.clearFolders(projectId)
            dao.insertFolders(
                cleanPaths.mapIndexed { index, path ->
                    AgentProjectFolder(
                        projectId = projectId,
                        path = path,
                        sortOrder = index,
                        createdAt = now,
                    )
                }
            )
            updated
        }
    }

    /**
     * 删除项目。仅删除项目记录及路径引用，绝不删除磁盘上的实际文件夹。
     * 返回随项目一起删除的对话 ID 列表（仅当 deleteChats == true 时删除未锁定的关联对话）。
     */
    suspend fun deleteProject(projectId: String, deleteChats: Boolean = false): List<String> = withContext(Dispatchers.IO) {
        subagentTreeMutationMutex.withLock {
            val sessionDao = database.subagentSessionDao()
            if (deleteChats) {
                for (member in dao.getProjectChats(projectId)) {
                    val chat = database.chatDao().getChatById(member.id) ?: continue
                    if (chat.locked || chat.isSubagent) continue
                    val descendants = collectDescendantSubagentIds(
                        chat.id,
                        sessionDao.getByRootChatId(chat.id),
                    )
                    if (descendants.isNotEmpty() && descendants.none { database.chatDao().getChatById(it)?.locked == true }) {
                        com.kiyori.data.repository.ChatHistoryManager.onBeforeCascadeDeleteSubagents
                            ?.invoke(chat.id, descendants)
                    }
                }
            }
            database.withTransaction {
                val deletedIds = mutableListOf<String>()
                if (deleteChats) {
                    for (member in dao.getProjectChats(projectId)) {
                        val chat = database.chatDao().getChatById(member.id) ?: continue
                        if (chat.locked || chat.isSubagent) continue
                        val descendants = collectDescendantSubagentIds(
                            chat.id,
                            sessionDao.getByRootChatId(chat.id),
                        )
                        if (descendants.any { database.chatDao().getChatById(it)?.locked == true }) continue
                        for (descId in descendants.asReversed()) {
                            if (database.chatDao().getChatById(descId) == null) continue
                            database.chatDao().deleteChat(descId)
                            deletedIds += descId
                        }
                        database.chatDao().deleteChat(chat.id)
                        deletedIds += chat.id
                    }
                }
                dao.deleteProjectById(projectId)
                deletedIds
            }.also { committedDeletedIds ->
                if (committedDeletedIds.isNotEmpty()) {
                    com.kiyori.data.repository.ChatHistoryManager.onAfterCascadeDeleteSubagents
                        ?.invoke(committedDeletedIds)
                }
            }
        }
    }

    suspend fun assignChatToProject(
        chatId: String,
        projectId: String,
        syncWorkspaceToPrimary: Boolean = true,
    ) = withContext(Dispatchers.IO) {
        database.withTransaction {
            val project = dao.getProject(projectId) ?: throw IllegalStateException("Project not found: $projectId")
            val chat = database.chatDao().getChatById(chatId) ?: throw IllegalStateException("Chat not found: $chatId")
            dao.linkChat(AgentProjectChat(chatId = chatId, projectId = project.projectId))
            dao.touchProject(project.projectId, System.currentTimeMillis())
            if (syncWorkspaceToPrimary) {
                val folders = dao.getFolders(project.projectId)
                val primaryPath = folders.firstOrNull()?.path
                if (!primaryPath.isNullOrBlank()) {
                    val alreadyInProject = folders.any { it.path == chat.workspace }
                    if (!alreadyInProject) {
                        val inferredEnv = WorkspaceEnvironment.inferForPath(primaryPath)
                        database.chatDao().updateChatWorkspace(
                            chatId = chatId,
                            workspace = primaryPath,
                            workspaceEnv = inferredEnv,
                            expectedWorkspace = chat.workspace,
                            expectedEnvironment = chat.workspaceEnv,
                        )
                    }
                }
            }
        }
    }

    suspend fun unlinkChatFromProject(
        chatId: String,
        clearProjectWorkspace: Boolean = false,
    ) = withContext(Dispatchers.IO) {
        database.withTransaction {
            val current = dao.getProjectForChat(chatId)
            val currentFolders = current?.let { dao.getFolders(it.projectId).map { folder -> folder.path }.toSet() }.orEmpty()
            dao.unlinkChat(chatId)
            if (current != null) {
                dao.touchProject(current.projectId, System.currentTimeMillis())
                if (clearProjectWorkspace) {
                    val chat = database.chatDao().getChatById(chatId)
                    if (chat != null && chat.workspace in currentFolders) {
                        database.chatDao().updateChatWorkspace(
                            chatId = chatId,
                            workspace = null,
                            workspaceEnv = null,
                            expectedWorkspace = chat.workspace,
                            expectedEnvironment = chat.workspaceEnv,
                        )
                    }
                }
            }
        }
    }

    /** 供 ChatHistoryManager.createNewChat 在同一 Room 事务内直接建立归属关系。 */
    internal suspend fun linkInTransaction(chatId: String, projectId: String) {
        requireNotNull(dao.getProject(projectId)) { "Project not found: $projectId" }
        dao.linkChat(AgentProjectChat(chatId = chatId, projectId = projectId))
        dao.touchProject(projectId, System.currentTimeMillis())
    }
}
