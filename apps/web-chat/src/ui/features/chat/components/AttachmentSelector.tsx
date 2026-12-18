import { useRef, type ChangeEvent, type ReactNode } from 'react';
import {
  DescriptionAttachmentIcon,
  ImageAttachmentIcon
} from '../util/chatIcons';
import { InputOverlayPopup } from './style/input/common/InputOverlayPopup';

type AttachmentSelectorMode = 'classic' | 'agent';
type AttachmentSelectorItem = {
  title: string;
  description: string;
  onClick: () => void;
  icon: (props: { size?: number }) => ReactNode;
};

function AttachmentSelectorButton({
  mode,
  icon: Icon,
  title,
  description,
  onClick
}: {
  mode: AttachmentSelectorMode;
  icon: (props: { size?: number }) => ReactNode;
  title: string;
  description: string;
  onClick: () => void;
}) {
  return (
    <button
      aria-label={`${title}：${description}`}
      className="attachment-selector-button"
      onClick={onClick}
      title={description}
      type="button"
    >
      <span className="attachment-selector-icon">
        <Icon size={mode === 'classic' ? 24 : 16} />
      </span>
      <strong>{title}</strong>
    </button>
  );
}

/**
 * WEB-14：网页端仅展示真正可用的「选择照片」与「选择文件」入口，辅以一行说明提示手机端独有能力，
 * 避免六个长期不可点击的灰置按钮误导用户。
 */
export function AttachmentSelector({
  mode,
  visible,
  onUploadFiles,
  onDismiss
}: {
  mode: AttachmentSelectorMode;
  visible: boolean;
  onUploadFiles: (files: FileList) => void;
  onDismiss: () => void;
}) {
  const imageInputRef = useRef<HTMLInputElement | null>(null);
  const fileInputRef = useRef<HTMLInputElement | null>(null);

  function handleFileInputChange(event: ChangeEvent<HTMLInputElement>) {
    const selectedFiles = event.target.files;
    if (selectedFiles && selectedFiles.length > 0) {
      onUploadFiles(selectedFiles);
      onDismiss();
    }
    event.target.value = '';
  }

  if (!visible) {
    return null;
  }

  const selectorItems: AttachmentSelectorItem[] = [
    {
      title: '选择照片',
      description: '上传图片文件（支持多选）',
      onClick: () => imageInputRef.current?.click(),
      icon: ImageAttachmentIcon
    },
    {
      title: '选择文件',
      description: '上传文档、代码或数据文件（支持多选）',
      onClick: () => fileInputRef.current?.click(),
      icon: DescriptionAttachmentIcon
    }
  ];

  const fileInputs = (
    <>
      <input
        accept="image/*"
        hidden
        multiple
        onChange={handleFileInputChange}
        ref={imageInputRef}
        type="file"
      />
      <input
        hidden
        multiple
        onChange={handleFileInputChange}
        ref={fileInputRef}
        type="file"
      />
    </>
  );

  const webHelpNote = (
    <p className="attachment-selector-note">
      网页端支持图片与文件上传；拍照、屏幕内容、定位、通知、记忆与包请在手机端使用。
    </p>
  );

  if (mode === 'classic') {
    return (
      <div className="attachment-selector-sheet">
        <div className="attachment-selector-handle" />
        <div className="attachment-selector-grid">
          {selectorItems.map((item) => (
            <AttachmentSelectorButton
              description={item.description}
              icon={item.icon}
              key={item.title}
              mode={mode}
              onClick={item.onClick}
              title={item.title}
            />
          ))}
        </div>
        {webHelpNote}
        {fileInputs}
      </div>
    );
  }

  return (
    <InputOverlayPopup onDismiss={onDismiss} panelClassName="attachment-selector-panel">
      <div className="attachment-selector-list">
        {selectorItems.map((item) => (
          <AttachmentSelectorButton
            description={item.description}
            icon={item.icon}
            key={item.title}
            mode={mode}
            onClick={item.onClick}
            title={item.title}
          />
        ))}
      </div>
      {webHelpNote}
      {fileInputs}
    </InputOverlayPopup>
  );
}
