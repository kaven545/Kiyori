/**
 * Memory management namespace
 * Provides methods for managing the memory library
 */

/**
 * Memory management tools
 */
export namespace Memory {
    interface CallerScopedOptions {
        uuid?: string;
        callerCardId?: string;
    }

    interface QueryOptions extends CallerScopedOptions {
        libraryKind?: "memory" | "diary" | "knowledge" | "all";
        /** Omit only with a restrictive filter. Use "*" to browse. */
        query?: string;
        folderPath?: string;
        limit?: number;
        startTime?: string;
        endTime?: string;
        snapshotId?: string;
        threshold?: number;
        category?: "preference" | "fact" | "decision" | "experience" | "event" | "other";
        tags?: string;
        pinnedOnly?: boolean;
        validOnly?: boolean;
        asOf?: string;
        includeArchived?: boolean;
        visibility?: "active" | "archived" | "all";
        includeLinks?: boolean;
        minImportance?: number;
        minCredibility?: number;
        charBudget?: number;
        sortBy?: "relevance" | "recent" | "importance" | "activation" | "title";
    }

    interface GetByTitleOptions extends CallerScopedOptions {
        title?: string;
        chunkIndex?: number;
        chunkRange?: string;
        query?: string;
        limit?: number;
        reinforce?: boolean;
    }

    type DiaryPhase = "note" | "plan" | "progress" | "decision" | "evidence" | "risk" | "validation" | "closed";

    interface CreateOptions extends CallerScopedOptions {
        libraryKind?: "memory" | "diary" | "knowledge";
        category?: "preference" | "fact" | "decision" | "experience" | "event" | "other";
        /** Diary only: phase of the opening entry. Ignored for other kinds */
        phase?: Exclude<DiaryPhase, "closed">;
        title: string;
        content: string;
        contentType?: string;
        source?: string;
        folderPath?: string;
        tags?: string;
        credibility?: number;
        importance?: number;
        pinned?: boolean;
        aiEnabled?: boolean;
        validFrom?: string;
        validUntil?: string;
        supersedesUuid?: string;
        archiveSuperseded?: boolean;
    }

    interface AppendDiaryOptions extends CallerScopedOptions {
        /** Exact diary title, required unless uuid is supplied */
        title?: string;
        /** Entry text, up to 20000 characters. Required unless phase is "closed" */
        content?: string;
        phase?: DiaryPhase;
        /** Set true only to add a new non-closed step to a completed diary. */
        reopen?: boolean;
    }

    /**
     * Query the memory library
     * @param query - Search query. Supports a natural-language question, a space-separated phrase, or `|`-separated keywords. Inside a keyword, `*` works as a fuzzy wildcard placeholder such as `error*timeout`; use only `*` to browse one page
     * @param folderPath - Optional folder path to search within
     * @param limit - Optional maximum number of results (1–100, default 20)
     * @param startTime - Optional local-time start time in `YYYY-MM-DD` or `YYYY-MM-DD HH:mm` format, filters memories by createdAt >= startTime
     * @param endTime - Optional local-time end time in `YYYY-MM-DD` or `YYYY-MM-DD HH:mm` format, filters memories by createdAt <= endTime
     * @param snapshotId - Optional snapshot id. Reuse an issued mq1_ cursor for the same selection. Other names share returned entries across queries.
     * @param threshold - Optional text relevance threshold (>=0). Browsing requires 0. Scores are not probabilities. The default is `0`
     * @param callerCardId - Caller identity supplied by the host. Must match the active role
     * @returns Structured query results
     */
    function query(
        query: string,
        folderPath?: string,
        limit?: number,
        startTime?: string,
        endTime?: string,
        snapshotId?: string,
        threshold?: number,
        callerCardId?: string
    ): Promise<import('./results').MemoryQueryResultData>;
    function query(options: QueryOptions): Promise<import('./results').MemoryQueryResultData>;

    /**
     * Get a memory by exact title
     * @param title - The exact title of the memory
     * @param chunkIndex - Optional chunk index for document nodes
     * @param chunkRange - Optional chunk range for document nodes (e.g., "3-7")
     * @param query - Optional query to search within the document. Supports natural language, space-separated phrases, `|`-separated keywords, and `*` as a fuzzy wildcard inside a keyword
     * @param limit - Optional maximum number of matched chunks when using query (1–100, default 20)
     * @param callerCardId - Caller identity supplied by the host. Must match the active role
     * @returns Memory content as a string
     */
    function getByTitle(title: string, chunkIndex?: number, chunkRange?: string, query?: string, limit?: number, callerCardId?: string): Promise<string>;
    function getByTitle(options: GetByTitleOptions): Promise<string>;

    /**
     * Create a new memory
     * @param title - Memory title
     * @param content - Memory content
     * @param contentType - Optional content type (default "text/plain")
     * @param source - Optional source (default "ai_created")
     * @param folderPath - Optional folder path (default "")
     * @param tags - Optional tags (comma-separated string)
     * @param callerCardId - Caller identity supplied by the host. Must match the active role
     * @returns Creation result as a string
     */
    function create(title: string, content: string, contentType?: string, source?: string, folderPath?: string, tags?: string, callerCardId?: string): Promise<string>;
    function create(options: CreateOptions): Promise<string>;

    /**
     * Append one timestamped entry to an existing diary (libraryKind "diary").
     * Existing entries are never rewritten; use update() only to rewrite the whole text.
     * @param uuid - Stable diary UUID; preferred over title
     * @param content - Entry text. Required unless phase is "closed"
     * @param phase - Entry phase; "closed" marks the diary completed
     * @param callerCardId - Caller identity supplied by the host. Must match the active role
     * @returns Append result as a string, including the new entry number and diary status
     */
    function appendDiary(uuid: string, content?: string, phase?: DiaryPhase, callerCardId?: string): Promise<string>;
    function appendDiary(options: AppendDiaryOptions): Promise<string>;

    /**
     * Update options for memory update
     */
    interface UpdateOptions {
        uuid?: string;
        category?: "preference" | "fact" | "decision" | "experience" | "event" | "other";
        oldTitle?: string;
        newTitle?: string;
        content?: string;
        contentType?: string;
        source?: string;
        credibility?: number;
        importance?: number;
        folderPath?: string;
        tags?: string;
        pinned?: boolean;
        archived?: boolean;
        aiEnabled?: boolean;
        validFrom?: string;
        validUntil?: string;
        reinforce?: boolean;
        expectedRevision?: number;
        chunkIndex?: number;
        callerCardId?: string;
    }

    /**
     * Update an existing memory
     * @param oldTitle - The current title of the memory
     * @param updates - Update options
     * @param callerCardId - Caller identity supplied by the host. Must match the active role
     * @returns Update result as a string
     */
    function update(oldTitle: string, updates?: Omit<UpdateOptions, 'oldTitle'>, callerCardId?: string): Promise<string>;
    /** The host resolves uuid first; oldTitle is required when uuid is absent. */
    function update(options: UpdateOptions): Promise<string>;

    interface FolderOptions {
        action?: "list" | "stats" | "create" | "rename" | "delete";
        path?: string;
        targetPath?: string;
        offset?: number;
        callerCardId?: string;
    }

    function folders(options?: FolderOptions): Promise<string>;

    interface DeleteOptions extends CallerScopedOptions {
        uuids?: string;
        preview?: boolean;
        /** Required unless uuid or uuids is supplied. */
        title?: string;
    }

    /**
     * Delete a memory
     * @param title - The title of the memory to delete
     * @param callerCardId - Caller identity supplied by the host. Must match the active role
     * @returns Deletion result as a string
     */
    function deleteMemory(title: string, callerCardId?: string): Promise<string>;
    function deleteMemory(options: DeleteOptions): Promise<string>;

    interface MoveOptions extends CallerScopedOptions {
        targetFolderPath: string;
        uuids?: string[] | string;
        titles?: string[] | string;
        sourceFolderPath?: string;
    }

    /**
     * Move memories to another folder in batch
     * @param targetFolderPath - Target folder path (empty string means uncategorized)
     * @param titles - Optional memory titles (string array or comma-separated string)
     * @param sourceFolderPath - Optional source folder path (empty string means uncategorized)
     * @param callerCardId - Caller identity supplied by the host. Must match the active role
     * @returns Move result as a string
     */
    function move(targetFolderPath: string, titles?: string[] | string, sourceFolderPath?: string, callerCardId?: string): Promise<string>;
    function move(options: MoveOptions): Promise<string>;

    interface LinkOptions extends CallerScopedOptions {
        sourceUuid?: string;
        targetUuid?: string;
        sourceTitle?: string;
        targetTitle?: string;
        linkType?: string;
        weight?: number;
        description?: string;
    }

    /**
     * Create a link between two memories
     * @param sourceTitle - The title of the source memory
     * @param targetTitle - The title of the target memory
     * @param linkType - Optional link type (default "related")
     * @param weight - Optional link strength (0.0-1.0, default 0.7)
     * @param description - Optional description of the relationship
     * @param callerCardId - Caller identity supplied by the host. Must match the active role
     * @returns Link creation result
     */
    function link(sourceTitle: string, targetTitle: string, linkType?: string, weight?: number, description?: string, callerCardId?: string): Promise<import('./results').MemoryLinkResultData>;
    function link(options: LinkOptions): Promise<import('./results').MemoryLinkResultData>;

    interface QueryLinksOptions extends CallerScopedOptions {
        linkId?: number;
        sourceUuid?: string;
        targetUuid?: string;
        sourceTitle?: string;
        targetTitle?: string;
        linkType?: string;
        limit?: number;
    }

    /**
     * Query memory links with optional filters
     * @param linkId - Optional link ID (exact match)
     * @param sourceTitle - Optional source memory title filter
     * @param targetTitle - Optional target memory title filter
     * @param linkType - Optional link type filter
     * @param limit - Optional maximum number of links to return (1-200, default 20)
     * @param callerCardId - Caller identity supplied by the host. Must match the active role
     * @returns Link query result
     */
    function queryLinks(
        linkId?: number,
        sourceTitle?: string,
        targetTitle?: string,
        linkType?: string,
        limit?: number,
        callerCardId?: string
    ): Promise<import('./results').MemoryLinkQueryResultData>;
    function queryLinks(options: QueryLinksOptions): Promise<import('./results').MemoryLinkQueryResultData>;

    interface UpdateLinkOptions extends CallerScopedOptions {
        linkId?: number;
        sourceUuid?: string;
        targetUuid?: string;
        sourceTitle?: string;
        targetTitle?: string;
        linkType?: string;
        newLinkType?: string;
        weight?: number;
        description?: string;
    }

    /**
     * Update an existing memory link
     * @param linkId - Optional link ID (preferred locator)
     * @param sourceTitle - Optional source memory title (used when linkId is not provided)
     * @param targetTitle - Optional target memory title (used when linkId is not provided)
     * @param linkType - Optional current link type (for unique resolution)
     * @param newLinkType - Optional new link type
     * @param weight - Optional new link strength (0.0-1.0)
     * @param description - Optional new relationship description
     * @param callerCardId - Caller identity supplied by the host. Must match the active role
     * @returns Link update result
     */
    function updateLink(
        linkId?: number,
        sourceTitle?: string,
        targetTitle?: string,
        linkType?: string,
        newLinkType?: string,
        weight?: number,
        description?: string,
        callerCardId?: string
    ): Promise<import('./results').MemoryLinkResultData>;
    function updateLink(options: UpdateLinkOptions): Promise<import('./results').MemoryLinkResultData>;

    interface DeleteLinkOptions extends CallerScopedOptions {
        linkId?: number;
        sourceUuid?: string;
        targetUuid?: string;
        sourceTitle?: string;
        targetTitle?: string;
        linkType?: string;
    }

    /**
     * Delete an existing memory link
     * @param linkId - Optional link ID (preferred locator)
     * @param sourceTitle - Optional source memory title (used when linkId is not provided)
     * @param targetTitle - Optional target memory title (used when linkId is not provided)
     * @param linkType - Optional link type (for unique resolution)
     * @param callerCardId - Caller identity supplied by the host. Must match the active role
     * @returns Deletion result as a string
     */
    function deleteLink(linkId?: number, sourceTitle?: string, targetTitle?: string, linkType?: string, callerCardId?: string): Promise<string>;
    function deleteLink(options: DeleteLinkOptions): Promise<string>;
}
