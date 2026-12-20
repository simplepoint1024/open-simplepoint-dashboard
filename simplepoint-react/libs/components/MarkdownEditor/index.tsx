import {
  BoldOutlined,
  CodeOutlined,
  ColumnWidthOutlined,
  EditOutlined,
  EyeOutlined,
  ItalicOutlined,
  LinkOutlined,
  MinusOutlined,
  OrderedListOutlined,
  TableOutlined,
  UnorderedListOutlined,
} from '@ant-design/icons';
import {useI18n} from '@simplepoint/shared/hooks/useI18n';
import {Segmented, Tooltip} from 'antd';
import {useCallback, useMemo, useRef, useState} from 'react';
import SafeMarkdown from '../Portal/SafeMarkdown';
import './style.css';

export type MarkdownEditorMode = 'source' | 'split' | 'preview';

export interface MarkdownEditorProps {
  id?: string;
  value?: string;
  onChange?: (next: string) => void;
  defaultMode?: MarkdownEditorMode;
  minHeight?: number;
  maxHeight?: number;
  placeholder?: string;
  disabled?: boolean;
  readOnly?: boolean;
  compactPreview?: boolean;
}

interface SnippetAction {
  key: string;
  label: string;
  title: string;
  icon?: React.ReactNode;
  before: string;
  after?: string;
  placeholder?: string;
  block?: boolean;
}

export default function MarkdownEditor({
  id,
  value = '',
  onChange,
  defaultMode = 'split',
  minHeight = 360,
  maxHeight = 560,
  placeholder,
  disabled = false,
  readOnly = false,
  compactPreview = false,
}: MarkdownEditorProps) {
  const {t} = useI18n();
  const [mode, setMode] = useState<MarkdownEditorMode>(defaultMode);
  const textareaRef = useRef<HTMLTextAreaElement>(null);
  const previewRef = useRef<HTMLDivElement>(null);

  const editable = !disabled && !readOnly;
  const text = value ?? '';

  const applySnippet = useCallback(
    (action: SnippetAction) => {
      if (!editable || !onChange) return;
      const el = textareaRef.current;
      const start = el ? el.selectionStart : text.length;
      const end = el ? el.selectionEnd : text.length;
      const selected = text.slice(start, end) || action.placeholder || '';
      const prefixNeedsBreak = action.block && start > 0 && text[start - 1] !== '\n' ? '\n\n' : '';
      const inserted = `${prefixNeedsBreak}${action.before}${selected}${action.after ?? ''}`;
      const next = `${text.slice(0, start)}${inserted}${text.slice(end)}`;
      onChange(next);
      window.requestAnimationFrame(() => {
        if (!textareaRef.current) return;
        const cursorStart = start + prefixNeedsBreak.length + action.before.length;
        const cursorEnd = cursorStart + selected.length;
        textareaRef.current.focus();
        textareaRef.current.setSelectionRange(cursorStart, cursorEnd);
      });
    },
    [editable, onChange, text],
  );

  const handleSourceScroll = useCallback(() => {
    if (mode !== 'split') return;
    const src = textareaRef.current;
    const dst = previewRef.current;
    if (!src || !dst) return;
    const maxSrc = src.scrollHeight - src.clientHeight;
    const maxDst = dst.scrollHeight - dst.clientHeight;
    if (maxSrc <= 0 || maxDst <= 0) return;
    dst.scrollTop = (src.scrollTop / maxSrc) * maxDst;
  }, [mode]);

  const actions = useMemo<SnippetAction[]>(
    () => [
      {
        key: 'h2',
        label: 'H2',
        title: t('markdown.editor.heading', '二级标题'),
        before: '## ',
        placeholder: t('markdown.editor.headingPlaceholder', '标题内容'),
        block: true,
      },
      {
        key: 'bold',
        label: '',
        title: t('markdown.editor.bold', '加粗'),
        icon: <BoldOutlined />,
        before: '**',
        after: '**',
        placeholder: t('markdown.editor.boldPlaceholder', '重点文字'),
      },
      {
        key: 'italic',
        label: '',
        title: t('markdown.editor.italic', '斜体'),
        icon: <ItalicOutlined />,
        before: '*',
        after: '*',
        placeholder: t('markdown.editor.italicPlaceholder', '强调文字'),
      },
      {
        key: 'ul',
        label: '',
        title: t('markdown.editor.bulletList', '无序列表'),
        icon: <UnorderedListOutlined />,
        before: '- ',
        placeholder: t('markdown.editor.listItemPlaceholder', '列表项'),
        block: true,
      },
      {
        key: 'ol',
        label: '',
        title: t('markdown.editor.orderedList', '有序列表'),
        icon: <OrderedListOutlined />,
        before: '1. ',
        placeholder: t('markdown.editor.listItemPlaceholder', '步骤项'),
        block: true,
      },
      {
        key: 'quote',
        label: '“”',
        title: t('markdown.editor.quote', '引用'),
        before: '> ',
        placeholder: t('markdown.editor.quotePlaceholder', '引用说明'),
        block: true,
      },
      {
        key: 'code',
        label: '',
        title: t('markdown.editor.codeBlock', '代码块'),
        icon: <CodeOutlined />,
        before: '```text\n',
        after: '\n```',
        placeholder: t('markdown.editor.codePlaceholder', '代码或配置片段'),
        block: true,
      },
      {
        key: 'table',
        label: '',
        title: t('markdown.editor.table', '表格'),
        icon: <TableOutlined />,
        before: '| 列1 | 列2 | 列3 |\n| --- | --- | --- |\n| 内容 | 内容 | 内容 |',
        placeholder: '',
        block: true,
      },
      {
        key: 'link',
        label: '',
        title: t('markdown.editor.link', '链接'),
        icon: <LinkOutlined />,
        before: '[',
        after: '](https://)',
        placeholder: t('markdown.editor.linkPlaceholder', '链接标题'),
      },
      {
        key: 'hr',
        label: '',
        title: t('markdown.editor.divider', '分割线'),
        icon: <MinusOutlined />,
        before: '---\n',
        placeholder: '',
        block: true,
      },
    ],
    [t],
  );

  const modeOptions = useMemo(
    () => [
      {
        value: 'source' as const,
        label: t('markdown.editor.mode.source', '原文'),
        icon: <EditOutlined />,
      },
      {
        value: 'split' as const,
        label: t('markdown.editor.mode.split', '即时'),
        icon: <ColumnWidthOutlined />,
      },
      {
        value: 'preview' as const,
        label: t('markdown.editor.mode.preview', '预览'),
        icon: <EyeOutlined />,
      },
    ],
    [t],
  );

  const lineCount = text ? text.split('\n').length : 0;

  return (
    <div className={`sp-md-editor${disabled ? ' sp-md-editor-disabled' : ''}`}>
      <div className="sp-md-editor-toolbar">
        <div className="sp-md-editor-actions">
          {actions.map((action, idx) => (
            <span key={action.key} style={{display: 'inline-flex', alignItems: 'center'}}>
              {idx === 3 || idx === 6 ? <span className="sp-md-editor-sep" /> : null}
              <Tooltip title={action.title}>
                <button
                  type="button"
                  className="sp-md-editor-toolbtn"
                  disabled={!editable || mode === 'preview'}
                  aria-label={action.title}
                  onClick={() => applySnippet(action)}
                >
                  {action.icon ?? action.label}
                </button>
              </Tooltip>
            </span>
          ))}
        </div>
        <Segmented
          size="small"
          value={mode}
          options={modeOptions}
          onChange={next => setMode(next as MarkdownEditorMode)}
        />
      </div>

      <div
        className={`sp-md-editor-body mode-${mode}`}
        style={{minHeight, height: Math.min(Math.max(minHeight, 380), maxHeight)}}
      >
        {mode !== 'preview' ? (
          <div className="sp-md-editor-pane sp-md-editor-pane-source">
            {mode === 'split' ? (
              <div className="sp-md-editor-pane-header">
                <span>{t('markdown.editor.sourceHeader', 'Markdown 原文')}</span>
              </div>
            ) : null}
            <textarea
              id={id}
              ref={textareaRef}
              className="sp-md-editor-textarea"
              value={text}
              disabled={disabled}
              readOnly={readOnly}
              placeholder={
                placeholder ??
                t('markdown.editor.placeholder', '请输入 Markdown 正文，支持标题、表格、代码块、列表与引用...')
              }
              onScroll={handleSourceScroll}
              onChange={event => onChange?.(event.target.value)}
            />
          </div>
        ) : null}

        {mode !== 'source' ? (
          <div className="sp-md-editor-pane sp-md-editor-pane-preview">
            {mode === 'split' ? (
              <div className="sp-md-editor-pane-header">
                <span>{t('markdown.editor.previewHeader', '实时渲染预览')}</span>
              </div>
            ) : null}
            <div ref={previewRef} className="sp-md-editor-preview">
              {text.trim() ? (
                <SafeMarkdown content={text} compact={compactPreview} />
              ) : (
                <div className="sp-md-editor-empty">
                  {t('markdown.editor.emptyPreview', '左侧输入 Markdown 后，此处将实时渲染预览效果')}
                </div>
              )}
            </div>
          </div>
        ) : null}
      </div>

      <div className="sp-md-editor-footer">
        <span>{t('markdown.editor.gfmHint', '支持 GFM 表格、代码块、任务列表与安全链接')}</span>
        <span>
          {lineCount} {t('markdown.editor.lines', '行')} · {text.length} {t('markdown.editor.chars', '字')}
        </span>
      </div>
    </div>
  );
}
