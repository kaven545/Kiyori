import { useEffect, useRef, useState } from 'react';
import { uploadedAttachmentToMessageAttachment } from '../../../../attachments/AttachmentUtils';
import { AttachmentChip } from '../../../AttachmentChip';
import { AttachmentSelector } from '../../../AttachmentSelector';
import { FullscreenInputDialog } from '../../../FullscreenInputDialog';
import { SimpleLinearProgressIndicator } from '../../../SimpleLinearProgressIndicator';
import {
  FullscreenIcon,
  PlusIcon,
  QueueAddIcon,
  SendIcon,
  StopIcon
} from '../../../../util/chatIcons';
import { isSubmitEnterKeyEvent } from '../../../../viewmodel/UiStateDelegate';
import { PendingMessageQueuePanel } from '../common/PendingMessageQueuePanel';
import type {
  InputProcessingStage,
  PendingQueueMessageItem,
  WebDraftUploadItem,
  WebThemeSnapshot,
  WebUploadedAttachment
} from '../../../../util/chatTypes';

function processingLabel(stage: InputProcessingStage) {
  if (stage === 'connecting') return '正在同步会话与主题';
  if (stage === 'uploading') return '正在上传附件';
  if (stage === 'streaming') return '正在接收回复';
  return '';
}

export function ClassicChatInputSection({
  messageInput,
  onMessageInputChange,
  onSendMessage,
  onQueueMessage,
  onCancelMessage,
  onUploadFiles,
  pendingUploads,
  draftUploads,
  onRemovePendingUpload,
  onRetryPendingUpload,
  isLoading,
  inputProcessingStage,
  showInputProcessingStatus,
  attachmentPanelOpen,
  onAttachmentPanelChange,
  pendingQueueMessages,
  isPendingQueueExpanded,
  onPendingQueueExpandedChange,
  onDeletePendingQueueMessage,
  onEditPendingQueueMessage,
  onSendPendingQueueMessage,
}: {
  messageInput: string;
  onMessageInputChange: (value: string) => void;
  onSendMessage: () => Promise<void>;
  onQueueMessage: () => void;
  onCancelMessage: () => void;
  onUploadFiles: (files: FileList | File[]) => Promise<void>;
  pendingUploads: WebUploadedAttachment[];
  draftUploads: WebDraftUploadItem[];
  onRemovePendingUpload: (attachmentId: string) => void;
  onRetryPendingUpload: (localId: string) => Promise<void>;
  isLoading: boolean;
  inputProcessingStage: InputProcessingStage;
  showInputProcessingStatus: boolean;
  attachmentPanelOpen: boolean;
  onAttachmentPanelChange: (value: boolean) => void;
  pendingQueueMessages: PendingQueueMessageItem[];
  isPendingQueueExpanded: boolean;
  onPendingQueueExpandedChange: (value: boolean) => void;
  onDeletePendingQueueMessage: (id: number) => void;
  onEditPendingQueueMessage: (id: number, nextText: string) => void;
  onSendPendingQueueMessage: (id: number) => Promise<void>;
  theme: WebThemeSnapshot | null;
}) {
  const [fullscreenOpen, setFullscreenOpen] = useState(false);
  const textareaRef = useRef<HTMLTextAreaElement | null>(null);
  const hasUploadingOrBrokenAttachments = draftUploads.some(
    (item) => item.status === 'uploading' || item.status === 'failed' || item.status === 'expired'
  );
  const canSendMessage =
    !hasUploadingOrBrokenAttachments &&
    (messageInput.trim().length > 0 || pendingUploads.length > 0);
  const showQueueAction =
    isLoading &&
    !hasUploadingOrBrokenAttachments &&
    (messageInput.trim().length > 0 || pendingUploads.length > 0);
  const showCancelAction = isLoading && !showQueueAction;
  const showProcessingStatus = showInputProcessingStatus && inputProcessingStage !== 'idle';

  useEffect(() => {
    const textarea = textareaRef.current;
    if (!textarea) {
      return;
    }
    textarea.style.height = '0px';
    textarea.style.height = `${Math.min(textarea.scrollHeight, 120)}px`;
  }, [messageInput]);

  function submitCurrentAction() {
    if (showCancelAction) {
      onCancelMessage();
      return;
    }
    if (showQueueAction) {
      onQueueMessage();
      return;
    }
    if (canSendMessage) {
      void onSendMessage();
    }
  }

  /** WEB-11：Enter 仅负责发送或入队，绝不触发停止生成。 */
  function submitFromKeyboard() {
    if (showQueueAction) {
      onQueueMessage();
      return;
    }
    if (!isLoading && canSendMessage) {
      void onSendMessage();
    }
  }

  return (
    <div className="classic-chat-input-section">
      <PendingMessageQueuePanel
        expanded={isPendingQueueExpanded}
        isStreaming={isLoading}
        onDeleteMessage={onDeletePendingQueueMessage}
        onEditMessage={onEditPendingQueueMessage}
        onExpandedChange={onPendingQueueExpandedChange}
        onSendMessage={(id) => {
          void onSendPendingQueueMessage(id);
        }}
        queuedMessages={pendingQueueMessages}
      />

      {showProcessingStatus ? (
        <div className="input-processing-status is-classic">
          <SimpleLinearProgressIndicator progress={null} />
          <div className="input-processing-status-message">{processingLabel(inputProcessingStage)}</div>
        </div>
      ) : null}

      {draftUploads.length ? (
        <div className="composer-attachment-strip is-classic">
          {draftUploads.map((item) =>
            item.status === 'ready' && item.attachmentId ? (
              <AttachmentChip
                attachment={uploadedAttachmentToMessageAttachment({
                  attachment_id: item.attachmentId,
                  file_name: item.fileName,
                  mime_type: item.mimeType,
                  file_size: item.fileSize,
                  expires_at: item.expiresAt ?? null
                })}
                key={item.localId}
                onRemove={() => onRemovePendingUpload(item.localId)}
                removable
              />
            ) : (
              <div className={`composer-upload-status-chip is-${item.status}`} key={item.localId}>
                <span>
                  {item.fileName}（
                  {item.status === 'uploading'
                    ? '上传中…'
                    : item.status === 'expired'
                      ? '已过期'
                      : '上传失败'}
                  ）
                </span>
                {item.status !== 'uploading' && item.sourceFile ? (
                  <button
                    className="composer-upload-chip-action"
                    onClick={() => {
                      void onRetryPendingUpload(item.localId);
                    }}
                    type="button"
                  >
                    重试
                  </button>
                ) : null}
                <button
                  aria-label={`移除附件 ${item.fileName}`}
                  className="composer-upload-chip-action"
                  onClick={() => onRemovePendingUpload(item.localId)}
                  type="button"
                >
                  移除
                </button>
              </div>
            )
          )}
        </div>
      ) : null}

      <div className="classic-input-row">
        <label className="classic-input-field">
          <textarea
            onChange={(event) => onMessageInputChange(event.target.value)}
            onKeyDown={(event) => {
              if (isSubmitEnterKeyEvent(event)) {
                event.preventDefault();
                submitFromKeyboard();
              }
            }}
            placeholder="发消息给当前会话..."
            ref={textareaRef}
            rows={1}
            value={messageInput}
          />
          <button
            aria-label="全屏编辑输入"
            className="classic-input-fullscreen"
            onClick={() => setFullscreenOpen(true)}
            title="全屏编辑"
            type="button"
          >
            <FullscreenIcon size={16} />
          </button>
        </label>

        <button
          aria-label="添加附件"
          className={`classic-input-circle ${attachmentPanelOpen ? 'is-active' : ''}`}
          onClick={() => {
            onAttachmentPanelChange(!attachmentPanelOpen);
          }}
          title="附件"
          type="button"
        >
          <PlusIcon size={18} />
        </button>

        {showQueueAction ? (
          <button
            aria-label="停止当前回答"
            className="composer-secondary-stop-button"
            onClick={onCancelMessage}
            title="停止当前回答"
            type="button"
          >
            <StopIcon size={16} />
          </button>
        ) : null}

        <button
          aria-label={
            showCancelAction
              ? '停止当前回答'
              : showQueueAction
                ? '加入待发送队列'
                : '发送消息'
          }
          className={[
            'classic-input-circle',
            'primary',
            showQueueAction ? 'is-queue' : '',
            showCancelAction ? 'is-danger' : ''
          ]
            .filter(Boolean)
            .join(' ')}
          disabled={!showCancelAction && !showQueueAction && !canSendMessage}
          onClick={submitCurrentAction}
          title={
            showCancelAction
              ? '停止当前回答'
              : showQueueAction
                ? '加入待发送队列'
                : hasUploadingOrBrokenAttachments
                  ? '请先等待附件上传完成或移除失败附件'
                  : '发送消息'
          }
          type="button"
        >
          {showCancelAction ? (
            <StopIcon size={18} />
          ) : showQueueAction ? (
            <QueueAddIcon size={18} />
          ) : (
            <SendIcon size={18} />
          )}
        </button>
      </div>

      <AttachmentSelector
        mode="classic"
        onDismiss={() => onAttachmentPanelChange(false)}
        onUploadFiles={(files) => {
          void onUploadFiles(files);
        }}
        visible={attachmentPanelOpen}
      />

      {fullscreenOpen ? (
        <FullscreenInputDialog
          onConfirm={() => setFullscreenOpen(false)}
          onDismiss={() => setFullscreenOpen(false)}
          onValueChange={onMessageInputChange}
          value={messageInput}
        />
      ) : null}
    </div>
  );
}
