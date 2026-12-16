import type {ReactNode} from 'react';

export interface SafeMarkdownProps {
  content: string;
  onNavigate?: (path: string) => void;
}

function isSafeHref(href: string): boolean {
  const trimmed = href.trim();
  if (!trimmed) return false;
  if (trimmed.startsWith('/') && !trimmed.startsWith('//')) return true;
  const lower = trimmed.toLowerCase();
  return lower.startsWith('https://') || lower.startsWith('http://');
}

/** Parses inline bold (**text**), code (`code`), and safe links ([label](url)) without HTML injection. */
function renderInline(line: string, onNavigate?: (path: string) => void): ReactNode[] {
  const nodes: ReactNode[] = [];
  const tokenRegex = /(\*\*[^*]+\*\*|`[^`]+`|\[[^\]]+\]\([^)]+\))/g;
  let lastIndex = 0;
  let match: RegExpExecArray | null;
  let key = 0;

  while ((match = tokenRegex.exec(line)) !== null) {
    if (match.index > lastIndex) {
      nodes.push(line.slice(lastIndex, match.index));
    }
    const token = match[0];
    if (token.startsWith('**') && token.endsWith('**')) {
      nodes.push(<strong key={key++}>{token.slice(2, -2)}</strong>);
    } else if (token.startsWith('`') && token.endsWith('`')) {
      nodes.push(<code key={key++} className="sp-portal-md-code">{token.slice(1, -1)}</code>);
    } else if (token.startsWith('[')) {
      const splitIdx = token.indexOf('](');
      const label = token.slice(1, splitIdx);
      const href = token.slice(splitIdx + 2, -1).trim();
      if (isSafeHref(href)) {
        const internal = href.startsWith('/');
        nodes.push(
          <a
            key={key++}
            href={internal ? `#${href}` : href}
            target={internal ? undefined : '_blank'}
            rel={internal ? undefined : 'noopener noreferrer'}
            onClick={
              internal && onNavigate
                ? event => {
                    if (event.button !== 0 || event.ctrlKey || event.metaKey || event.shiftKey || event.altKey) return;
                    event.preventDefault();
                    onNavigate(href);
                  }
                : undefined
            }
          >
            {label}
          </a>,
        );
      } else {
        nodes.push(label);
      }
    }
    lastIndex = match.index + token.length;
  }

  if (lastIndex < line.length) {
    nodes.push(line.slice(lastIndex));
  }
  return nodes;
}

/**
 * Pure React Markdown renderer with zero raw HTML execution and strict protocol sanitization.
 */
export default function SafeMarkdown({content, onNavigate}: SafeMarkdownProps) {
  const lines = content.replace(/\r\n/g, '\n').split('\n');
  const blocks: ReactNode[] = [];
  let listItems: ReactNode[] = [];
  let key = 0;

  const flushList = () => {
    if (listItems.length > 0) {
      blocks.push(<ul key={`ul_${key++}`} className="sp-portal-md-list">{listItems}</ul>);
      listItems = [];
    }
  };

  for (const rawLine of lines) {
    const line = rawLine.trimEnd();
    if (!line.trim()) {
      flushList();
      continue;
    }
    if (line.startsWith('### ')) {
      flushList();
      blocks.push(<h4 key={`h4_${key++}`} className="sp-portal-md-h4">{renderInline(line.slice(4), onNavigate)}</h4>);
    } else if (line.startsWith('## ')) {
      flushList();
      blocks.push(<h3 key={`h3_${key++}`} className="sp-portal-md-h3">{renderInline(line.slice(3), onNavigate)}</h3>);
    } else if (line.startsWith('# ')) {
      flushList();
      blocks.push(<h2 key={`h2_${key++}`} className="sp-portal-md-h2">{renderInline(line.slice(2), onNavigate)}</h2>);
    } else if (line.startsWith('> ')) {
      flushList();
      blocks.push(
        <blockquote key={`bq_${key++}`} className="sp-portal-md-quote">
          {renderInline(line.slice(2), onNavigate)}
        </blockquote>,
      );
    } else if (/^[-*]\s+/.test(line)) {
      listItems.push(<li key={`li_${key++}`}>{renderInline(line.replace(/^[-*]\s+/, ''), onNavigate)}</li>);
    } else if (/^\d+\.\s+/.test(line)) {
      listItems.push(<li key={`li_${key++}`}>{renderInline(line.replace(/^\d+\.\s+/, ''), onNavigate)}</li>);
    } else if (line === '---' || line === '***') {
      flushList();
      blocks.push(<hr key={`hr_${key++}`} className="sp-portal-md-hr" />);
    } else {
      flushList();
      blocks.push(<p key={`p_${key++}`} className="sp-portal-md-p">{renderInline(line, onNavigate)}</p>);
    }
  }
  flushList();

  return <div className="sp-portal-md">{blocks}</div>;
}
