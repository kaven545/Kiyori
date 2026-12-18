import { useEffect, useMemo, useRef, useState } from 'react';
import {
  ApiError,
  StreamInterruptedError,
  bootstrap,
  createChat,
  deleteChat,
  deleteGroup as deleteGroupOnServer,
  getCharacterSelector,
  getInputSettings,
  getMemorySelector,
  getMessageLocatorEntries,
  getMessages,
  getModelSelector,
  getTheme,
  listChats,
  renameGroup as renameGroupOnServer,
  reorderChats as reorderChatsOnServer,
  runManualConversationSummary as runManualConversationSummaryOnServer,
  runManualMemoryUpdate as runManualMemoryUpdateOnServer,
  selectModel as selectModelOnServer,
  selectMemoryProfile as selectMemoryProfileOnServer,
  selectChat as selectChatOnServer,
  setActivePrompt as setActivePromptOnServer,
  streamMessage,
  revealMessageWindow,
  toggleMessageFavorite as toggleMessageFavoriteOnServer,
  updateChat as updateChatOnServer,
  updateInputSettings as updateInputSettingsOnServer,
  uploadAttachment
} from '../util/chatApi';
import {
  clearStoredToken,
  readStoredToken,
  writeStoredToken
} from '../util/ConfigurationStateHolder';
import type {
  ChatStyle,
  ContextStatsSnapshot,
  HistoryDisplayMode,
  InputProcessingStage,
  InputStyle,
  PendingQueueMessageItem,
  WebActivePromptSnapshot,
  WebActivePromptTarget,
  WebBootstrapResponse,
  WebChatMessage,
  WebChatMessageLocatorPreview,
  WebChatReorderItem,
  WebCharacterSelectorResponse,
  WebChatSummary,
  WebDraftUploadItem,
  WebInputSettingsState,
  WebMemorySelectorState,
  WebModelSelectorState,
  WebSelectModelResponse,
  WebSendStatusNotice,
  WebThemeSnapshot,
  WebUploadedAttachment
} from '../util/chatTypes';
import {
  buildContextStats,
  buildVisibleChats,
  handleUnauthorizedError,
  normalizeError
} from './UiStateDelegate';

const INITIAL_MESSAGES_PAGE_SIZE = 24;
const HISTORY_DISPLAY_MODE_KEY = 'web_chat_history_display_mode';
const AUTO_SWITCH_CHARACTER_CARD_KEY = 'web_chat_auto_switch_character_card';
const AUTO_SWITCH_CHAT_ON_CHARACTER_SELECT_KEY = 'web_chat_auto_switch_chat_on_character_select';

function readStoredHistoryDisplayMode(): HistoryDisplayMode {
  if (typeof window === 'undefined') {
    return 'CURRENT_CHARACTER_ONLY';
  }
  const stored = window.localStorage.getItem(HISTORY_DISPLAY_MODE_KEY);
  return stored === 'BY_CHARACTER_CARD' ||
    stored === 'BY_FOLDER' ||
    stored === 'CURRENT_CHARACTER_ONLY'
    ? stored
    : 'CURRENT_CHARACTER_ONLY';
}

function readStoredBoolean(key: string, fallback = false) {
  if (typeof window === 'undefined') {
    return fallback;
  }
  const stored = window.localStorage.getItem(key);
  if (stored == null) {
    return fallback;
  }
  return stored === 'true';
}

function writeStoredValue(key: string, value: string) {
  if (typeof window !== 'undefined') {
    window.localStorage.setItem(key, value);
  }
}

function buildCreateChatBinding(activePrompt: WebActivePromptSnapshot | null) {
  if (!activePrompt) {
    return {
      character_card_name: null,
      character_group_id: null
    };
  }

  if (activePrompt.type === 'character_group') {
    return {
      character_card_name: null,
      character_group_id: activePrompt.id
    };
  }

  return {
    character_card_name: activePrompt.name,
    character_group_id: null
  };
}

function resolvePromptTargetForChat(
  chat: WebChatSummary,
  characterSelector: WebCharacterSelectorResponse | null
): WebActivePromptTarget | null {
  const groupId = normalizeBindingValue(chat.character_group_id);
  if (groupId) {
    return {
      type: 'character_group',
      id: groupId
    };
  }

  const characterCardName = normalizeBindingValue(chat.character_card_name);
  if (!characterCardName) {
    return null;
  }

  const card = characterSelector?.cards.find((item) => item.name === characterCardName);
  if (!card) {
    return null;
  }

  return {
    type: 'character_card',
    id: card.id
  };
}

function matchesPromptTarget(
  chat: WebChatSummary,
  target: WebActivePromptTarget,
  characterSelector: WebCharacterSelectorResponse | null
) {
  if (target.type === 'character_group') {
    return normalizeBindingValue(chat.character_group_id) === normalizeBindingValue(target.id);
  }

  const card = characterSelector?.cards.find((item) => item.id === target.id);
  if (!card) {
    return false;
  }
  return (
    !normalizeBindingValue(chat.character_group_id) &&
    normalizeBindingValue(chat.character_card_name) === normalizeBindingValue(card.name)
  );
}

function normalizeBindingValue(value?: string | null) {
  const normalized = value?.trim();
  return normalized ? normalized : null;
}

type DeleteReplacementTarget =
  | {
      kind: 'group';
      characterGroupId: string;
    }
  | {
      kind: 'card';
      characterCardName: string;
      includeUnboundChats: boolean;
    }
  | {
      kind: 'unbound';
    };

function resolveDeleteReplacementTarget(
  chat: WebChatSummary,
  activePrompt: WebActivePromptSnapshot | null
): DeleteReplacementTarget {
  const characterGroupId = normalizeBindingValue(chat.character_group_id);
  if (characterGroupId) {
    return {
      kind: 'group',
      characterGroupId
    };
  }

  const characterCardName = normalizeBindingValue(chat.character_card_name);
  if (characterCardName) {
    return {
      kind: 'card',
      characterCardName,
      includeUnboundChats: false
    };
  }

  if (activePrompt?.type === 'character_group') {
    const activeGroupId = normalizeBindingValue(activePrompt.id);
    if (activeGroupId) {
      return {
        kind: 'group',
        characterGroupId: activeGroupId
      };
    }
  }

  if (activePrompt?.type === 'character_card') {
    const activeCardName = normalizeBindingValue(activePrompt.name);
    if (activeCardName) {
      return {
        kind: 'card',
        characterCardName: activeCardName,
        includeUnboundChats: true
      };
    }
  }

  return {
    kind: 'unbound'
  };
}

function matchesDeleteReplacementTarget(
  chat: WebChatSummary,
  target: DeleteReplacementTarget
) {
  const characterGroupId = normalizeBindingValue(chat.character_group_id);
  const characterCardName = normalizeBindingValue(chat.character_card_name);

  if (target.kind === 'group') {
    return characterGroupId === target.characterGroupId;
  }

  if (target.kind === 'card') {
    if (characterGroupId) {
      return false;
    }
    if (target.includeUnboundChats) {
      return characterCardName === null || characterCardName === target.characterCardName;
    }
    return characterCardName === target.characterCardName;
  }

  return characterGroupId === null && characterCardName === null;
}

function buildCreateChatBindingFromDeleteTarget(target: DeleteReplacementTarget) {
  if (target.kind === 'group') {
    return {
      character_card_name: null,
      character_group_id: target.characterGroupId
    };
  }

  if (target.kind === 'card') {
    return {
      character_card_name: target.characterCardName,
      character_group_id: null
    };
  }

  return {
    character_card_name: null,
    character_group_id: null
  };
}

function formatOutgoingAttachments(uploads: WebUploadedAttachment[]) {
  return uploads.map((upload) => ({
    id: upload.attachment_id,
    file_name: upload.file_name,
    mime_type: upload.mime_type,
    file_size: upload.file_size
  }));
}

function uniqueUploadFileName(fileName: string, usedFileNames: Set<string>) {
  if (!usedFileNames.has(fileName)) {
    return fileName;
  }

  const dotIndex = fileName.lastIndexOf('.');
  const hasExtension = dotIndex > 0 && dotIndex < fileName.length - 1;
  const baseName = hasExtension ? fileName.slice(0, dotIndex) : fileName;
  const extension = hasExtension ? fileName.slice(dotIndex) : '';

  let index = 2;
  let candidate = `${baseName}_${index}${extension}`;
  while (usedFileNames.has(candidate)) {
    index += 1;
    candidate = `${baseName}_${index}${extension}`;
  }
  return candidate;
}

function makeUploadsFileNamesUnique(
  currentUploads: WebUploadedAttachment[],
  incomingUploads: WebUploadedAttachment[]
) {
  const usedFileNames = new Set(currentUploads.map((upload) => upload.file_name));
  return incomingUploads.map((upload) => {
    const uniqueFileName = uniqueUploadFileName(upload.file_name, usedFileNames);
    usedFileNames.add(uniqueFileName);
    if (uniqueFileName === upload.file_name) {
      return upload;
    }
    return {
      ...upload,
      file_name: uniqueFileName
    };
  });
}

/**
 * WEB-08：仅当最新页与当前已显示窗口存在真实交集时才拼接保留更早消息；
 * 若两段历史不相邻，直接采用权威的最新连续窗口，避免把中间几十条静默跳过且两头翻页都补不齐。
 */
function mergeLatestConversationPage(
  existingMessages: WebChatMessage[],
  latestMessages: WebChatMessage[]
): WebChatMessage[] {
  if (!latestMessages.length) {
    return existingMessages;
  }
  if (!existingMessages.length) {
    return latestMessages;
  }

  const latestIds = new Set(latestMessages.map((message) => message.id));
  const hasOverlap = existingMessages.some((message) => latestIds.has(message.id));
  if (!hasOverlap) {
    return latestMessages;
  }

  const oldestLatestTimestamp = latestMessages[0]?.timestamp ?? Number.NEGATIVE_INFINITY;
  const preservedOlderMessages = existingMessages.filter(
    (message) => !latestIds.has(message.id) && message.timestamp < oldestLatestTimestamp
  );
  return preservedOlderMessages.concat(latestMessages);
}

function prependOlderMessages(
  existingMessages: WebChatMessage[],
  olderMessages: WebChatMessage[]
) {
  if (!olderMessages.length) {
    return existingMessages;
  }

  const existingIds = new Set(existingMessages.map((message) => message.id));
  return olderMessages
    .filter((message) => !existingIds.has(message.id))
    .concat(existingMessages);
}

function appendNewerMessages(
  existingMessages: WebChatMessage[],
  newerMessages: WebChatMessage[]
) {
  if (!newerMessages.length) {
    return existingMessages;
  }

  const existingIds = new Set(existingMessages.map((message) => message.id));
  return existingMessages.concat(newerMessages.filter((message) => !existingIds.has(message.id)));
}

function matchesActivePromptTarget(
  activePrompt: WebActivePromptSnapshot | null | undefined,
  target: WebActivePromptTarget
) {
  if (!activePrompt) {
    return false;
  }
  return activePrompt.type === target.type && activePrompt.id === target.id;
}

function appendStreamingAssistantDelta(
  existingMessages: WebChatMessage[],
  assistantMessageId: string,
  delta: string,
  partialMessage?: WebChatMessage | null
) {
  let found = false;
  const nextMessages = existingMessages.map((message) => {
    if (message.id !== assistantMessageId) {
      return message;
    }

    found = true;
    const nextRaw = partialMessage?.content_raw ?? message.content_raw + delta;
    let nextBlocks = partialMessage?.content_blocks ?? message.content_blocks;
    // WEB-09：当结构化块末尾是工具或思考块而非 text 块时，安全追加尾部纯文本块（过滤明显未闭合协议前缀），
    // 保证工具结束后模型继续输出的正文立即可见；后续权威快照或终态到达时会整体替换，不会产生重复。
    if (!partialMessage && nextBlocks && nextBlocks.length > 0 && delta) {
      const last = nextBlocks[nextBlocks.length - 1];
      if (last && last.kind === 'text') {
        nextBlocks = [
          ...nextBlocks.slice(0, -1),
          {
            ...last,
            content: (last.content ?? '') + delta
          }
        ];
      } else if (!delta.trimStart().startsWith('<')) {
        nextBlocks = [
          ...nextBlocks,
          {
            kind: 'text',
            content: delta
          }
        ];
      }
    }
    return {
      ...message,
      ...(partialMessage
        ? {
            ...partialMessage,
            id: assistantMessageId
          }
        : {}),
      content_raw: nextRaw,
      content_blocks: nextBlocks,
      streaming: true
    };
  });

  if (found) {
    return nextMessages;
  }

  return nextMessages.concat({
    ...(partialMessage
      ? {
          ...partialMessage,
          id: assistantMessageId
        }
      : {
          id: assistantMessageId,
          sender: 'assistant' as const,
          content_raw: delta,
          timestamp: Date.now(),
          attachments: []
        }),
    streaming: true
  });
}

function finalizeStreamingAssistantMessage(
  existingMessages: WebChatMessage[],
  assistantMessageId: string,
  finalMessage?: WebChatMessage | null
) {
  let found = false;
  const nextMessages = existingMessages.map((message) => {
    if (message.id !== assistantMessageId) {
      return message;
    }

    found = true;
    return finalMessage
      ? {
          ...finalMessage,
          streaming: false
        }
      : {
          ...message,
          streaming: false
        };
  });

  if (found || !finalMessage) {
    return nextMessages;
  }

  return nextMessages.concat({
    ...finalMessage,
    streaming: false
  });
}

export interface ChatViewModelState {
  token: string;
  tokenDraft: string;
  boot: WebBootstrapResponse | null;
  theme: WebThemeSnapshot | null;
  characterSelector: WebCharacterSelectorResponse | null;
  characterSelectorOpen: boolean;
  characterSelectorLoading: boolean;
  modelSelector: WebModelSelectorState | null;
  modelSelectorLoading: boolean;
  chats: WebChatSummary[];
  visibleChats: WebChatSummary[];
  selectedChatId: string | null;
  selectedChat: WebChatSummary | null;
  messages: WebChatMessage[];
  messageInput: string;
  search: string;
  pendingUploads: WebUploadedAttachment[];
  draftUploads: WebDraftUploadItem[];
  pendingQueueMessages: PendingQueueMessageItem[];
  isPendingQueueExpanded: boolean;
  error: string | null;
  sendStatusNotice: WebSendStatusNotice | null;
  isConnecting: boolean;
  isBusy: boolean;
  isStreaming: boolean;
  activeStreamChatId: string | null;
  isCurrentChatStreaming: boolean;
  returnAnchorTimestamp: number | null;
  historyOpen: boolean;
  historyLoading: boolean;
  hasMoreHistoryBefore: boolean;
  hasMoreHistoryAfter: boolean;
  isLoadingHistoryBefore: boolean;
  isLoadingHistoryAfter: boolean;
  attachmentPanelOpen: boolean;
  inputProcessingStage: InputProcessingStage;
  activeChatStyle: ChatStyle;
  activeInputStyle: InputStyle;
  activeCharacterName: string;
  activeCharacterAvatarUrl?: string | null;
  showConnectionOverlay: boolean;
  activeStreamingCount: number;
  contextStats: ContextStatsSnapshot;
  autoScrollToBottom: boolean;
  historyDisplayMode: HistoryDisplayMode;
  autoSwitchCharacterCard: boolean;
  autoSwitchChatOnCharacterSelect: boolean;
  inputSettings: WebInputSettingsState | null;
  memorySelector: WebMemorySelectorState | null;
}

export interface ChatViewModelActions {
  setTokenDraft: (value: string) => void;
  submitToken: () => void;
  createConversation: (options?: { group?: string | null }) => Promise<void>;
  renameConversation: (chat: WebChatSummary, title: string) => Promise<void>;
  deleteConversation: (chat: WebChatSummary) => Promise<void>;
  selectChat: (chatId: string) => void;
  setMessageInput: (value: string) => void;
  setSearch: (value: string) => void;
  uploadFiles: (files: FileList | File[]) => Promise<void>;
  removePendingUpload: (attachmentOrLocalId: string) => void;
  retryPendingUpload: (localId: string) => Promise<void>;
  dismissSendStatusNotice: () => void;
  returnToPreviousAnchor: () => Promise<void>;
  sendMessage: () => Promise<void>;
  cancelCurrentMessage: () => void;
  setHistoryOpen: (value: boolean) => void;
  setCharacterSelectorOpen: (value: boolean) => void;
  switchActivePrompt: (target: WebActivePromptTarget) => Promise<void>;
  selectModelConfig: (
    configId: string,
    modelIndex: number,
    confirmCharacterCardSwitch?: boolean
  ) => Promise<WebSelectModelResponse | null>;
  loadOlderMessages: () => Promise<void>;
  loadNewerMessages: () => Promise<void>;
  showLatestMessages: () => Promise<void>;
  setAttachmentPanelOpen: (value: boolean) => void;
  queueDraftMessage: () => void;
  setPendingQueueExpanded: (value: boolean) => void;
  deletePendingQueueMessage: (id: number) => void;
  editPendingQueueMessage: (id: number, nextText: string) => void;
  sendPendingQueueMessage: (id: number) => Promise<void>;
  setAutoScrollToBottom: (value: boolean) => void;
  setHistoryDisplayMode: (value: HistoryDisplayMode) => void;
  setAutoSwitchCharacterCard: (value: boolean) => void;
  setAutoSwitchChatOnCharacterSelect: (value: boolean) => void;
  updateConversation: (
    chat: WebChatSummary,
    payload: {
      title?: string;
      group?: string | null;
      update_group?: boolean;
      locked?: boolean;
      update_locked?: boolean;
      character_card_name?: string | null;
      character_group_id?: string | null;
      update_binding?: boolean;
    }
  ) => Promise<WebChatSummary | null>;
  reorderConversations: (items: WebChatReorderItem[]) => Promise<void>;
  renameGroup: (oldName: string, newName: string, characterCardName?: string | null) => Promise<void>;
  deleteGroup: (
    groupName: string,
    deleteChats: boolean,
    characterCardName?: string | null
  ) => Promise<void>;
  updateInputSettings: (
    payload: Partial<{
      enable_thinking_mode: boolean;
      thinking_quality_level: number;
      enable_memory_auto_update: boolean;
      enable_auto_read: boolean;
      enable_max_context_mode: boolean;
      enable_tools: boolean;
      disable_stream_output: boolean;
      disable_user_preference_description: boolean;
      permission_level: string;
    }>
  ) => Promise<void>;
  selectMemoryProfile: (profileId: string) => Promise<void>;
  runManualMemoryUpdate: () => Promise<void>;
  runManualConversationSummary: () => Promise<void>;
  loadMessageLocatorEntries: (
    chatId: string,
    query?: string
  ) => Promise<WebChatMessageLocatorPreview[]>;
  revealMessageForCurrentChat: (targetTimestamp: number) => Promise<boolean>;
  toggleMessageFavorite: (timestamp: number, isFavorite: boolean) => Promise<void>;
}

export type ChatViewModel = ChatViewModelState & ChatViewModelActions;

export function useChatViewModel(): ChatViewModel {
  const [token, setToken] = useState<string>(() => readStoredToken());
  const [tokenDraft, setTokenDraft] = useState<string>(() => readStoredToken());
  const [boot, setBoot] = useState<WebBootstrapResponse | null>(null);
  const [theme, setTheme] = useState<WebThemeSnapshot | null>(null);
  const [characterSelector, setCharacterSelector] = useState<WebCharacterSelectorResponse | null>(null);
  const [characterSelectorOpen, setCharacterSelectorOpenState] = useState(false);
  const [characterSelectorLoading, setCharacterSelectorLoading] = useState(false);
  const [modelSelector, setModelSelector] = useState<WebModelSelectorState | null>(null);
  const [modelSelectorLoading, setModelSelectorLoading] = useState(false);
  const [chats, setChats] = useState<WebChatSummary[]>([]);
  const [selectedChatId, setSelectedChatId] = useState<string | null>(null);
  const [messages, setMessages] = useState<WebChatMessage[]>([]);
  const [messageInput, setMessageInput] = useState('');
  const [search, setSearch] = useState('');
  const [draftUploads, setDraftUploads] = useState<WebDraftUploadItem[]>([]);
  const [pendingQueueMessages, setPendingQueueMessages] = useState<PendingQueueMessageItem[]>([]);
  const [isPendingQueueExpanded, setPendingQueueExpanded] = useState(true);
  const [error, setError] = useState<string | null>(null);
  const [sendStatusNotice, setSendStatusNotice] = useState<WebSendStatusNotice | null>(null);
  const [isConnecting, setConnecting] = useState(Boolean(token));
  const [isBusy, setBusy] = useState(false);
  const [isStreaming, setStreaming] = useState(false);
  const [activeStreamChatId, setActiveStreamChatId] = useState<string | null>(null);
  const [returnAnchorTimestamp, setReturnAnchorTimestamp] = useState<number | null>(null);
  const [historyOpen, setHistoryOpenState] = useState(false);
  const [historyLoading, setHistoryLoading] = useState(false);
  const [historyLoaded, setHistoryLoaded] = useState(false);
  const [hasMoreHistoryBefore, setHasMoreHistoryBefore] = useState(false);
  const [hasMoreHistoryAfter, setHasMoreHistoryAfter] = useState(false);
  const [isLoadingHistoryBefore, setLoadingHistoryBefore] = useState(false);
  const [isLoadingHistoryAfter, setLoadingHistoryAfter] = useState(false);
  const [attachmentPanelOpen, setAttachmentPanelOpen] = useState(false);
  const [inputProcessingStage, setInputProcessingStage] = useState<InputProcessingStage>('idle');
  const [autoScrollToBottom, setAutoScrollToBottom] = useState(true);
  const [historyDisplayMode, setHistoryDisplayModeState] = useState<HistoryDisplayMode>(
    readStoredHistoryDisplayMode
  );
  const [autoSwitchCharacterCard, setAutoSwitchCharacterCardState] = useState(() =>
    readStoredBoolean(AUTO_SWITCH_CHARACTER_CARD_KEY, false)
  );
  const [autoSwitchChatOnCharacterSelect, setAutoSwitchChatOnCharacterSelectState] = useState(() =>
    readStoredBoolean(AUTO_SWITCH_CHAT_ON_CHARACTER_SELECT_KEY, false)
  );
  const [inputSettings, setInputSettings] = useState<WebInputSettingsState | null>(null);
  const [memorySelector, setMemorySelector] = useState<WebMemorySelectorState | null>(null);
  const streamAbortRef = useRef<AbortController | null>(null);
  const bootstrapAbortRef = useRef<AbortController | null>(null);
  const conversationAbortRef = useRef<AbortController | null>(null);
  const bootstrapGenRef = useRef(0);
  const conversationGenRef = useRef(0);
  const paginationGenRef = useRef(0);
  const newerPaginationGenRef = useRef(0);
  const sendGenRef = useRef(0);
  const uploadGenRef = useRef(0);
  const promptSyncGenRef = useRef(0);
  const tokenRef = useRef(token);
  tokenRef.current = token;
  const queueIdRef = useRef(1);
  const uploadLocalIdRef = useRef(1);
  const skipNextConversationLoadRef = useRef(false);
  const selectedChatIdRef = useRef<string | null>(null);
  const isStreamingRef = useRef(false);
  isStreamingRef.current = isStreaming;
  const activeStreamChatIdRef = useRef<string | null>(null);
  activeStreamChatIdRef.current = activeStreamChatId;
  const messageInputRef = useRef('');
  const draftUploadsRef = useRef<WebDraftUploadItem[]>([]);
  draftUploadsRef.current = draftUploads;
  const pendingQueueRef = useRef<PendingQueueMessageItem[]>([]);
  pendingQueueRef.current = pendingQueueMessages;

  // WEB-02：正文、附件上传项与待发送队列统一按会话草稿桶隔离，切换会话原子保存和恢复。
  type ChatComposerDraft = {
    text: string;
    uploads: WebDraftUploadItem[];
    queue: PendingQueueMessageItem[];
  };
  const NEW_CHAT_DRAFT_KEY = '__new_chat__';
  const draftsByChatKeyRef = useRef<Record<string, ChatComposerDraft>>({});

  function draftKeyFor(chatId: string | null): string {
    return chatId ?? NEW_CHAT_DRAFT_KEY;
  }

  function readDraftBucket(chatId: string | null): ChatComposerDraft {
    const key = draftKeyFor(chatId);
    const existing = draftsByChatKeyRef.current[key];
    if (existing) {
      return existing;
    }
    return { text: '', uploads: [], queue: [] };
  }

  function writeDraftBucket(chatId: string | null, nextDraft: ChatComposerDraft) {
    const key = draftKeyFor(chatId);
    if (
      nextDraft.text.length === 0 &&
      nextDraft.uploads.length === 0 &&
      nextDraft.queue.length === 0
    ) {
      delete draftsByChatKeyRef.current[key];
    } else {
      draftsByChatKeyRef.current[key] = nextDraft;
    }
    if (draftKeyFor(selectedChatIdRef.current) === key) {
      messageInputRef.current = nextDraft.text;
      draftUploadsRef.current = nextDraft.uploads;
      pendingQueueRef.current = nextDraft.queue;
      setMessageInput(nextDraft.text);
      setDraftUploads(nextDraft.uploads);
      setPendingQueueMessages(nextDraft.queue);
    }
  }

  function mutateDraftBucket(
    chatId: string | null,
    updater: (current: ChatComposerDraft) => ChatComposerDraft
  ) {
    const current = readDraftBucket(chatId);
    const next = updater(current);
    writeDraftBucket(chatId, next);
  }

  function clearMessageDraft(chatId: string | null) {
    if (chatId != null) {
      delete draftsByChatKeyRef.current[chatId];
    }
  }

  function updateMessageInput(value: string) {
    mutateDraftBucket(selectedChatIdRef.current, (current) => ({
      ...current,
      text: value
    }));
  }

  function activateChat(chatId: string | null, saveCurrentDraft = true) {
    const previousChatId = selectedChatIdRef.current;
    if (previousChatId === chatId) {
      setSelectedChatId(chatId);
      return;
    }

    if (saveCurrentDraft) {
      writeDraftBucket(previousChatId, {
        text: messageInputRef.current,
        uploads: draftUploadsRef.current,
        queue: pendingQueueRef.current
      });
    }

    selectedChatIdRef.current = chatId;
    // WEB-07：切换会话时立即推进代际并显式复位两个方向的分页加载标志，避免旧请求被作废后按钮永久卡死。
    paginationGenRef.current += 1;
    newerPaginationGenRef.current += 1;
    promptSyncGenRef.current += 1;
    setLoadingHistoryBefore(false);
    setLoadingHistoryAfter(false);
    setReturnAnchorTimestamp(null);
    setSelectedChatId(chatId);
    const nextDraft = readDraftBucket(chatId);
    messageInputRef.current = nextDraft.text;
    draftUploadsRef.current = nextDraft.uploads;
    pendingQueueRef.current = nextDraft.queue;
    setMessageInput(nextDraft.text);
    setDraftUploads(nextDraft.uploads);
    setPendingQueueMessages(nextDraft.queue);
  }

  function resetChatDrafts() {
    draftsByChatKeyRef.current = {};
    selectedChatIdRef.current = null;
    paginationGenRef.current += 1;
    newerPaginationGenRef.current += 1;
    promptSyncGenRef.current += 1;
    setLoadingHistoryBefore(false);
    setLoadingHistoryAfter(false);
    setReturnAnchorTimestamp(null);
    messageInputRef.current = '';
    draftUploadsRef.current = [];
    pendingQueueRef.current = [];
    setSelectedChatId(null);
    setMessageInput('');
    setDraftUploads([]);
    setPendingQueueMessages([]);
  }

  function isAbortError(error: unknown): boolean {
    return error instanceof DOMException && error.name === 'AbortError';
  }

  function handleApiFailure(loadError: unknown, expectedToken?: string) {
    if (isAbortError(loadError)) {
      return;
    }
    if (expectedToken !== undefined && tokenRef.current !== expectedToken) {
      return;
    }
    if (handleUnauthorizedError(loadError, () => setToken(''))) {
      setTokenDraft('');
      clearStoredToken();
    }
    setError(normalizeError(loadError));
  }

  async function refreshCharacterSelector(currentToken: string) {
    setCharacterSelectorLoading(true);
    try {
      const selectorData = await getCharacterSelector(currentToken);
      setCharacterSelector(selectorData);
    } finally {
      setCharacterSelectorLoading(false);
    }
  }

  async function refreshModelSelector(currentToken: string) {
    setModelSelectorLoading(true);
    try {
      const selectorData = await getModelSelector(currentToken);
      setModelSelector(selectorData);
      return selectorData;
    } finally {
      setModelSelectorLoading(false);
    }
  }

  async function refreshMemorySelector(currentToken: string) {
    const selectorData = await getMemorySelector(currentToken);
    setMemorySelector(selectorData);
    return selectorData;
  }

  async function refreshChats(currentToken: string) {
    const chatList = await listChats(currentToken);
    setChats(chatList);
    setHistoryLoaded(true);
    return chatList;
  }

  async function ensureChatsLoaded(currentToken: string, force = false) {
    if (historyLoading || (!force && historyLoaded)) {
      return;
    }

    setHistoryLoading(true);
    try {
      await refreshChats(currentToken);
    } finally {
      setHistoryLoading(false);
    }
  }

  async function loadBootstrap(currentToken: string, preferredChatId?: string | null) {
    bootstrapAbortRef.current?.abort();
    const controller = new AbortController();
    bootstrapAbortRef.current = controller;
    const requestGen = ++bootstrapGenRef.current;

    setConnecting(true);
    setInputProcessingStage('connecting');

    try {
      const [bootData, selectorData, modelSelectorData, inputSettingsData, memorySelectorData] =
        await Promise.all([
        bootstrap(currentToken, controller.signal),
        getCharacterSelector(currentToken),
        getModelSelector(currentToken),
        getInputSettings(currentToken),
        getMemorySelector(currentToken)
      ]);
      if (bootstrapGenRef.current !== requestGen || tokenRef.current !== currentToken) {
        return;
      }
      setBoot(bootData);
      setCharacterSelector(selectorData);
      setModelSelector(modelSelectorData);
      setInputSettings(inputSettingsData);
      setMemorySelector(memorySelectorData);
      const nextChatId = preferredChatId ?? bootData.current_chat_id ?? null;
      activateChat(nextChatId);
      if (!nextChatId) {
        setTheme(null);
        setMessages([]);
        setHasMoreHistoryBefore(false);
        setHasMoreHistoryAfter(false);
      }
      setError(null);
    } finally {
      if (bootstrapGenRef.current === requestGen && tokenRef.current === currentToken) {
        setConnecting(false);
        setInputProcessingStage(isStreaming ? 'streaming' : 'idle');
      }
    }
  }

  async function loadConversation(
    currentToken: string,
    chatId: string,
    mode: 'replace' | 'merge-latest' | 'replace-latest' = 'replace',
    preserveErrorBanner = false
  ) {
    conversationAbortRef.current?.abort();
    const controller = new AbortController();
    conversationAbortRef.current = controller;
    const requestGen = ++conversationGenRef.current;

    setConnecting(true);
    setInputProcessingStage((currentStage) => (isStreamingRef.current ? currentStage : 'connecting'));

    try {
      if (mode === 'replace') {
        // BRIDGE-01：显式将“切换聊天时同步角色卡”开关传给服务端，由服务端原子执行，避免竞态二次写入。
        await selectChatOnServer(currentToken, chatId, {
          syncActivePrompt: autoSwitchCharacterCard
        });
      }
      if (
        conversationGenRef.current !== requestGen ||
        tokenRef.current !== currentToken ||
        selectedChatIdRef.current !== chatId
      ) {
        return;
      }
      const [themeData, messagePage, selectorData, modelSelectorData, inputSettingsData] =
        await Promise.all([
        getTheme(currentToken, chatId, controller.signal),
        getMessages(currentToken, chatId, { limit: INITIAL_MESSAGES_PAGE_SIZE }),
        getCharacterSelector(currentToken),
        getModelSelector(currentToken),
        getInputSettings(currentToken)
      ]);
      if (
        conversationGenRef.current !== requestGen ||
        tokenRef.current !== currentToken ||
        selectedChatIdRef.current !== chatId
      ) {
        return;
      }
      setTheme(themeData);
      setCharacterSelector(selectorData);
      setModelSelector(modelSelectorData);
      setInputSettings(inputSettingsData);
      setMessages((currentMessages) =>
        mode === 'merge-latest'
          ? mergeLatestConversationPage(currentMessages, messagePage.messages)
          : messagePage.messages
      );
      setHasMoreHistoryBefore(messagePage.has_more_before);
      setHasMoreHistoryAfter(messagePage.has_more_after);
      if (!preserveErrorBanner) {
        setError(null);
      }
    } finally {
      if (
        conversationGenRef.current === requestGen &&
        tokenRef.current === currentToken &&
        selectedChatIdRef.current === chatId
      ) {
        setConnecting(false);
        setInputProcessingStage(isStreamingRef.current ? 'streaming' : 'idle');
      }
    }
  }

  useEffect(() => {
    bootstrapAbortRef.current?.abort();
    conversationAbortRef.current?.abort();
    streamAbortRef.current?.abort();
    bootstrapGenRef.current += 1;
    conversationGenRef.current += 1;
    paginationGenRef.current += 1;
    newerPaginationGenRef.current += 1;
    sendGenRef.current += 1;
    uploadGenRef.current += 1;
    promptSyncGenRef.current += 1;

    if (!token) {
      setBoot(null);
      setTheme(null);
      setCharacterSelector(null);
      setCharacterSelectorOpenState(false);
      setCharacterSelectorLoading(false);
      setModelSelector(null);
      setModelSelectorLoading(false);
      setChats([]);
      resetChatDrafts();
      setMessages([]);
      setSendStatusNotice(null);
      setActiveStreamChatId(null);
      setStreaming(false);
      setConnecting(false);
      setHistoryLoaded(false);
      setHistoryLoading(false);
      setHasMoreHistoryBefore(false);
      setHasMoreHistoryAfter(false);
      setLoadingHistoryBefore(false);
      setLoadingHistoryAfter(false);
      setInputSettings(null);
      setInputProcessingStage('idle');
      return;
    }

    const activeToken = token;
    void loadBootstrap(activeToken).catch((loadError: unknown) => {
      handleApiFailure(loadError, activeToken);
    });

    return () => {
      bootstrapAbortRef.current?.abort();
    };
  }, [token]);

  useEffect(() => {
    if (!token || !selectedChatId) {
      return;
    }
    if (skipNextConversationLoadRef.current) {
      skipNextConversationLoadRef.current = false;
      return;
    }

    const activeToken = token;
    const activeChatId = selectedChatId;
    void loadConversation(activeToken, activeChatId).catch((loadError: unknown) => {
      if (selectedChatIdRef.current !== activeChatId) {
        return;
      }
      handleApiFailure(loadError, activeToken);
    });

    return () => {
      conversationAbortRef.current?.abort();
    };
  }, [selectedChatId, token]);

  async function loadOlderMessages() {
    if (!token || !selectedChatId || !hasMoreHistoryBefore || isLoadingHistoryBefore) {
      return;
    }

    const oldestTimestamp = messages[0]?.timestamp;
    if (!oldestTimestamp) {
      return;
    }

    const activeToken = token;
    const activeChatId = selectedChatId;
    const pageGen = ++paginationGenRef.current;
    newerPaginationGenRef.current += 1;
    setLoadingHistoryAfter(false);
    setLoadingHistoryBefore(true);
    try {
      const page = await getMessages(activeToken, activeChatId, {
        beforeTimestamp: oldestTimestamp,
        limit: INITIAL_MESSAGES_PAGE_SIZE
      });
      if (
        paginationGenRef.current !== pageGen ||
        tokenRef.current !== activeToken ||
        selectedChatIdRef.current !== activeChatId
      ) {
        return;
      }
      setMessages((currentMessages) => prependOlderMessages(currentMessages, page.messages));
      setHasMoreHistoryBefore(page.has_more_before);
      setHasMoreHistoryAfter(page.has_more_after);
    } catch (loadError: unknown) {
      handleApiFailure(loadError, activeToken);
    } finally {
      if (paginationGenRef.current === pageGen) {
        setLoadingHistoryBefore(false);
      }
    }
  }

  async function loadNewerMessages() {
    if (!token || !selectedChatId || !hasMoreHistoryAfter || isLoadingHistoryAfter) {
      return;
    }

    const newestTimestamp = messages[messages.length - 1]?.timestamp;
    if (!newestTimestamp) {
      return;
    }

    const activeToken = token;
    const activeChatId = selectedChatId;
    const pageGen = ++newerPaginationGenRef.current;
    paginationGenRef.current += 1;
    setLoadingHistoryBefore(false);
    setLoadingHistoryAfter(true);
    try {
      const page = await getMessages(activeToken, activeChatId, {
        afterTimestamp: newestTimestamp,
        limit: INITIAL_MESSAGES_PAGE_SIZE
      });
      if (
        newerPaginationGenRef.current !== pageGen ||
        tokenRef.current !== activeToken ||
        selectedChatIdRef.current !== activeChatId
      ) {
        return;
      }
      setMessages((currentMessages) => appendNewerMessages(currentMessages, page.messages));
      setHasMoreHistoryBefore(page.has_more_before);
      setHasMoreHistoryAfter(page.has_more_after);
    } catch (loadError: unknown) {
      handleApiFailure(loadError, activeToken);
    } finally {
      if (newerPaginationGenRef.current === pageGen) {
        setLoadingHistoryAfter(false);
      }
    }
  }

  async function showLatestMessages() {
    if (!token || !selectedChatId) {
      return;
    }
    // WEB-08：从早期历史锚点跳到最新时采用独立连续最新窗口，并记住原定位时间戳便于一键返回。
    if (hasMoreHistoryAfter && messages.length > 0) {
      const anchor = messages[Math.floor(messages.length / 2)]?.timestamp ?? messages[0]?.timestamp ?? null;
      setReturnAnchorTimestamp(anchor);
    }
    await loadConversation(token, selectedChatId, 'replace-latest');
    setAutoScrollToBottom(true);
  }

  async function returnToPreviousAnchor() {
    if (returnAnchorTimestamp === null) {
      return;
    }
    const target = returnAnchorTimestamp;
    setReturnAnchorTimestamp(null);
    await revealMessageForCurrentChat(target);
  }

  function shouldConfirmContextLimit(outgoingText: string, attachmentCount = 0) {
    if (!inputSettings || inputSettings.max_window_tokens <= 0) {
      return true;
    }
    const stats = buildContextStats(messages, outgoingText, inputSettings, attachmentCount);
    if (!stats.isOverLimit) {
      return true;
    }
    if (typeof window === 'undefined') {
      return true;
    }
    const attachmentHint = stats.hasUnmeasuredAttachments ? '（另含尚未计入的附件用量）' : '';
    return window.confirm(
      `当前消息估算已超上下文上限（已用 ${stats.usedContextValue} + 本次约 ${stats.draftEstimatedValue} / 上限 ${stats.maxValue}，${stats.percent}%）${attachmentHint}。仍要发送吗？`
    );
  }

  async function syncActivePromptForChat(currentToken: string, chat: WebChatSummary) {
    if (!autoSwitchCharacterCard) {
      return;
    }

    const target = resolvePromptTargetForChat(chat, characterSelector);
    if (!target || matchesActivePromptTarget(characterSelector?.active_prompt, target)) {
      return;
    }

    const syncGen = ++promptSyncGenRef.current;
    const selectorData = await setActivePromptOnServer(currentToken, target);
    if (promptSyncGenRef.current !== syncGen || tokenRef.current !== currentToken) {
      return;
    }
    setCharacterSelector(selectorData);
    await refreshModelSelector(currentToken);

    if (
      promptSyncGenRef.current === syncGen &&
      tokenRef.current === currentToken &&
      selectedChatIdRef.current === chat.id
    ) {
      const themeData = await getTheme(currentToken, chat.id);
      if (
        promptSyncGenRef.current === syncGen &&
        tokenRef.current === currentToken &&
        selectedChatIdRef.current === chat.id
      ) {
        setTheme(themeData);
      }
    }
  }

  function selectChatForPrompt(
    target: WebActivePromptTarget,
    selectorData: WebCharacterSelectorResponse | null
  ) {
    const matchedChat = chats.find((chat) => matchesPromptTarget(chat, target, selectorData));
    if (!matchedChat || matchedChat.id === selectedChatId) {
      return false;
    }

    setMessages([]);
    setTheme(null);
    setHasMoreHistoryBefore(false);
    setHasMoreHistoryAfter(false);
    setAutoScrollToBottom(true);
    activateChat(matchedChat.id);
    return true;
  }

  type PreparedSendResult = 'accepted' | 'rejected' | 'unknown' | 'aborted';

  async function sendPreparedMessage(
    text: string,
    uploadsSnapshot: WebUploadedAttachment[],
    options?: {
      onAccepted?: () => void;
      onRejected?: (reason: string, expiredIds: string[]) => void;
      onUnknown?: (reason: string) => void;
      explicitTargetChatId?: string | null;
    }
  ): Promise<PreparedSendResult> {
    if (!token || isStreamingRef.current || (!text.trim() && uploadsSnapshot.length === 0)) {
      return 'rejected';
    }
    const activeToken = token;
    const sendGen = ++sendGenRef.current;
    const abortController = new AbortController();
    // WEB-04：早于首次异步操作（包括 createChat）登记 AbortController 与归属会话，确保创建阶段也能立即停止。
    streamAbortRef.current = abortController;
    let targetChatId =
      options?.explicitTargetChatId !== undefined
        ? options.explicitTargetChatId
        : selectedChatIdRef.current;
    setActiveStreamChatId(targetChatId);
    setBusy(true);
    setStreaming(true);
    setError(null);
    setSendStatusNotice(null);
    setInputProcessingStage('streaming');

    let serverAccepted = false;
    let explicitServerError: string | null = null;
    let unknownOutcomeError: string | null = null;
    let expiredIdsFromError: string[] = [];
    let optimisticUserId: string | null = null;
    let optimisticAssistantId: string | null = null;

    try {
      if (!targetChatId) {
        const chat = await createChat(
          activeToken,
          {
            ...buildCreateChatBinding(characterSelector?.active_prompt ?? null),
            set_current: true,
            sync_active_prompt: autoSwitchCharacterCard
          },
          abortController.signal
        );
        if (
          abortController.signal.aborted ||
          sendGenRef.current !== sendGen ||
          tokenRef.current !== activeToken
        ) {
          return 'aborted';
        }
        // 将未建聊草稿桶迁移到新创建的会话 ID。
        const newDraft = readDraftBucket(null);
        delete draftsByChatKeyRef.current[NEW_CHAT_DRAFT_KEY];
        targetChatId = chat.id;
        setActiveStreamChatId(chat.id);
        skipNextConversationLoadRef.current = true;
        activateChat(chat.id, false);
        writeDraftBucket(chat.id, newDraft);
        if (historyLoaded) {
          setChats((currentChats) => [chat, ...currentChats.filter((item) => item.id !== chat.id)]);
        }
      }

      if (!targetChatId) {
        throw new Error('无法创建会话');
      }

      const nowMs = Date.now();
      optimisticUserId = `local-user-${nowMs}-${sendGen}`;
      optimisticAssistantId = `local-assistant-${nowMs + 1}-${sendGen}`;
      const optimisticUserMessage: WebChatMessage = {
        id: optimisticUserId,
        sender: 'user',
        content_raw: text.trim(),
        display_content: text.trim(),
        timestamp: nowMs,
        attachments: formatOutgoingAttachments(uploadsSnapshot)
      };

      const optimisticAssistantMessage: WebChatMessage = {
        id: optimisticAssistantId,
        sender: 'assistant',
        content_raw: '',
        timestamp: nowMs + 1,
        attachments: [],
        streaming: true
      };

      if (selectedChatIdRef.current === targetChatId) {
        setMessages((currentMessages) =>
          currentMessages.concat(optimisticUserMessage, optimisticAssistantMessage)
        );
        setAutoScrollToBottom(true);
      }

      const boundTargetChatId = targetChatId;
      const boundUserId = optimisticUserId;
      const boundAssistantId = optimisticAssistantId;

      await streamMessage(
        activeToken,
        boundTargetChatId,
        {
          message: text,
          attachment_ids: uploadsSnapshot.map((item) => item.attachment_id),
          return_tool_status: true
        },
        {
          onEvent: (event) => {
            if (sendGenRef.current !== sendGen || tokenRef.current !== activeToken) {
              return;
            }
            if (event.event === 'start' || event.event === 'user_message') {
              if (!serverAccepted) {
                serverAccepted = true;
                options?.onAccepted?.();
              }
            }
            if (selectedChatIdRef.current !== boundTargetChatId) {
              return;
            }
            if (event.event === 'user_message' && event.message) {
              setMessages((currentMessages) =>
                currentMessages.map((item) =>
                  item.id === boundUserId ? event.message ?? item : item
                )
              );
            }

            if (event.event === 'assistant_delta') {
              setMessages((currentMessages) =>
                appendStreamingAssistantDelta(
                  currentMessages,
                  boundAssistantId,
                  event.delta ?? '',
                  event.message
                )
              );
            }

            if (event.event === 'assistant_done') {
              if (!serverAccepted) {
                serverAccepted = true;
                options?.onAccepted?.();
              }
              setMessages((currentMessages) =>
                finalizeStreamingAssistantMessage(
                  currentMessages,
                  boundAssistantId,
                  event.message
                )
              );
            }

            if (event.event === 'error' && event.error) {
              explicitServerError = event.error;
              if (!serverAccepted) {
                // WEB-03：明确未受理时移除乐观气泡，避免空会话里残留假已发气泡。
                setMessages((currentMessages) =>
                  currentMessages.filter(
                    (item) => item.id !== boundUserId && item.id !== boundAssistantId
                  )
                );
              } else {
                setMessages((currentMessages) =>
                  finalizeStreamingAssistantMessage(currentMessages, boundAssistantId)
                );
              }
            }
          }
        },
        abortController.signal
      );

      if (explicitServerError !== null) {
        if (!serverAccepted) {
          options?.onRejected?.(explicitServerError, []);
          setSendStatusNotice({
            kind: 'rejected',
            message: `未发送，内容已保留：${explicitServerError}`,
            chatId: targetChatId
          });
          return 'rejected';
        }
        setSendStatusNotice({
          kind: 'unknown',
          message: `发送中发生错误：${explicitServerError}`,
          chatId: targetChatId
        });
        return 'unknown';
      }

      return 'accepted';
    } catch (sendError: unknown) {
      if (isAbortError(sendError)) {
        if (!serverAccepted && optimisticUserId !== null && optimisticAssistantId !== null) {
          const rmUser = optimisticUserId;
          const rmAssistant = optimisticAssistantId;
          setMessages((currentMessages) =>
            currentMessages.filter((item) => item.id !== rmUser && item.id !== rmAssistant)
          );
        }
        return 'aborted';
      }

      if (sendGenRef.current === sendGen) {
        const messageText = normalizeError(sendError);
        if (sendError instanceof StreamInterruptedError || serverAccepted) {
          unknownOutcomeError = messageText;
          options?.onUnknown?.(messageText);
          setSendStatusNotice({
            kind: 'unknown',
            message: `连接已断开，发送结果待确认：${messageText}`,
            chatId: targetChatId
          });
          return 'unknown';
        }
        if (sendError instanceof ApiError) {
          expiredIdsFromError = sendError.expiredAttachmentIds;
        }
        explicitServerError = messageText;
        if (optimisticUserId !== null && optimisticAssistantId !== null) {
          const rmUser = optimisticUserId;
          const rmAssistant = optimisticAssistantId;
          setMessages((currentMessages) =>
            currentMessages.filter((item) => item.id !== rmUser && item.id !== rmAssistant)
          );
        }
        options?.onRejected?.(messageText, expiredIdsFromError);
        setSendStatusNotice({
          kind: 'rejected',
          message: `未发送，内容已保留：${messageText}`,
          chatId: targetChatId
        });
        handleApiFailure(sendError, activeToken);
        return 'rejected';
      }
      return 'aborted';
    } finally {
      if (streamAbortRef.current === abortController) {
        streamAbortRef.current = null;
      }
      if (sendGenRef.current === sendGen) {
        setBusy(false);
        setStreaming(false);
        setActiveStreamChatId(null);
        setInputProcessingStage('idle');
        setAttachmentPanelOpen(false);
        const keepErrorBanner = explicitServerError !== null || unknownOutcomeError !== null;
        if (
          activeToken &&
          targetChatId &&
          tokenRef.current === activeToken &&
          selectedChatIdRef.current === targetChatId &&
          (serverAccepted || unknownOutcomeError !== null)
        ) {
          // WEB-03：刷新状态与发送状态独立，保留发送失败/待确认横幅，不被刷新成功静默抹掉。
          await loadConversation(activeToken, targetChatId, 'merge-latest', keepErrorBanner).catch(
            (refreshError: unknown) => {
              handleApiFailure(refreshError, activeToken);
            }
          );
          if (historyLoaded && tokenRef.current === activeToken) {
            await ensureChatsLoaded(activeToken, true);
          }
        }
      }
    }
  }

  function submitToken() {
    const normalizedToken = tokenDraft.trim();
    if (!normalizedToken) {
      setError('请输入 Bearer Token');
      return;
    }

    writeStoredToken(normalizedToken);
    setToken(normalizedToken);
    setError(null);
  }

  async function createConversation(options?: { group?: string | null }) {
    if (!token) {
      return;
    }
    setBusy(true);

    const activeToken = token;
    try {
      const chat = await createChat(activeToken, {
        group: options?.group ?? null,
        ...buildCreateChatBinding(characterSelector?.active_prompt ?? null),
        set_current: true
      });
      if (tokenRef.current !== activeToken) {
        return;
      }
      if (historyLoaded) {
        await ensureChatsLoaded(activeToken, true);
      }
      if (tokenRef.current !== activeToken) {
        return;
      }
      setMessages([]);
      setTheme(null);
      setHasMoreHistoryBefore(false);
      setHasMoreHistoryAfter(false);
      activateChat(chat.id);
      setHistoryOpenState(false);
    } catch (actionError: unknown) {
      handleApiFailure(actionError, activeToken);
    } finally {
      setBusy(false);
    }
  }

  async function renameConversation(chat: WebChatSummary, title: string) {
    if (!token) {
      return;
    }

    const activeToken = token;
    const nextTitle = title.trim();
    if (!nextTitle || nextTitle === chat.title) {
      return;
    }

    try {
      await updateConversation(chat, {
        title: nextTitle
      });
    } catch (actionError: unknown) {
      handleApiFailure(actionError, activeToken);
    }
  }

  async function deleteConversation(chat: WebChatSummary) {
    if (!token) {
      return;
    }

    const activeToken = token;
    try {
      const isDeletingSelectedChat = selectedChatId === chat.id;
      const deleteReplacementTarget = resolveDeleteReplacementTarget(
        chat,
        characterSelector?.active_prompt ?? null
      );
      await deleteChat(activeToken, chat.id);
      if (tokenRef.current !== activeToken) {
        return;
      }
      clearMessageDraft(chat.id);
      setChats((currentChats) => currentChats.filter((item) => item.id !== chat.id));
      const nextChats = await refreshChats(activeToken);
      if (tokenRef.current !== activeToken) {
        return;
      }
      const fallbackId = nextChats[0]?.id ?? null;
      const hasSelectedChat = selectedChatId
        ? nextChats.some((item) => item.id === selectedChatId)
        : false;
      if (isDeletingSelectedChat) {
        const replacementChat =
          nextChats.find((item) => matchesDeleteReplacementTarget(item, deleteReplacementTarget)) ??
          null;

        setMessages([]);
        setTheme(null);
        setHasMoreHistoryBefore(false);
        setHasMoreHistoryAfter(false);
        setAutoScrollToBottom(true);

        if (replacementChat) {
          activateChat(replacementChat.id, false);
          return;
        }

        const createdChat = await createChat(token, {
          ...buildCreateChatBindingFromDeleteTarget(deleteReplacementTarget),
          set_current: true
        });
        const refreshedChats = await refreshChats(token);
        const nextSelectedChat =
          refreshedChats.find((item) => item.id === createdChat.id) ?? createdChat;
        activateChat(nextSelectedChat.id, false);
        return;
      }

      if (!hasSelectedChat) {
        setMessages([]);
        setTheme(null);
        setHasMoreHistoryBefore(false);
        setHasMoreHistoryAfter(false);
        setAutoScrollToBottom(true);
        activateChat(fallbackId, false);
      }
    } catch (actionError: unknown) {
      handleApiFailure(actionError, activeToken);
    }
  }

  function selectChat(chatId: string) {
    if (chatId === selectedChatId) {
      setHistoryOpenState(false);
      return;
    }

    setMessages([]);
    setTheme(null);
    setHasMoreHistoryBefore(false);
    setHasMoreHistoryAfter(false);
    setHistoryOpenState(false);
    setAutoScrollToBottom(true);
    // BRIDGE-01：不再另发竞态 syncActivePromptForChat，由 loadConversation -> selectChatOnServer 单请求原子同步。
    activateChat(chatId);
  }

  /** WEB-05：选中文件立即写入原会话草稿并逐个上传更新状态，不因单个失败丢失其他成功文件，也不跨会话漂移。 */
  async function uploadSingleDraftItem(
    activeToken: string,
    originChatId: string | null,
    localId: string,
    file: File
  ) {
    try {
      const result = await uploadAttachment(activeToken, file);
      if (tokenRef.current !== activeToken) {
        return;
      }
      mutateDraftBucket(originChatId, (current) => {
        const usedNames = new Set(
          current.uploads
            .filter((item) => item.localId !== localId && item.status === 'ready')
            .map((item) => item.fileName)
        );
        const dedupedName = uniqueUploadFileName(result.file_name, usedNames);
        return {
          ...current,
          uploads: current.uploads.map((item) =>
            item.localId === localId
              ? {
                  ...item,
                  status: 'ready',
                  fileName: dedupedName,
                  mimeType: result.mime_type,
                  fileSize: result.file_size,
                  attachmentId: result.attachment_id,
                  expiresAt: result.expires_at ?? null,
                  error: undefined
                }
              : item
          )
        };
      });
    } catch (uploadError: unknown) {
      if (tokenRef.current !== activeToken) {
        return;
      }
      const errText = normalizeError(uploadError);
      console.error('Web attachment upload failed:', errText);
      mutateDraftBucket(originChatId, (current) => ({
        ...current,
        uploads: current.uploads.map((item) =>
          item.localId === localId
            ? {
                ...item,
                status: 'failed',
                error: errText
              }
            : item
        )
      }));
      handleApiFailure(uploadError, activeToken);
    }
  }

  async function uploadFiles(files: FileList | File[]) {
    if (!token) {
      return;
    }

    const normalizedFiles = Array.from(files);
    if (!normalizedFiles.length) {
      return;
    }

    const activeToken = token;
    const originChatId = selectedChatIdRef.current;
    const batchItems: WebDraftUploadItem[] = normalizedFiles.map((file) => {
      const localId = `upload-${uploadLocalIdRef.current++}-${Date.now()}`;
      return {
        localId,
        status: 'uploading',
        fileName: file.name,
        mimeType: file.type || 'application/octet-stream',
        fileSize: file.size,
        sourceFile: file
      };
    });

    mutateDraftBucket(originChatId, (current) => ({
      ...current,
      uploads: current.uploads.concat(batchItems)
    }));
    setAttachmentPanelOpen(false);
    setBusy(true);
    if (!isStreamingRef.current) {
      setInputProcessingStage('uploading');
    }

    try {
      for (const item of batchItems) {
        if (tokenRef.current !== activeToken) {
          return;
        }
        if (item.sourceFile) {
          await uploadSingleDraftItem(activeToken, originChatId, item.localId, item.sourceFile);
        }
      }
    } finally {
      if (tokenRef.current === activeToken) {
        const stillUploading = Object.values(draftsByChatKeyRef.current).some((draft) =>
          draft.uploads.some((item) => item.status === 'uploading')
        );
        if (!stillUploading) {
          setBusy(false);
          setInputProcessingStage(isStreamingRef.current ? 'streaming' : 'idle');
        }
      }
    }
  }

  async function retryPendingUpload(localId: string) {
    if (!token) {
      return;
    }
    const originChatId = selectedChatIdRef.current;
    const target = readDraftBucket(originChatId).uploads.find((item) => item.localId === localId);
    if (!target || !target.sourceFile) {
      return;
    }
    mutateDraftBucket(originChatId, (current) => ({
      ...current,
      uploads: current.uploads.map((item) =>
        item.localId === localId ? { ...item, status: 'uploading', error: undefined } : item
      )
    }));
    await uploadSingleDraftItem(token, originChatId, localId, target.sourceFile);
  }

  function removePendingUpload(attachmentOrLocalId: string) {
    mutateDraftBucket(selectedChatIdRef.current, (current) => ({
      ...current,
      uploads: current.uploads.filter(
        (item) => item.localId !== attachmentOrLocalId && item.attachmentId !== attachmentOrLocalId
      )
    }));
  }

  function validateAndCollectReadyUploads(chatId: string | null): WebUploadedAttachment[] | null {
    const nowMs = Date.now();
    const bucket = readDraftBucket(chatId);
    if (bucket.uploads.some((item) => item.status === 'uploading')) {
      setSendStatusNotice({
        kind: 'rejected',
        message: '附件仍在上传中，请等待上传完成后再发送。',
        chatId
      });
      return null;
    }

    let foundExpired = false;
    const checkedUploads = bucket.uploads.map((item) => {
      if (
        item.status === 'ready' &&
        typeof item.expiresAt === 'number' &&
        item.expiresAt > 0 &&
        item.expiresAt <= nowMs
      ) {
        foundExpired = true;
        return {
          ...item,
          status: 'expired' as const,
          error: '临时上传已过期，请重传或移除'
        };
      }
      return item;
    });

    if (foundExpired) {
      mutateDraftBucket(chatId, (current) => ({ ...current, uploads: checkedUploads }));
      setSendStatusNotice({
        kind: 'rejected',
        message: '部分附件已过期，已保留当前正文，请重传或移除过期附件后再发。',
        chatId
      });
      return null;
    }

    if (checkedUploads.some((item) => item.status === 'failed' || item.status === 'expired')) {
      setSendStatusNotice({
        kind: 'rejected',
        message: '存在上传失败或已过期的附件，请重试或移除后再发送。',
        chatId
      });
      return null;
    }

    const ready: WebUploadedAttachment[] = [];
    for (const item of checkedUploads) {
      if (item.status === 'ready' && item.attachmentId) {
        ready.push({
          attachment_id: item.attachmentId,
          file_name: item.fileName,
          mime_type: item.mimeType,
          file_size: item.fileSize,
          expires_at: item.expiresAt ?? null
        });
      }
    }
    return ready;
  }

  function markExpiredAttachmentsInDraft(chatId: string | null, expiredIds: string[]) {
    if (!expiredIds.length) {
      return;
    }
    const expiredSet = new Set(expiredIds);
    mutateDraftBucket(chatId, (current) => ({
      ...current,
      uploads: current.uploads.map((item) =>
        item.attachmentId && expiredSet.has(item.attachmentId)
          ? {
              ...item,
              status: 'expired',
              error: '附件已过期，请重传或移除'
            }
          : item
      )
    }));
  }

  async function sendMessage() {
    const originChatId = selectedChatIdRef.current;
    const outgoingText = messageInputRef.current.trim();
    const readyUploads = validateAndCollectReadyUploads(originChatId);
    if (readyUploads === null) {
      return;
    }
    if (!outgoingText && readyUploads.length === 0) {
      return;
    }
    if (!shouldConfirmContextLimit(outgoingText, readyUploads.length)) {
      return;
    }
    const frozenDraftUploads = [...readDraftBucket(originChatId).uploads];
    // WEB-03：仅在服务端确认受理后清空已提交草稿与附件；若明确拒绝则保留/恢复草稿并标注过期附件。
    await sendPreparedMessage(outgoingText, readyUploads, {
      explicitTargetChatId: originChatId,
      onAccepted: () => {
        const resolvedChatId = activeStreamChatIdRef.current ?? originChatId;
        mutateDraftBucket(resolvedChatId, (current) => ({
          ...current,
          text: current.text.trim() === outgoingText ? '' : current.text,
          uploads: current.uploads.filter(
            (u) => !frozenDraftUploads.some((frozen) => frozen.localId === u.localId)
          )
        }));
      },
      onRejected: (_reason, expiredIds) => {
        markExpiredAttachmentsInDraft(originChatId, expiredIds);
      }
    });
  }

  function cancelCurrentMessage() {
    // WEB-04：使进行中的 sendGen（含建聊阶段）立即失效并中断控制器。
    sendGenRef.current += 1;
    streamAbortRef.current?.abort();
    streamAbortRef.current = null;
    setStreaming(false);
    setActiveStreamChatId(null);
    setBusy(false);
    setInputProcessingStage('idle');
  }

  function setHistoryOpen(value: boolean) {
    if (value) {
      setCharacterSelectorOpenState(false);
    }
    setHistoryOpenState(value);
    if (value && token) {
      const activeToken = token;
      void ensureChatsLoaded(activeToken).catch((loadError: unknown) => {
        handleApiFailure(loadError, activeToken);
      });
    }
  }

  function setCharacterSelectorOpen(value: boolean) {
    if (value) {
      setHistoryOpenState(false);
    }
    setCharacterSelectorOpenState(value);
    if (value && token) {
      const activeToken = token;
      void refreshCharacterSelector(activeToken).catch((loadError: unknown) => {
        handleApiFailure(loadError, activeToken);
      });
    }
  }

  async function switchActivePrompt(target: WebActivePromptTarget) {
    if (!token) {
      return;
    }

    const activeToken = token;
    const expectedChatId = selectedChatId;
    setCharacterSelectorLoading(true);
    try {
      const selectorData = await setActivePromptOnServer(activeToken, target);
      if (tokenRef.current !== activeToken) {
        return;
      }
      setCharacterSelector(selectorData);
      const didSwitchChat =
        autoSwitchChatOnCharacterSelect && selectChatForPrompt(target, selectorData);
      const requests: Array<Promise<unknown>> = [refreshModelSelector(activeToken)];
      if (!didSwitchChat && expectedChatId) {
        requests.push(
          getTheme(activeToken, expectedChatId).then((themeData) => {
            if (tokenRef.current === activeToken && selectedChatIdRef.current === expectedChatId) {
              setTheme(themeData);
            }
            return null;
          })
        );
      }
      await Promise.all(requests);
      if (tokenRef.current !== activeToken) {
        return;
      }
      setCharacterSelectorOpenState(false);
      setError(null);
    } catch (actionError: unknown) {
      handleApiFailure(actionError, activeToken);
    } finally {
      setCharacterSelectorLoading(false);
    }
  }

  function queueDraftMessage() {
    const originChatId = selectedChatIdRef.current;
    const draftText = messageInputRef.current.trim();
    const readyUploads = validateAndCollectReadyUploads(originChatId);
    if (readyUploads === null) {
      return;
    }
    if (!draftText && readyUploads.length === 0) {
      return;
    }

    const nextItem: PendingQueueMessageItem = {
      id: queueIdRef.current,
      text: draftText,
      targetChatId: originChatId,
      attachments: readyUploads,
      status: 'queued'
    };

    queueIdRef.current += 1;
    // WEB-02：入队同步冻结并清空当前会话草稿文字与就绪附件，严格归属原会话。
    mutateDraftBucket(originChatId, (current) => ({
      ...current,
      text: '',
      uploads: [],
      queue: current.queue.concat(nextItem)
    }));
    setPendingQueueExpanded(true);
  }

  function deletePendingQueueMessage(id: number) {
    mutateDraftBucket(selectedChatIdRef.current, (current) => ({
      ...current,
      queue: current.queue.filter((item) => item.id !== id)
    }));
  }

  // WEB-06：纯更新队列项正文，绝不覆盖主输入框草稿。
  function editPendingQueueMessage(id: number, nextText: string) {
    mutateDraftBucket(selectedChatIdRef.current, (current) => ({
      ...current,
      queue: current.queue.map((item) =>
        item.id === id
          ? {
              ...item,
              text: nextText,
              status: item.status === 'failed' ? 'queued' : item.status,
              statusNote: item.status === 'failed' ? undefined : item.statusNote
            }
          : item
      )
    }));
  }

  // WEB-01：流式回答期间阻止提前删项；仅在服务端确认受理后移除队列项，拒绝/断流则保留并标注明确状态。
  async function sendPendingQueueMessage(id: number) {
    if (isStreamingRef.current) {
      setSendStatusNotice({
        kind: 'info',
        message: '上一条回答结束后可发送队列消息。',
        chatId: selectedChatIdRef.current
      });
      return;
    }
    const originChatId = selectedChatIdRef.current;
    const target = readDraftBucket(originChatId).queue.find((item) => item.id === id);
    if (!target || target.status === 'submitting') {
      return;
    }
    if (!shouldConfirmContextLimit(target.text, target.attachments.length)) {
      return;
    }

    mutateDraftBucket(originChatId, (current) => ({
      ...current,
      queue: current.queue.map((item) =>
        item.id === id ? { ...item, status: 'submitting', statusNote: undefined } : item
      )
    }));

    const outcome = await sendPreparedMessage(target.text, target.attachments, {
      explicitTargetChatId: target.targetChatId ?? originChatId,
      onAccepted: () => {
        mutateDraftBucket(originChatId, (current) => ({
          ...current,
          queue: current.queue.filter((item) => item.id !== id)
        }));
      },
      onRejected: (reason) => {
        mutateDraftBucket(originChatId, (current) => ({
          ...current,
          queue: current.queue.map((item) =>
            item.id === id
              ? { ...item, status: 'failed', statusNote: reason }
              : item
          )
        }));
      },
      onUnknown: (reason) => {
        mutateDraftBucket(originChatId, (current) => ({
          ...current,
          queue: current.queue.map((item) =>
            item.id === id
              ? { ...item, status: 'unconfirmed', statusNote: reason }
              : item
          )
        }));
      }
    });

    if (outcome === 'aborted') {
      mutateDraftBucket(originChatId, (current) => ({
        ...current,
        queue: current.queue.map((item) =>
          item.id === id && item.status === 'submitting'
            ? { ...item, status: 'queued', statusNote: '已取消提交' }
            : item
        )
      }));
    }
  }

  function setHistoryDisplayMode(value: HistoryDisplayMode) {
    setHistoryDisplayModeState(value);
    writeStoredValue(HISTORY_DISPLAY_MODE_KEY, value);
  }

  function setAutoSwitchCharacterCard(value: boolean) {
    setAutoSwitchCharacterCardState(value);
    writeStoredValue(AUTO_SWITCH_CHARACTER_CARD_KEY, String(value));

    if (value && token && selectedChat) {
      const activeToken = token;
      void syncActivePromptForChat(activeToken, selectedChat).catch((actionError: unknown) => {
        handleApiFailure(actionError, activeToken);
      });
    }
  }

  function setAutoSwitchChatOnCharacterSelect(value: boolean) {
    setAutoSwitchChatOnCharacterSelectState(value);
    writeStoredValue(AUTO_SWITCH_CHAT_ON_CHARACTER_SELECT_KEY, String(value));

    if (value && characterSelector?.active_prompt) {
      selectChatForPrompt(characterSelector.active_prompt, characterSelector);
    }
  }

  async function updateConversation(
    chat: WebChatSummary,
    payload: {
      title?: string;
      group?: string | null;
      update_group?: boolean;
      locked?: boolean;
      update_locked?: boolean;
      character_card_name?: string | null;
      character_group_id?: string | null;
      update_binding?: boolean;
    }
  ) {
    if (!token) {
      return null;
    }

    const activeToken = token;
    try {
      const updated = await updateChatOnServer(activeToken, chat.id, payload);
      if (tokenRef.current !== activeToken) {
        return null;
      }
      const refreshedChats = await refreshChats(activeToken);
      if (tokenRef.current !== activeToken) {
        return null;
      }
      const nextChat = refreshedChats.find((item) => item.id === updated.id) ?? updated;

      if (selectedChatIdRef.current === updated.id && payload.update_binding) {
        if (autoSwitchCharacterCard) {
          await syncActivePromptForChat(activeToken, nextChat);
        } else {
          await refreshCharacterSelector(activeToken);
        }
      }

      return nextChat;
    } catch (actionError: unknown) {
      handleApiFailure(actionError, activeToken);
      return null;
    }
  }

  async function reorderConversations(items: WebChatReorderItem[]) {
    if (!token || items.length === 0) {
      return;
    }

    const activeToken = token;
    try {
      await reorderChatsOnServer(activeToken, items);
      if (tokenRef.current === activeToken) {
        await refreshChats(activeToken);
      }
    } catch (actionError: unknown) {
      handleApiFailure(actionError, activeToken);
    }
  }

  async function renameGroup(
    oldName: string,
    newName: string,
    characterCardName?: string | null
  ) {
    if (!token) {
      return;
    }

    const activeToken = token;
    const normalizedOldName = oldName.trim();
    const normalizedNewName = newName.trim();
    if (!normalizedOldName || !normalizedNewName || normalizedOldName === normalizedNewName) {
      return;
    }

    try {
      await renameGroupOnServer(activeToken, {
        old_name: normalizedOldName,
        new_name: normalizedNewName,
        character_card_name: characterCardName ?? null
      });
      if (tokenRef.current === activeToken) {
        await refreshChats(activeToken);
      }
    } catch (actionError: unknown) {
      handleApiFailure(actionError, activeToken);
    }
  }

  async function deleteGroup(
    groupName: string,
    deleteChats: boolean,
    characterCardName?: string | null
  ) {
    if (!token) {
      return;
    }

    const activeToken = token;
    const normalizedGroupName = groupName.trim();
    if (!normalizedGroupName) {
      return;
    }

    try {
      await deleteGroupOnServer(activeToken, {
        group_name: normalizedGroupName,
        delete_chats: deleteChats,
        character_card_name: characterCardName ?? null
      });
      if (tokenRef.current !== activeToken) {
        return;
      }
      const refreshedChats = await refreshChats(activeToken);
      if (tokenRef.current !== activeToken) {
        return;
      }
      if (selectedChatIdRef.current && !refreshedChats.some((chat) => chat.id === selectedChatIdRef.current)) {
        const fallbackChatId = refreshedChats[0]?.id ?? null;
        setMessages([]);
        setTheme(null);
        setHasMoreHistoryBefore(false);
        setHasMoreHistoryAfter(false);
        setAutoScrollToBottom(true);
        activateChat(fallbackChatId, false);
      }
    } catch (actionError: unknown) {
      handleApiFailure(actionError, activeToken);
    }
  }

  async function updateInputSettings(
    payload: Partial<{
      enable_thinking_mode: boolean;
      thinking_quality_level: number;
      enable_memory_auto_update: boolean;
      enable_auto_read: boolean;
      enable_max_context_mode: boolean;
      enable_tools: boolean;
      disable_stream_output: boolean;
      disable_user_preference_description: boolean;
      permission_level: string;
    }>
  ) {
    if (!token) {
      return;
    }

    const activeToken = token;
    try {
      const nextSettings = await updateInputSettingsOnServer(activeToken, payload);
      if (tokenRef.current !== activeToken) {
        return;
      }
      setInputSettings(nextSettings);
      setError(null);
    } catch (actionError: unknown) {
      handleApiFailure(actionError, activeToken);
    }
  }

  async function selectMemoryProfile(profileId: string) {
    if (!token) {
      return;
    }

    const activeToken = token;
    try {
      const nextSelector = await selectMemoryProfileOnServer(activeToken, profileId);
      if (tokenRef.current !== activeToken) {
        return;
      }
      setMemorySelector(nextSelector);
      setError(null);
    } catch (actionError: unknown) {
      handleApiFailure(actionError, activeToken);
    }
  }

  async function runManualMemoryUpdate() {
    if (!token) {
      return;
    }
    const targetChatId = selectedChatIdRef.current;
    if (!targetChatId) {
      setSendStatusNotice({
        kind: 'rejected',
        message: '请先选择要更新记忆的会话。',
        chatId: null
      });
      return;
    }

    const activeToken = token;
    const targetTitle = chats.find((item) => item.id === targetChatId)?.title ?? targetChatId;
    try {
      const result = await runManualMemoryUpdateOnServer(activeToken, targetChatId);
      if (tokenRef.current === activeToken) {
        setError(null);
        setSendStatusNotice({
          kind: 'info',
          message:
            result.status === 'accepted'
              ? `已受理「${targetTitle}」的记忆更新请求，正在后台处理。`
              : result.message ?? `记忆更新状态：${result.status ?? 'unknown'}`,
          chatId: targetChatId
        });
      }
    } catch (actionError: unknown) {
      handleApiFailure(actionError, activeToken);
    }
  }

  async function runManualConversationSummary() {
    if (!token) {
      return;
    }
    const targetChatId = selectedChatIdRef.current;
    if (!targetChatId) {
      setSendStatusNotice({
        kind: 'rejected',
        message: '请先选择要生成总结的会话。',
        chatId: null
      });
      return;
    }

    const activeToken = token;
    const targetTitle = chats.find((item) => item.id === targetChatId)?.title ?? targetChatId;
    try {
      const result = await runManualConversationSummaryOnServer(activeToken, targetChatId);
      if (tokenRef.current === activeToken) {
        setError(null);
        setSendStatusNotice({
          kind: 'info',
          message:
            result.status === 'accepted'
              ? `已受理「${targetTitle}」的对话总结请求，正在后台生成。`
              : result.message ?? `对话总结状态：${result.status ?? 'unknown'}`,
          chatId: targetChatId
        });
      }
    } catch (actionError: unknown) {
      handleApiFailure(actionError, activeToken);
    }
  }

  async function loadMessageLocatorEntries(chatId: string, query = '') {
    if (!token) {
      return [];
    }

    const activeToken = token;
    try {
      return await getMessageLocatorEntries(activeToken, chatId, query);
    } catch (actionError: unknown) {
      console.error('加载消息定位列表失败', actionError);
      handleApiFailure(actionError, activeToken);
      throw actionError;
    }
  }

  async function revealMessageForCurrentChat(targetTimestamp: number) {
    if (!token || !selectedChatId) {
      return false;
    }

    // R3-09 / WEB-07: 定位窗口同时重置两方向分页加载态，避免被作废的旧分页请求锁死按钮。
    const activeToken = token;
    const activeChatId = selectedChatId;
    const windowGen = ++newerPaginationGenRef.current;
    const olderGen = ++paginationGenRef.current;
    setLoadingHistoryBefore(false);
    setLoadingHistoryAfter(false);
    try {
      const page = await revealMessageWindow(activeToken, activeChatId, targetTimestamp);
      if (
        newerPaginationGenRef.current !== windowGen ||
        paginationGenRef.current !== olderGen ||
        tokenRef.current !== activeToken ||
        selectedChatIdRef.current !== activeChatId
      ) {
        return false;
      }
      setMessages(page.messages);
      setHasMoreHistoryBefore(page.has_more_before);
      setHasMoreHistoryAfter(page.has_more_after);
      setAutoScrollToBottom(false);
      return page.messages.some((message) => message.timestamp === targetTimestamp);
    } catch (actionError: unknown) {
      handleApiFailure(actionError, activeToken);
      return false;
    }
  }

  async function toggleMessageFavorite(timestamp: number, isFavorite: boolean) {
    if (!token || !selectedChatId) {
      return;
    }

    const activeToken = token;
    const activeChatId = selectedChatId;
    try {
      await toggleMessageFavoriteOnServer(activeToken, activeChatId, timestamp, isFavorite);
    } catch (actionError: unknown) {
      handleApiFailure(actionError, activeToken);
    }
  }

  const visibleChats = useMemo(() => {
    return buildVisibleChats(chats, search);
  }, [chats, search]);

  const selectedChat = useMemo(
    () => chats.find((item) => item.id === selectedChatId) ?? null,
    [chats, selectedChatId]
  );

  const activeChatStyle: ChatStyle = theme?.chat_style === 'bubble' ? 'bubble' : 'cursor';
  const activeInputStyle: InputStyle = theme?.input.style === 'agent' ? 'agent' : 'classic';

  const activeCharacterName = characterSelector?.active_prompt.name ?? '当前角色';
  const activeCharacterAvatarUrl = characterSelector?.active_prompt.avatar_url ?? null;

  const activeStreamingCount = useMemo(
    () => chats.filter((chat) => chat.active_streaming).length,
    [chats]
  );

  const pendingUploads = useMemo<WebUploadedAttachment[]>(() => {
    const ready: WebUploadedAttachment[] = [];
    for (const item of draftUploads) {
      if (item.status === 'ready' && item.attachmentId) {
        ready.push({
          attachment_id: item.attachmentId,
          file_name: item.fileName,
          mime_type: item.mimeType,
          file_size: item.fileSize,
          expires_at: item.expiresAt ?? null
        });
      }
    }
    return ready;
  }, [draftUploads]);

  const isCurrentChatStreaming = isStreaming && activeStreamChatId === selectedChatId;

  const contextStats = useMemo<ContextStatsSnapshot>(() => {
    return buildContextStats(messages, messageInput, inputSettings, draftUploads.length);
  }, [draftUploads.length, inputSettings, messageInput, messages]);

  function dismissSendStatusNotice() {
    setSendStatusNotice(null);
  }

  async function selectModelConfig(
    configId: string,
    modelIndex: number,
    confirmCharacterCardSwitch = false
  ) {
    if (!token) {
      return null;
    }

    const activeToken = token;
    setModelSelectorLoading(true);
    try {
      const response = await selectModelOnServer(activeToken, {
        config_id: configId,
        model_index: modelIndex,
        confirm_character_card_switch: confirmCharacterCardSwitch
      });
      if (tokenRef.current !== activeToken) {
        return null;
      }
      setModelSelector(response.selector);
      setError(null);
      return response;
    } catch (actionError: unknown) {
      handleApiFailure(actionError, activeToken);
      return null;
    } finally {
      setModelSelectorLoading(false);
    }
  }

  return {
    token,
    tokenDraft,
    boot,
    theme,
    characterSelector,
    characterSelectorOpen,
    characterSelectorLoading,
    modelSelector,
    modelSelectorLoading,
    chats,
    visibleChats,
    selectedChatId,
    selectedChat,
    messages,
    messageInput,
    search,
    pendingUploads,
    draftUploads,
    pendingQueueMessages,
    isPendingQueueExpanded,
    error,
    sendStatusNotice,
    isConnecting,
    isBusy,
    isStreaming,
    activeStreamChatId,
    isCurrentChatStreaming,
    returnAnchorTimestamp,
    historyOpen,
    historyLoading,
    hasMoreHistoryBefore,
    hasMoreHistoryAfter,
    isLoadingHistoryBefore,
    isLoadingHistoryAfter,
    attachmentPanelOpen,
    inputProcessingStage,
    activeChatStyle,
    activeInputStyle,
    activeCharacterName,
    activeCharacterAvatarUrl,
    showConnectionOverlay: !token,
    activeStreamingCount,
    contextStats,
    autoScrollToBottom,
    historyDisplayMode,
    autoSwitchCharacterCard,
    autoSwitchChatOnCharacterSelect,
    inputSettings,
    memorySelector,
    setTokenDraft,
    submitToken,
    createConversation,
    renameConversation,
    deleteConversation,
    selectChat,
    setMessageInput: updateMessageInput,
    setSearch,
    uploadFiles,
    removePendingUpload,
    retryPendingUpload,
    dismissSendStatusNotice,
    returnToPreviousAnchor,
    sendMessage,
    cancelCurrentMessage,
    setHistoryOpen,
    setCharacterSelectorOpen,
    switchActivePrompt,
    selectModelConfig,
    loadOlderMessages,
    loadNewerMessages,
    showLatestMessages,
    setAttachmentPanelOpen,
    queueDraftMessage,
    setPendingQueueExpanded,
    deletePendingQueueMessage,
    editPendingQueueMessage,
    sendPendingQueueMessage,
    setAutoScrollToBottom,
    setHistoryDisplayMode,
    setAutoSwitchCharacterCard,
    setAutoSwitchChatOnCharacterSelect,
    updateConversation,
    reorderConversations,
    renameGroup,
    deleteGroup,
    updateInputSettings,
    selectMemoryProfile,
    runManualMemoryUpdate,
    runManualConversationSummary,
    loadMessageLocatorEntries,
    revealMessageForCurrentChat,
    toggleMessageFavorite
  };
}
