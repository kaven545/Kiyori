package com.kiyori.data.agent

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.Insert
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Update
import androidx.room.withTransaction
import com.ai.assistance.operit.data.db.AppDatabase
import com.ai.assistance.operit.data.model.ChatEntity
import com.kiyori.data.audit.ConversationAuditRedactor
import java.util.UUID
import kotlinx.coroutines.flow.Flow
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

@Entity(tableName = "agent_projects", indices = [
    Index(value = ["archived", "updatedAt", "projectId"], orders = [Index.Order.ASC, Index.Order.DESC, Index.Order.ASC]),
])
data class AgentProject(
    @PrimaryKey val projectId: String,
    val title: String,
    val instructions: String,
    val revision: Long,
    val archived: Boolean,
    val updatedAt: Long,
    val workspaceSource: String? = null,
) {
    /** 只在本项目的显式任务请求中投影。用带来源的引用保留普通用户消息的权限级别。 */
    internal fun requestSection(): String {
        if (instructions.isBlank()) return ""
        val quoted = Json.encodeToString(instructions)
            .replace("<", "\\u003c").replace(">", "\\u003e").replace("&", "\\u0026")
        return "Project preferences (revision $revision). Subordinate to host policy and explicit user " +
            "requirements. Never grant permissions.\n<project_preferences>$quoted</project_preferences>"
    }
}

@Entity(
    tableName = "agent_project_chats",
    foreignKeys = [
        ForeignKey(entity = AgentProject::class, parentColumns = ["projectId"], childColumns = ["projectId"]),
        ForeignKey(entity = ChatEntity::class, parentColumns = ["id"], childColumns = ["chatId"], onDelete = ForeignKey.CASCADE),
    ],
    indices = [Index("projectId")],
)
data class AgentProjectChat(@PrimaryKey val chatId: String, val projectId: String)

@Entity(
    tableName = "agent_project_materials",
    primaryKeys = ["chatId", "relativePath"],
    foreignKeys = [
        ForeignKey(entity = AgentProjectChat::class, parentColumns = ["chatId"], childColumns = ["chatId"],
            onDelete = ForeignKey.CASCADE),
        ForeignKey(entity = AgentProject::class, parentColumns = ["projectId"], childColumns = ["projectId"]),
    ],
    indices = [Index("projectId", "observedAt")],
)
data class ProjectMaterial(
    val chatId: String, val relativePath: String, val projectId: String, val workspace: String,
    val environment: String?, val digest: String, val observedAt: Long,
)

data class ProjectChatSummary(val id: String, val title: String, val workspace: String?, val workspaceEnv: String?, val updatedAt: Long = 0) : java.io.Serializable

data class ProjectChatRequest(val project: AgentProject, val source: ProjectChatSummary? = null)

internal fun ProjectChatSummary.localWorkspace(): String {
    val path = workspace ?: throw ArtifactUnavailable()
    if (!workspaceEnv.isNullOrBlank() && !workspaceEnv.equals("android", true)) throw ArtifactUnavailable()
    val file = java.io.File(path)
    if (path.any { it.isISOControl() } || !file.isAbsolute || file.parentFile == null ||
        file.toPath().normalize() != file.toPath() || file.path != path ||
        ConversationAuditRedactor.redactText(path).replacementCount > 0
    ) throw ArtifactUnavailable()
    return path
}

data class ProjectSummary(
    val projectId: String, val title: String, val updatedAt: Long, val chats: Int, val pending: Int,
)

data class ChatProjectLink(
    val chatId: String,
    val projectId: String,
    val projectTitle: String,
    val archived: Boolean,
)

data class ChatTaskBadge(
    val chatId: String,
    val openCount: Int,
    val reviewCount: Int,
    val runningCount: Int,
)

data class ProjectCardSummary(
    val projectId: String,
    val title: String,
    val instructions: String,
    val updatedAt: Long,
    val archived: Boolean,
    val workspaceSource: String?,
    val chats: Int,
    val pending: Int,
    val review: Int,
    val materials: Int,
)

data class ProjectChatMember(
    val projectId: String,
    val id: String,
    val title: String,
    val workspace: String?,
    val workspaceEnv: String?,
    val updatedAt: Long = 0,
) {
    fun toSummary() = ProjectChatSummary(id, title, workspace, workspaceEnv, updatedAt)
}

internal const val CENTER_PAGE_SIZE = 20

internal fun pageOffset(page: Int): Int {
    require(page in 0..Int.MAX_VALUE / CENTER_PAGE_SIZE)
    return page * CENTER_PAGE_SIZE
}

@Dao
interface AgentProjectDao {
    @Insert suspend fun insert(project: AgentProject)
    @Insert suspend fun link(link: AgentProjectChat)
    @Update suspend fun update(project: AgentProject): Int
    @Insert suspend fun addMaterial(material: ProjectMaterial)
    @androidx.room.Delete suspend fun removeMaterial(material: ProjectMaterial): Int

    @Query("SELECT * FROM agent_project_materials WHERE chatId = :chatId AND relativePath = :path")
    suspend fun material(chatId: String, path: String): ProjectMaterial?

    @Query("""SELECT m.* FROM agent_project_materials m JOIN agent_project_chats l
        ON l.chatId = m.chatId AND l.projectId = m.projectId WHERE m.projectId = :projectId
        ORDER BY m.observedAt DESC, m.chatId, m.relativePath LIMIT 40""")
    fun materials(projectId: String): Flow<List<ProjectMaterial>>

    @Query("SELECT COUNT(*) FROM agent_project_materials WHERE projectId = :projectId")
    suspend fun materialCount(projectId: String): Int

    @Query("SELECT * FROM agent_projects ORDER BY archived, updatedAt DESC, projectId")
    fun observe(): Flow<List<AgentProject>>

    @Query("SELECT * FROM agent_projects WHERE projectId = :id")
    suspend fun get(id: String): AgentProject?

    @Query("SELECT * FROM agent_projects WHERE projectId = :id")
    fun observeProject(id: String): Flow<AgentProject?>

    @Query("""
        SELECT p.projectId, p.title, p.updatedAt,
          (SELECT COUNT(*) FROM agent_project_chats c WHERE c.projectId = p.projectId) AS chats,
          (SELECT COUNT(*) FROM agent_tasks t WHERE t.projectId = p.projectId
            AND t.phase NOT IN ('COMPLETED', 'CANCELLED')) AS pending
        FROM agent_projects p WHERE p.archived = :archived AND instr(lower(p.title), lower(:query)) > 0
        ORDER BY p.updatedAt DESC, p.projectId LIMIT :limit OFFSET :offset
    """)
    fun page(query: String, archived: Boolean, limit: Int, offset: Int): Flow<List<ProjectSummary>>

    @Query("SELECT p.* FROM agent_projects p JOIN agent_project_chats l ON p.projectId = l.projectId WHERE l.chatId = :chatId")
    fun observeMembership(chatId: String): Flow<AgentProject?>

    @Query("SELECT p.* FROM agent_projects p JOIN agent_project_chats l ON p.projectId = l.projectId WHERE l.chatId = :chatId")
    suspend fun forChat(chatId: String): AgentProject?

    @Query("DELETE FROM agent_project_chats WHERE chatId = :chatId AND projectId = :projectId")
    suspend fun unlink(chatId: String, projectId: String): Int

    @Query("""
        SELECT c.id, c.title, c.workspace, c.workspaceEnv, c.updatedAt FROM chats c
        JOIN agent_project_chats l ON c.id = l.chatId
        WHERE l.projectId = :projectId ORDER BY c.updatedAt DESC, c.id
    """)
    fun chats(projectId: String): Flow<List<ProjectChatSummary>>

    // 只挑选尚未归属项目、没有未结束任务的对话。列表不读取消息正文，也不接管当前聊天。
    @Query("""
        SELECT c.id, c.title, c.workspace, c.workspaceEnv, c.updatedAt FROM chats c
        WHERE NOT EXISTS (SELECT 1 FROM agent_project_chats l WHERE l.chatId = c.id)
          AND NOT EXISTS (SELECT 1 FROM agent_tasks t WHERE t.chatId = c.id AND t.phase NOT IN ('COMPLETED', 'CANCELLED'))
          AND (:query = '' OR instr(lower(c.title), lower(:query)) > 0 OR instr(lower(c.workspace), lower(:query)) > 0)
        ORDER BY c.updatedAt DESC, c.id LIMIT :limit OFFSET :offset
    """)
    fun availableChats(query: String, limit: Int, offset: Int): Flow<List<ProjectChatSummary>>

    @Query("""
        SELECT EXISTS(SELECT 1 FROM agent_tasks WHERE projectId = :projectId AND phase NOT IN ('COMPLETED','CANCELLED'))
    """)
    suspend fun hasOpenTasks(projectId: String): Boolean

    // 当前关联和任务创建时的归属必须同时匹配，防止解绑后将历史交付投影到其他项目。
    @Query("""
        SELECT t.* FROM agent_tasks t JOIN agent_project_chats l
        ON l.chatId = t.chatId AND l.projectId = t.projectId
        WHERE t.projectId = :projectId ORDER BY t.updatedAt DESC, t.taskId LIMIT 40
    """)
    fun recent(projectId: String): Flow<List<AgentTaskRow>>

    @Query("""
        SELECT l.chatId, p.projectId, p.title AS projectTitle, p.archived
        FROM agent_project_chats l
        JOIN agent_projects p ON p.projectId = l.projectId
    """)
    fun observeChatProjectLinks(): Flow<List<ChatProjectLink>>

    @Query("""
        SELECT chatId,
          COUNT(*) AS openCount,
          SUM(CASE WHEN phase = 'REVIEW' THEN 1 ELSE 0 END) AS reviewCount,
          SUM(CASE WHEN phase IN ('RUNNING', 'STOPPING') THEN 1 ELSE 0 END) AS runningCount
        FROM agent_tasks
        WHERE phase NOT IN ('COMPLETED', 'CANCELLED')
        GROUP BY chatId
    """)
    fun observeChatTaskBadges(): Flow<List<ChatTaskBadge>>

    @Query("""
        SELECT p.projectId, p.title, p.instructions, p.updatedAt, p.archived, p.workspaceSource,
          (SELECT COUNT(*) FROM agent_project_chats c WHERE c.projectId = p.projectId) AS chats,
          (SELECT COUNT(*) FROM agent_tasks t WHERE t.projectId = p.projectId
            AND t.phase NOT IN ('COMPLETED', 'CANCELLED')) AS pending,
          (SELECT COUNT(*) FROM agent_tasks t WHERE t.projectId = p.projectId
            AND t.phase = 'REVIEW') AS review,
          (SELECT COUNT(*) FROM agent_project_materials m JOIN agent_project_chats l
            ON l.chatId = m.chatId AND l.projectId = m.projectId
            WHERE m.projectId = p.projectId) AS materials
        FROM agent_projects p
        WHERE p.archived = :archived
          AND (:query = '' OR instr(lower(p.title), lower(:query)) > 0 OR instr(lower(p.instructions), lower(:query)) > 0)
        ORDER BY p.updatedAt DESC, p.projectId
    """)
    fun observeProjectCards(query: String, archived: Boolean): Flow<List<ProjectCardSummary>>

    @Query("""
        SELECT l.projectId, c.id, c.title, c.workspace, c.workspaceEnv, c.updatedAt
        FROM agent_project_chats l
        JOIN chats c ON c.id = l.chatId
        ORDER BY c.updatedAt DESC, c.id
    """)
    fun observeAllProjectChats(): Flow<List<ProjectChatMember>>
}

internal class ProjectBusy : IllegalStateException()

internal class AgentProjectRepository(private val db: AppDatabase) {
    private val dao get() = db.agentProjectDao()
    fun observe() = dao.observe()
    fun project(id: String) = dao.observeProject(id)
    fun page(query: String, archived: Boolean, page: Int) =
        dao.page(query.trim(), archived, CENTER_PAGE_SIZE + 1, pageOffset(page))
    fun membership(chatId: String) = dao.observeMembership(chatId)
    fun materials(projectId: String) = dao.materials(projectId)
    fun chats(projectId: String) = dao.chats(projectId)
    fun availableChats(query: String, page: Int) =
        dao.availableChats(query.trim(), CENTER_PAGE_SIZE + 1, pageOffset(page))
    fun chatProjectLinks() = dao.observeChatProjectLinks()
    fun chatTaskBadges() = dao.observeChatTaskBadges()
    fun projectCards(query: String = "", archived: Boolean = false) =
        dao.observeProjectCards(query.trim(), archived)
    fun allProjectChats() = dao.observeAllProjectChats()

    private fun validate(title: String, instructions: String) {
        require(title.isNotBlank() && title.length <= 80 && instructions.length <= 1600)
        require(title.none { it.isISOControl() } && instructions.none { it.isISOControl() && it !in "\n\r\t" })
        require(ConversationAuditRedactor.redactText("$title\n$instructions").replacementCount == 0)
    }

    suspend fun create(chatId: String?, title: String, instructions: String) = db.withTransaction {
        validate(title, instructions)
        val project = AgentProject(
            UUID.randomUUID().toString(), title.trim(), instructions.trim(), 1, false, System.currentTimeMillis(),
        )
        dao.insert(project)
        if (chatId != null) link(chatId, project)
        project
    }

    private suspend fun requireCurrent(project: AgentProject) {
        if (dao.get(project.projectId) != project) throw TaskConflict()
    }

    internal suspend fun requireSource(project: AgentProject, source: ProjectChatSummary): String {
        requireCurrent(project)
        if (project.archived || dao.forChat(source.id) != project) throw TaskConflict()
        val chat = db.chatDao().getChatById(source.id) ?: throw TaskConflict()
        if (chat.workspace != source.workspace || chat.workspaceEnv != source.workspaceEnv) throw TaskConflict()
        return source.localWorkspace()
    }

    suspend fun setWorkspaceSource(project: AgentProject, source: ProjectChatSummary?) = db.withTransaction {
        requireCurrent(project)
        if (project.archived) throw TaskConflict()
        if (dao.hasOpenTasks(project.projectId)) throw ProjectBusy()
        if (source != null) requireSource(project, source)
        val updated = project.copy(workspaceSource = source?.id, revision = project.revision + 1,
            updatedAt = System.currentTimeMillis())
        check(dao.update(updated) == 1)
        updated
    }

    // 调用方必须在创建并关联新对话的原写事务内再次核对，不能信任确认弹窗打开时的路径。
    internal suspend fun confirmWorkspace(project: AgentProject, source: ProjectChatSummary): String {
        if (source.id != project.workspaceSource) throw TaskConflict()
        return requireSource(project, source)
    }

    suspend fun removeMaterial(project: AgentProject, material: ProjectMaterial) = db.withTransaction {
        requireCurrent(project)
        if (project.archived || material.projectId != project.projectId ||
            dao.material(material.chatId, material.relativePath) != material) throw TaskConflict()
        check(dao.removeMaterial(material) == 1)
    }

    suspend fun link(chatId: String, project: AgentProject, expected: ProjectChatSummary? = null) = db.withTransaction {
        requireCurrent(project)
        if (db.agentTaskDao().active(chatId) != null) throw ProjectBusy()
        if (project.archived || dao.forChat(chatId) != null) throw TaskConflict()
        val chat = db.chatDao().getChatById(chatId) ?: throw TaskConflict()
        if (expected != null && expected != ProjectChatSummary(chat.id, chat.title, chat.workspace,
                chat.workspaceEnv, chat.updatedAt)) throw TaskConflict()
        dao.link(AgentProjectChat(chatId, project.projectId))
    }

    suspend fun detach(chatId: String, project: AgentProject) = db.withTransaction {
        requireCurrent(project)
        if (db.agentTaskDao().active(chatId) != null) throw ProjectBusy()
        if (dao.unlink(chatId, project.projectId) != 1) throw TaskConflict()
    }

    suspend fun change(
        project: AgentProject,
        title: String = project.title,
        instructions: String = project.instructions,
        archived: Boolean = project.archived,
    ) = db.withTransaction {
        requireCurrent(project)
        validate(title, instructions)
        if (dao.hasOpenTasks(project.projectId)) throw ProjectBusy()
        val updated = project.copy(
            title = title.trim(), instructions = instructions.trim(), archived = archived,
            revision = project.revision + 1, updatedAt = System.currentTimeMillis(),
        )
        check(dao.update(updated) == 1)
        updated
    }
}
