import {useI18n} from '@/layouts/i18n/useI18n';
import type {RouteInfo} from '@/store/routes';
import {
  AuditOutlined,
  BookOutlined,
  CloseCircleOutlined,
  CompassOutlined,
  ContactsOutlined,
  FileTextOutlined,
  HistoryOutlined,
  NotificationOutlined,
  ProfileOutlined,
  RobotOutlined,
  SearchOutlined,
  createIcon,
} from '@simplepoint/shared/types/icon';
import {Spin, Tag} from 'antd';
import React, {useCallback, useEffect, useId, useMemo, useRef, useState} from 'react';
import './GlobalCommandPalette.css';
import {
  type SearchCategoryKey,
  type SearchResultItem,
  type SearchSection,
  clearRecentSearchQueries,
  fetchUnifiedServerSearch,
  readRecentSearchQueries,
  saveRecentSearchQuery,
} from './globalSearchApi';
import {type OpenTabSearchItem, buildMenuSearchEntries, filterMenuSearchEntries} from './menu-search-modal';

export interface GlobalCommandPaletteProps {
  open: boolean;
  onClose: () => void;
  menus: RouteInfo[];
  openTabs: OpenTabSearchItem[];
  onNavigate: (path: string) => void;
  onAskAi?: (prompt?: string) => void;
  t: (key: string, fallback: string) => string;
}

interface CategoryMeta {
  zh: string;
  en: string;
  icon: React.ReactNode;
}

const CATEGORY_META: Record<SearchCategoryKey, CategoryMeta> = {
  navigation: {zh: '快捷导航', en: 'Quick Navigation', icon: <CompassOutlined />},
  policy: {zh: '规章制度', en: 'Policies & Rules', icon: <FileTextOutlined />},
  announcement: {zh: '通知公告', en: 'Announcements', icon: <NotificationOutlined />},
  news: {zh: '新闻动态', en: 'Company News', icon: <ProfileOutlined />},
  contact: {zh: '通讯录成员', en: 'Directory Members', icon: <ContactsOutlined />},
  approval: {zh: '审批待办', en: 'Pending Approvals', icon: <AuditOutlined />},
  knowledge: {zh: '知识库', en: 'Knowledge Base', icon: <BookOutlined />},
};

function onActivateKey(handler: () => void): React.KeyboardEventHandler {
  return event => {
    if (event.key === 'Enter' || event.key === ' ') {
      event.preventDefault();
      handler();
    }
  };
}

export const GlobalCommandPalette: React.FC<GlobalCommandPaletteProps> = ({
  open,
  onClose,
  menus,
  openTabs,
  onNavigate,
  onAskAi,
  t,
}) => {
  const {locale} = useI18n();
  const isEn = locale?.toLowerCase().startsWith('en') ?? false;
  const pickText = useCallback((zh: string, en: string) => (isEn ? en : zh), [isEn]);

  const listId = useId();
  const inputRef = useRef<HTMLInputElement | null>(null);
  const listRef = useRef<HTMLDivElement | null>(null);
  const requestSeqRef = useRef(0);

  const [keyword, setKeyword] = useState('');
  const [activeIndex, setActiveIndex] = useState(0);
  const [serverSections, setServerSections] = useState<SearchSection[]>([]);
  const [serverLoading, setServerLoading] = useState(false);
  const [recentQueries, setRecentQueries] = useState<string[]>([]);

  const menuEntries = useMemo(() => buildMenuSearchEntries(menus, openTabs, t), [menus, openTabs, t]);

  const term = keyword.trim();
  const matchedMenus = useMemo(() => filterMenuSearchEntries(menuEntries, term, term ? 8 : 12), [menuEntries, term]);

  useEffect(() => {
    if (!open) {
      setKeyword('');
      setActiveIndex(0);
      setServerSections([]);
      setServerLoading(false);
      return;
    }
    setRecentQueries(readRecentSearchQueries());
    const focusTimer = window.setTimeout(() => inputRef.current?.focus(), 20);
    return () => window.clearTimeout(focusTimer);
  }, [open]);

  // Debounced (220ms) server search with stale-request fencing & abort on close/retype.
  useEffect(() => {
    if (!open || !term) {
      setServerSections([]);
      setServerLoading(false);
      return;
    }
    const seq = ++requestSeqRef.current;
    const controller = new AbortController();
    setServerLoading(true);

    const timer = window.setTimeout(() => {
      void fetchUnifiedServerSearch(term, controller.signal)
        .then(sections => {
          if (controller.signal.aborted || requestSeqRef.current !== seq) return;
          setServerSections(sections);
        })
        .catch(() => {
          if (controller.signal.aborted || requestSeqRef.current !== seq) return;
          setServerSections([]);
        })
        .finally(() => {
          if (!controller.signal.aborted && requestSeqRef.current === seq) {
            setServerLoading(false);
          }
        });
    }, 220);

    return () => {
      window.clearTimeout(timer);
      controller.abort();
    };
  }, [open, term]);

  const sections = useMemo<SearchSection[]>(() => {
    const navItems: SearchResultItem[] = matchedMenus.map(entry => ({
      id: entry.id,
      category: 'navigation',
      title: entry.label,
      snippet: entry.breadcrumbs.length > 0 ? `${entry.breadcrumbs.join(' / ')} · ${entry.path}` : entry.path,
      path: entry.path,
      icon: entry.icon,
      openedTab: entry.openedTab,
    }));
    const all: SearchSection[] = [];
    if (navItems.length > 0) {
      all.push({key: 'navigation', items: navItems});
    }
    if (term) {
      all.push(...serverSections);
    }
    return all;
  }, [matchedMenus, serverSections, term]);

  const flatItems = useMemo(() => sections.flatMap(section => section.items), [sections]);

  useEffect(() => {
    setActiveIndex(prev => (flatItems.length === 0 ? 0 : Math.min(prev, flatItems.length - 1)));
  }, [flatItems.length]);

  useEffect(() => {
    setActiveIndex(0);
  }, [term]);

  useEffect(() => {
    if (!open || !listRef.current) return;
    const node = listRef.current.querySelector(`[data-cmd-idx="${activeIndex}"]`) as HTMLElement | null;
    node?.scrollIntoView({block: 'nearest'});
  }, [activeIndex, open]);

  const handleSelectItem = useCallback(
    (item: SearchResultItem) => {
      if (term) {
        setRecentQueries(saveRecentSearchQuery(term));
      }
      onNavigate(item.path);
      onClose();
    },
    [onClose, onNavigate, term],
  );

  const handleAskAi = useCallback(() => {
    const prompt = term || undefined;
    if (prompt) {
      setRecentQueries(saveRecentSearchQuery(prompt));
    }
    onClose();
    if (onAskAi) {
      onAskAi(prompt);
      return;
    }
    window.dispatchEvent(
      new CustomEvent('simplepoint:open-ai-copilot', {
        detail: {prompt, autoSend: Boolean(prompt)},
      }),
    );
  }, [onAskAi, onClose, term]);

  const handleKeyDown = useCallback(
    (event: React.KeyboardEvent<HTMLInputElement>) => {
      if (event.nativeEvent.isComposing || event.nativeEvent.keyCode === 229) {
        event.stopPropagation();
        return;
      }
      if (event.key === 'Escape') {
        event.preventDefault();
        onClose();
      } else if (event.key === 'ArrowDown') {
        event.preventDefault();
        if (flatItems.length > 0) {
          setActiveIndex(prev => (prev + 1) % flatItems.length);
        }
      } else if (event.key === 'ArrowUp') {
        event.preventDefault();
        if (flatItems.length > 0) {
          setActiveIndex(prev => (prev - 1 + flatItems.length) % flatItems.length);
        }
      } else if (event.key === 'Enter') {
        const selected = flatItems[activeIndex];
        if (selected) {
          event.preventDefault();
          handleSelectItem(selected);
        } else if (term) {
          event.preventDefault();
          handleAskAi();
        }
      }
    },
    [activeIndex, flatItems, handleAskAi, handleSelectItem, onClose, term],
  );

  const highlightText = useCallback(
    (text: string): React.ReactNode => {
      if (!term) return text;
      const idx = text.toLowerCase().indexOf(term.toLowerCase());
      if (idx === -1) return text;
      return (
        <>
          {text.slice(0, idx)}
          <mark className="sp-cmdp-mark">{text.slice(idx, idx + term.length)}</mark>
          {text.slice(idx + term.length)}
        </>
      );
    },
    [term],
  );

  if (!open) return null;

  let runningIndex = 0;

  return (
    <div
      className="sp-cmdp-backdrop"
      onMouseDown={event => {
        if (event.target === event.currentTarget) onClose();
      }}
    >
      <div
        className="sp-cmdp-dialog"
        role="dialog"
        aria-modal="true"
        aria-label={pickText('全局搜索与命令面板', 'Global Search & Command Palette')}
      >
        <div className="sp-cmdp-header">
          <SearchOutlined className="sp-cmdp-search-icon" />
          <input
            ref={inputRef}
            type="text"
            className="sp-cmdp-input"
            role="combobox"
            aria-autocomplete="list"
            aria-expanded={open}
            aria-controls={listId}
            aria-activedescendant={flatItems[activeIndex] ? `${listId}-${activeIndex}` : undefined}
            placeholder={pickText('搜索菜单、制度、成员、待办...', 'Search menus, policies, people, approvals...')}
            value={keyword}
            onChange={event => setKeyword(event.target.value)}
            onKeyDown={handleKeyDown}
          />
          {keyword ? (
            <div
              role="button"
              tabIndex={0}
              className="sp-cmdp-clear"
              aria-label={pickText('清空输入', 'Clear query')}
              onClick={() => {
                setKeyword('');
                inputRef.current?.focus();
              }}
              onKeyDown={onActivateKey(() => {
                setKeyword('');
                inputRef.current?.focus();
              })}
            >
              <CloseCircleOutlined />
            </div>
          ) : null}
          <div
            role="button"
            tabIndex={0}
            className="sp-cmdp-esc"
            aria-label={t('menu.search.hint.close', '关闭')}
            onClick={onClose}
            onKeyDown={onActivateKey(onClose)}
          >
            Esc
          </div>
        </div>

        {!term && recentQueries.length > 0 ? (
          <div className="sp-cmdp-recent">
            <span className="sp-cmdp-recent-label">
              <HistoryOutlined />
              {pickText('最近搜索', 'Recent')}
            </span>
            {recentQueries.map(item => (
              <div
                key={item}
                role="button"
                tabIndex={0}
                className="sp-cmdp-recent-chip"
                onClick={() => {
                  setKeyword(item);
                  inputRef.current?.focus();
                }}
                onKeyDown={onActivateKey(() => {
                  setKeyword(item);
                  inputRef.current?.focus();
                })}
              >
                {item}
              </div>
            ))}
            <div
              role="button"
              tabIndex={0}
              className="sp-cmdp-recent-clear"
              onClick={() => {
                clearRecentSearchQueries();
                setRecentQueries([]);
              }}
              onKeyDown={onActivateKey(() => {
                clearRecentSearchQueries();
                setRecentQueries([]);
              })}
            >
              {pickText('清空', 'Clear')}
            </div>
          </div>
        ) : null}

        <div
          ref={listRef}
          id={listId}
          role="listbox"
          className="sp-cmdp-body"
          aria-label={pickText('搜索结果列表', 'Search results')}
        >
          {sections.map(section => {
            const meta = CATEGORY_META[section.key];
            return (
              <div key={section.key} className="sp-cmdp-section">
                <div className="sp-cmdp-section-header">
                  {meta.icon}
                  <span>{pickText(meta.zh, meta.en)}</span>
                  <span className="sp-cmdp-section-count">{section.items.length}</span>
                </div>
                {section.items.map(item => {
                  const idx = runningIndex++;
                  const isActive = idx === activeIndex;
                  const itemIcon = item.icon ? createIcon(item.icon) : meta.icon;
                  return (
                    <div
                      key={item.id}
                      id={`${listId}-${idx}`}
                      role="option"
                      aria-selected={isActive}
                      tabIndex={-1}
                      data-cmd-idx={idx}
                      className={`sp-cmdp-item${isActive ? ' sp-cmdp-item-active' : ''}`}
                      onMouseEnter={() => setActiveIndex(idx)}
                      onClick={() => handleSelectItem(item)}
                    >
                      <span className="sp-cmdp-item-icon">{itemIcon}</span>
                      <div className="sp-cmdp-item-main">
                        <div className="sp-cmdp-item-title-row">
                          <span className="sp-cmdp-item-title">{highlightText(item.title)}</span>
                          {item.openedTab ? (
                            <Tag color="blue" variant="filled" style={{marginInlineEnd: 0, fontSize: 10, lineHeight: '17px'}}>
                              {t('menu.search.openedTab', '已打开')}
                            </Tag>
                          ) : null}
                          {item.badge ? (
                            <Tag variant="filled" style={{marginInlineEnd: 0, fontSize: 10, lineHeight: '17px'}}>
                              {item.badge}
                            </Tag>
                          ) : null}
                        </div>
                        {item.snippet ? (
                          <span className="sp-cmdp-item-snippet">{highlightText(item.snippet)}</span>
                        ) : null}
                      </div>
                      <span className="sp-cmdp-item-enter" aria-hidden="true">
                        ↵
                      </span>
                    </div>
                  );
                })}
              </div>
            );
          })}

          {serverLoading ? (
            <div className="sp-cmdp-loading-row">
              <Spin size="small" />
              <span>{pickText('正在检索制度、公告、成员与审批...', 'Searching policies, announcements, people & tasks...')}</span>
            </div>
          ) : null}

          {!serverLoading && flatItems.length === 0 ? (
            <div className="sp-cmdp-empty">
              {term
                ? pickText(`未找到与“${term}”直接匹配的内容，可按 Enter 交给 AI 助手深度分析`, `No direct match for "${term}". Press Enter to ask AI Assistant.`)
                : t('menu.search.empty', '没有匹配的菜单或页签')}
            </div>
          ) : null}
        </div>

        <div className="sp-cmdp-footer">
          <div className="sp-cmdp-hints">
            <span>
              <kbd className="sp-cmdp-hint-kbd">↑↓</kbd>
              {t('menu.search.hint.navigate', '导航')}
            </span>
            <span>
              <kbd className="sp-cmdp-hint-kbd">↵</kbd>
              {t('menu.search.hint.open', '打开')}
            </span>
            <span>
              <kbd className="sp-cmdp-hint-kbd">Esc</kbd>
              {t('menu.search.hint.close', '关闭')}
            </span>
            <span>
              {flatItems.length} {t('menu.search.hint.results', '个结果')}
            </span>
          </div>

          <div className="sp-cmdp-ai-bar">
            <div
              role="button"
              tabIndex={0}
              className="sp-cmdp-ai-trigger"
              onClick={handleAskAi}
              onKeyDown={onActivateKey(handleAskAi)}
            >
              <RobotOutlined />
              <span>
                {term
                  ? pickText(`交给 AI 助手深度分析：“${term.slice(0, 16)}”`, `Deep-analyze with AI: "${term.slice(0, 16)}"`)
                  : pickText('交给 AI 助手深度分析', 'Deep-analyze with AI Assistant')}
              </span>
            </div>
          </div>
        </div>
      </div>
    </div>
  );
};

export default GlobalCommandPalette;
