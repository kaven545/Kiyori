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

@Entity(tableName = "agent_projects")
data class AgentProject(
    @PrimaryKey val projectId: String,
    val title: String,
    val instructions: String,
    val revision: Long,
    val archived: Boolean,
    val updatedAt: Long,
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

data class ProjectChatSummary(val id: String, val title: String, val workspace: String?, val workspaceEnv: String?)

data class ProjectSummary(
    val projectId: String, val title: String, val updatedAt: Long, val chats: Int, val pending: Int,
)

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
        SELECT c.id, c.title, c.workspace, c.workspaceEnv FROM chats c
        JOIN agent_project_chats l ON c.id = l.chatId
        WHERE l.projectId = :projectId ORDER BY c.updatedAt DESC, c.id
    """)
    fun chats(projectId: String): Flow<List<ProjectChatSummary>>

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
}

internal class ProjectBusy : IllegalStateException()

internal class AgentProjectRepository(private val db: AppDatabase) {
    private val dao get() = db.agentProjectDao()
    fun observe() = dao.observe()
    fun project(id: String) = dao.observeProject(id)
    fun page(query: String, archived: Boolean, page: Int) =
        dao.page(query.trim(), archived, CENTER_PAGE_SIZE + 1, pageOffset(page))
    fun membership(chatId: String) = dao.observeMembership(chatId)
    fun chats(projectId: String) = dao.chats(projectId)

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

    suspend fun link(chatId: String, project: AgentProject) = db.withTransaction {
        requireCurrent(project)
        if (db.agentTaskDao().active(chatId) != null) throw ProjectBusy()
        if (project.archived || dao.forChat(chatId) != null || db.chatDao().getChatById(chatId) == null) {
            throw TaskConflict()
        }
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
