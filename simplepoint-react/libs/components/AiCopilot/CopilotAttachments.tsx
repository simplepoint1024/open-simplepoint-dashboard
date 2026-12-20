import {
  CloseOutlined,
  FileExcelOutlined,
  FileImageOutlined,
  FileMarkdownOutlined,
  FileOutlined,
  FilePdfOutlined,
  FileTextOutlined,
  FileWordOutlined,
} from '@ant-design/icons';
import React from 'react';
import type {ChatAttachment, MessageAttachmentMeta} from './types';

export const MAX_CHAT_ATTACHMENTS = 5;
export const MAX_CHAT_ATTACHMENT_BYTES = 5 * 1024 * 1024;
export const CHAT_ATTACHMENT_ACCEPT = 'image/*,.pdf,.txt,.md,.csv,.json,.docx,.xlsx';

const DOCUMENT_EXTENSIONS = new Set(['pdf', 'txt', 'md', 'csv', 'json', 'docx', 'xlsx']);
const IMAGE_EXTENSIONS = new Set(['png', 'jpg', 'jpeg', 'gif', 'webp', 'bmp', 'svg', 'avif']);

export interface PendingAttachment {
  id: string;
  fileName: string;
  mimeType: string;
  size: number;
  kind: 'IMAGE' | 'DOCUMENT';
  base64Data: string;
}

export interface UiAttachmentMeta extends MessageAttachmentMeta {
  previewDataUrl?: string;
}

function getExtension(fileName: string): string {
  const idx = fileName.lastIndexOf('.');
  return idx >= 0 ? fileName.slice(idx + 1).toLowerCase() : '';
}

function inferAttachmentKind(file: File): 'IMAGE' | 'DOCUMENT' | null {
  const mime = (file.type || '').toLowerCase();
  const ext = getExtension(file.name);
  if (mime.startsWith('image/') || IMAGE_EXTENSIONS.has(ext)) {
    return 'IMAGE';
  }
  if (
    DOCUMENT_EXTENSIONS.has(ext) ||
    mime === 'application/pdf' ||
    mime === 'text/plain' ||
    mime === 'text/markdown' ||
    mime === 'text/csv' ||
    mime === 'application/json' ||
    mime === 'application/vnd.openxmlformats-officedocument.wordprocessingml.document' ||
    mime === 'application/vnd.openxmlformats-officedocument.spreadsheetml.sheet'
  ) {
    return 'DOCUMENT';
  }
  return null;
}

export function formatAttachmentSize(bytes?: number | null): string {
  if (typeof bytes !== 'number' || !Number.isFinite(bytes) || bytes < 0) return '';
  if (bytes < 1024) return `${bytes} B`;
  if (bytes < 1024 * 1024) return `${(bytes / 1024).toFixed(1)} KB`;
  return `${(bytes / (1024 * 1024)).toFixed(2)} MB`;
}

function readFileAsDataUrl(file: File): Promise<string> {
  return new Promise((resolve, reject) => {
    const reader = new FileReader();
    reader.onload = () => {
      if (typeof reader.result === 'string' && reader.result.length > 0) {
        resolve(reader.result);
      } else {
        reject(new Error(`Failed to read file: ${file.name}`));
      }
    };
    reader.onerror = () => reject(new Error(`Failed to read file: ${file.name}`));
    reader.readAsDataURL(file);
  });
}

export async function readFilesAsAttachments(
  files: File[],
  existingCount: number,
  t: (key: string, fallback?: string) => string,
): Promise<{added: PendingAttachment[]; errors: string[]}> {
  const added: PendingAttachment[] = [];
  const errors: string[] = [];
  let remaining = Math.max(0, MAX_CHAT_ATTACHMENTS - existingCount);

  for (const file of files) {
    if (remaining <= 0) {
      errors.push(
        t('ai.copilot.attachments.maxCount', `单轮对话最多上传 ${MAX_CHAT_ATTACHMENTS} 个附件`),
      );
      break;
    }
    const kind = inferAttachmentKind(file);
    if (!kind) {
      errors.push(
        `${file.name}: ${t('ai.copilot.attachments.unsupportedType', '不支持的文件类型（支持图片与 PDF/TXT/MD/CSV/JSON/DOCX/XLSX）')}`,
      );
      continue;
    }
    if (file.size <= 0) {
      errors.push(`${file.name}: ${t('ai.copilot.attachments.emptyFile', '附件内容不能为空')}`);
      continue;
    }
    if (file.size > MAX_CHAT_ATTACHMENT_BYTES) {
      errors.push(`${file.name}: ${t('ai.copilot.attachments.maxSize', '单个附件大小不能超过 5 MB')}`);
      continue;
    }
    try {
      const base64Data = await readFileAsDataUrl(file);
      added.push({
        id: `att-${Date.now()}-${Math.random().toString(36).slice(2, 8)}`,
        fileName: file.name,
        mimeType: file.type || (kind === 'IMAGE' ? 'image/png' : 'application/octet-stream'),
        size: file.size,
        kind,
        base64Data,
      });
      remaining -= 1;
    } catch {
      errors.push(`${file.name}: ${t('ai.copilot.attachments.readFailed', '读取附件内容失败')}`);
    }
  }
  return {added, errors};
}

export function toChatAttachment(att: PendingAttachment): ChatAttachment {
  return {
    objectId: null,
    fileName: att.fileName,
    mimeType: att.mimeType,
    size: att.size,
    kind: att.kind,
    base64Data: att.base64Data,
  };
}

export function toUiAttachmentMeta(att: PendingAttachment): UiAttachmentMeta {
  return {
    objectId: null,
    fileName: att.fileName,
    mimeType: att.mimeType,
    size: att.size,
    kind: att.kind,
    previewDataUrl: att.kind === 'IMAGE' ? att.base64Data : undefined,
  };
}

function AttachmentIcon({fileName, kind}: {fileName: string; kind?: string}) {
  if (kind === 'IMAGE') return <FileImageOutlined />;
  const ext = getExtension(fileName);
  if (ext === 'pdf') return <FilePdfOutlined />;
  if (ext === 'md') return <FileMarkdownOutlined />;
  if (ext === 'docx') return <FileWordOutlined />;
  if (ext === 'xlsx' || ext === 'csv') return <FileExcelOutlined />;
  if (ext === 'txt' || ext === 'json') return <FileTextOutlined />;
  return <FileOutlined />;
}

export const PendingAttachmentStrip: React.FC<{
  attachments: PendingAttachment[];
  disabled?: boolean;
  onRemove: (id: string) => void;
  removeLabel: string;
}> = ({attachments, disabled, onRemove, removeLabel}) => {
  if (attachments.length === 0) return null;
  return (
    <div className="sp-ag-att-strip">
      {attachments.map(att => (
        <div key={att.id} className="sp-ag-att-chip" title={att.fileName}>
          {att.kind === 'IMAGE' ? (
            <img src={att.base64Data} alt={att.fileName} className="sp-ag-att-thumb" />
          ) : (
            <span className="sp-ag-att-file-icon" aria-hidden="true">
              <AttachmentIcon fileName={att.fileName} kind={att.kind} />
            </span>
          )}
          <span className="sp-ag-att-info">
            <span className="sp-ag-att-name">{att.fileName}</span>
            <span className="sp-ag-att-size">{formatAttachmentSize(att.size)}</span>
          </span>
          <button
            type="button"
            className="sp-ag-att-remove"
            disabled={disabled}
            aria-label={`${removeLabel} ${att.fileName}`}
            onClick={() => onRemove(att.id)}
          >
            <CloseOutlined />
          </button>
        </div>
      ))}
    </div>
  );
};

export const MessageAttachmentBadges: React.FC<{attachments?: UiAttachmentMeta[]}> = ({attachments}) => {
  if (!attachments || attachments.length === 0) return null;
  return (
    <div className="sp-ag-user-att-list">
      {attachments.map((att, idx) => (
        <span key={`${att.objectId ?? att.fileName}-${idx}`} className="sp-ag-user-att-badge" title={att.fileName}>
          {att.previewDataUrl ? (
            <img src={att.previewDataUrl} alt={att.fileName} className="sp-ag-user-att-thumb" />
          ) : (
            <span className="sp-ag-user-att-icon" aria-hidden="true">
              <AttachmentIcon fileName={att.fileName} kind={att.kind} />
            </span>
          )}
          <span className="sp-ag-user-att-name">{att.fileName}</span>
          {att.size ? <span className="sp-ag-user-att-size">{formatAttachmentSize(att.size)}</span> : null}
        </span>
      ))}
    </div>
  );
};
