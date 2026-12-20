import {CheckOutlined, CopyOutlined} from '@ant-design/icons';
import {isValidElement, type ReactElement, type ReactNode, useCallback, useMemo, useState} from 'react';
import ReactMarkdown, {type Components} from 'react-markdown';
import remarkGfm from 'remark-gfm';
import './SafeMarkdown.css';

export interface SafeMarkdownProps {
  content: string;
  onNavigate?: (path: string) => void;
  compact?: boolean;
  className?: string;
}

function isSafeHref(href: string): boolean {
  const trimmed = href.trim();
  if (!trimmed) return false;
  if (trimmed.startsWith('#')) return true;
  if (trimmed.startsWith('/') && !trimmed.startsWith('//')) return true;
  const lower = trimmed.toLowerCase();
  return lower.startsWith('https://') || lower.startsWith('http://');
}

function transformSafeUrl(url: string): string {
  const trimmed = (url ?? '').trim();
  return isSafeHref(trimmed) ? trimmed : '';
}

function extractText(node: ReactNode): string {
  if (typeof node === 'string' || typeof node === 'number') return String(node);
  if (Array.isArray(node)) return node.map(extractText).join('');
  if (isValidElement<{children?: ReactNode}>(node)) {
    return extractText(node.props.children);
  }
  return '';
}

function CodeBlockFrame({children}: {children?: ReactNode}) {
  const [copied, setCopied] = useState(false);

  const {language, codeText} = useMemo(() => {
    const child = Array.isArray(children) ? children[0] : children;
    if (isValidElement<{className?: string; children?: ReactNode}>(child)) {
      const cls = child.props.className ?? '';
      const langMatch = /language-([a-zA-Z0-9_+-]+)/.exec(cls);
      const raw = extractText(child.props.children).replace(/\n$/, '');
      return {language: langMatch?.[1] ?? 'text', codeText: raw};
    }
    return {language: 'text', codeText: extractText(children).replace(/\n$/, '')};
  }, [children]);

  const handleCopy = useCallback(async () => {
    try {
      if (navigator.clipboard?.writeText) {
        await navigator.clipboard.writeText(codeText);
      } else {
        const el = document.createElement('textarea');
        el.value = codeText;
        el.style.position = 'fixed';
        el.style.opacity = '0';
        document.body.appendChild(el);
        el.select();
        document.execCommand('copy');
        document.body.removeChild(el);
      }
      setCopied(true);
      window.setTimeout(() => setCopied(false), 1800);
    } catch {
      // Ignore clipboard permission failures gracefully.
    }
  }, [codeText]);

  return (
    <div className="sp-md-codeblock">
      <div className="sp-md-codeblock-header">
        <span className="sp-md-codeblock-lang">{language}</span>
        <button
          type="button"
          className="sp-md-codeblock-copy"
          onClick={() => void handleCopy()}
          aria-label="Copy code"
        >
          {copied ? <CheckOutlined /> : <CopyOutlined />}
          <span>{copied ? 'Copied' : 'Copy'}</span>
        </button>
      </div>
      <pre className="sp-md-codeblock-pre">
        <code>{codeText}</code>
      </pre>
    </div>
  );
}

/**
 * Safe GFM Markdown renderer powered by react-markdown + remark-gfm.
 * Enforces zero raw HTML execution (`skipHtml`) and strict protocol sanitization (`http/https/relative`).
 */
export default function SafeMarkdown({content, onNavigate, compact, className}: SafeMarkdownProps) {
  const components = useMemo<Components>(
    () => ({
      a: ({href, children, ...rest}) => {
        const safe = href ? transformSafeUrl(href) : '';
        if (!safe) {
          return <span>{children}</span>;
        }
        const internal = safe.startsWith('/') && !safe.startsWith('//');
        return (
          <a
            {...rest}
            href={internal ? `#${safe}` : safe}
            target={internal || safe.startsWith('#') ? undefined : '_blank'}
            rel={internal || safe.startsWith('#') ? undefined : 'noopener noreferrer'}
            onClick={
              internal && onNavigate
                ? event => {
                    if (event.button !== 0 || event.ctrlKey || event.metaKey || event.shiftKey || event.altKey) return;
                    event.preventDefault();
                    onNavigate(safe);
                  }
                : undefined
            }
          >
            {children}
          </a>
        );
      },
      img: ({src, alt, ...rest}) => {
        const safe = src ? transformSafeUrl(src) : '';
        if (!safe || safe.startsWith('#')) return null;
        return <img {...rest} src={safe} alt={alt ?? ''} loading="lazy" />;
      },
      pre: ({children}) => <CodeBlockFrame>{children as ReactElement}</CodeBlockFrame>,
      table: ({children, ...rest}) => (
        <div className="sp-md-table-wrap">
          <table {...rest}>{children}</table>
        </div>
      ),
      input: ({type, checked, ...rest}) => {
        if (type === 'checkbox') {
          return <input {...rest} type="checkbox" checked={Boolean(checked)} disabled readOnly />;
        }
        return null;
      },
    }),
    [onNavigate],
  );

  const normalized = (content ?? '').replace(/\r\n/g, '\n');
  const rootClass = ['sp-portal-md', compact ? 'sp-portal-md-compact' : '', className ?? '']
    .filter(Boolean)
    .join(' ');

  return (
    <div className={rootClass}>
      <ReactMarkdown skipHtml remarkPlugins={[remarkGfm]} urlTransform={transformSafeUrl} components={components}>
        {normalized}
      </ReactMarkdown>
    </div>
  );
}
