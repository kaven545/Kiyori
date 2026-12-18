import { useState } from 'react';
import { PencilIcon, SendIcon, TrashIcon } from '../../../../util/chatIcons';
import type { PendingQueueMessageItem } from '../../../../util/chatTypes';

function queueStatusLabel(item: PendingQueueMessageItem): string {
  switch (item.status) {
    case 'submitting':
      return '提交中…';
    case 'failed':
      return '未发送';
    case 'unconfirmed':
      return '结果待确认';
    default:
      return '待发送';
  }
}

/**
 * WEB-01 / WEB-06 / WEB-12：
 * - 流式回答进行中禁用单项发送并提示原因，防止点击后条目静默丢失；
 * - 支持点击正文展开全文与原地编辑（保存修改/取消），不覆盖主输入框草稿；
 * - 为全部操作按钮提供带序号的 aria-label 与 title，删除放在次级位置。
 */
export function PendingMessageQueuePanel({
  queuedMessages,
  expanded,
  isStreaming,
  onExpandedChange,
  onDeleteMessage,
  onEditMessage,
  onSendMessage
}: {
  queuedMessages: PendingQueueMessageItem[];
  expanded: boolean;
  isStreaming: boolean;
  onExpandedChange: (value: boolean) => void;
  onDeleteMessage: (id: number) => void;
  onEditMessage: (id: number, nextText: string) => void;
  onSendMessage: (id: number) => void;
}) {
  const [expandedItemIds, setExpandedItemIds] = useState<Record<number, boolean>>({});
  const [editingItemId, setEditingItemId] = useState<number | null>(null);
  const [editingText, setEditingText] = useState('');

  if (!queuedMessages.length) {
    return null;
  }

  function startEditing(item: PendingQueueMessageItem) {
    setEditingItemId(item.id);
    setEditingText(item.text);
  }

  function cancelEditing() {
    setEditingItemId(null);
    setEditingText('');
  }

  function commitEditing(item: PendingQueueMessageItem) {
    const trimmed = editingText.trim();
    if (!trimmed && item.attachments.length === 0) {
      return;
    }
    onEditMessage(item.id, trimmed);
    setEditingItemId(null);
    setEditingText('');
  }

  function toggleItemExpanded(id: number) {
    setExpandedItemIds((prev) => ({
      ...prev,
      [id]: !prev[id]
    }));
  }

  return (
    <section aria-label="待发送队列" className="pending-message-queue-panel">
      <button
        aria-expanded={expanded}
        className="pending-message-queue-toggle"
        onClick={() => onExpandedChange(!expanded)}
        type="button"
      >
        <strong>待发送队列</strong>
        <span>{queuedMessages.length}</span>
      </button>

      {expanded ? (
        <div className="pending-message-queue-list">
          {queuedMessages.map((item, index) => {
            const ordinal = index + 1;
            const isEditing = editingItemId === item.id;
            const isExpanded = Boolean(expandedItemIds[item.id]);
            const sendDisabled = isStreaming || item.status === 'submitting' || item.status === 'unconfirmed';
            const sendTitle = isStreaming
              ? '上一条回答结束后可发送'
              : item.status === 'submitting'
                ? '正在提交该条消息'
                : item.status === 'unconfirmed'
                  ? '发送结果待确认，请先核对聊天记录'
                  : `发送第 ${ordinal} 条队列消息`;

            return (
              <div className={`pending-message-queue-item is-status-${item.status}`} key={item.id}>
                <div className="pending-message-queue-body">
                  <div className="pending-message-queue-meta">
                    <span className={`pending-queue-badge is-${item.status}`}>
                      {queueStatusLabel(item)}
                    </span>
                    {item.attachments.length > 0 ? (
                      <span className="pending-queue-attachment-count">
                        附件 {item.attachments.length} 项
                      </span>
                    ) : null}
                    {item.statusNote ? (
                      <span className="pending-queue-status-note">{item.statusNote}</span>
                    ) : null}
                  </div>

                  {isEditing ? (
                    <div className="pending-message-queue-editor">
                      <textarea
                        aria-label={`编辑第 ${ordinal} 条队列消息内容`}
                        onChange={(event) => setEditingText(event.target.value)}
                        rows={3}
                        value={editingText}
                      />
                      <div className="pending-message-queue-editor-actions">
                        <button
                          className="pending-queue-text-button"
                          onClick={cancelEditing}
                          type="button"
                        >
                          取消
                        </button>
                        <button
                          className="pending-queue-text-button is-primary"
                          disabled={!editingText.trim() && item.attachments.length === 0}
                          onClick={() => commitEditing(item)}
                          type="button"
                        >
                          保存修改
                        </button>
                      </div>
                    </div>
                  ) : (
                    <button
                      aria-expanded={isExpanded}
                      aria-label={isExpanded ? `收起第 ${ordinal} 条内容` : `展开第 ${ordinal} 条全文`}
                      className={`pending-message-queue-text-toggle ${isExpanded ? 'is-expanded' : ''}`}
                      onClick={() => toggleItemExpanded(item.id)}
                      title={isExpanded ? '点击收起' : '点击展开全文'}
                      type="button"
                    >
                      {item.text || `（仅附件：${item.attachments.map((a) => a.file_name).join('、')}）`}
                    </button>
                  )}
                </div>

                {!isEditing ? (
                  <div className="pending-message-queue-actions">
                    <button
                      aria-label={`发送第 ${ordinal} 条`}
                      disabled={sendDisabled}
                      onClick={() => onSendMessage(item.id)}
                      title={sendTitle}
                      type="button"
                    >
                      <SendIcon size={15} />
                    </button>
                    <button
                      aria-label={`编辑第 ${ordinal} 条`}
                      disabled={item.status === 'submitting'}
                      onClick={() => startEditing(item)}
                      title={`编辑第 ${ordinal} 条`}
                      type="button"
                    >
                      <PencilIcon size={15} />
                    </button>
                    <button
                      aria-label={`删除第 ${ordinal} 条`}
                      className="is-secondary-danger"
                      disabled={item.status === 'submitting'}
                      onClick={() => onDeleteMessage(item.id)}
                      title={`删除第 ${ordinal} 条`}
                      type="button"
                    >
                      <TrashIcon size={15} />
                    </button>
                  </div>
                ) : null}
              </div>
            );
          })}
        </div>
      ) : null}
    </section>
  );
}
