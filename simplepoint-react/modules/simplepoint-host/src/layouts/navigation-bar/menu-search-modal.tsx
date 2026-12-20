import React, {useCallback, useEffect, useId, useMemo, useRef, useState} from 'react';
import {Input, List, Modal, Tag, Typography, type InputRef} from 'antd';
import {SearchOutlined} from '@simplepoint/shared/types/icon';
import {createIcon} from '@simplepoint/shared/types/icon';
import {openGlobalAiCopilot} from '@simplepoint/components/AiCopilot/pageContext';
import TableActions from '@simplepoint/components/Table/Actions';
import type {RouteInfo} from '@/store/routes';
import {flattenRoutes} from '@/store/routes';

interface MenuSearchModalProps {
  open: boolean;
  onClose: () => void;
  menus: RouteInfo[];
  openTabs: OpenTabSearchItem[];
  onNavigate: (path: string) => void;
  t: (key: string, fallback: string) => string;
}

interface OpenTabSearchItem {
  path: string;
  label: string;
  icon?: string;
}

type SearchItem = RouteInfo & {
  openedTab?: boolean;
};

const MenuSearchModal: React.FC<MenuSearchModalProps> = ({
  open,
  onClose,
  menus,
  openTabs,
  onNavigate,
  t,
}) => {
  const listId = useId();
  const [keyword, setKeyword] = useState('');
  const [activeIndex, setActiveIndex] = useState(0);
  const inputRef = useRef<InputRef>(null);
  const listRef = useRef<HTMLDivElement | null>(null);

  const leafMenus = useMemo(() => flattenRoutes(menus), [menus]);
  const searchItems = useMemo<SearchItem[]>(() => {
    const openedPaths = new Set(openTabs.map(tab => tab.path));
    return [
      ...openTabs.map(tab => ({
        path: tab.path,
        label: tab.label,
        icon: tab.icon,
        openedTab: true,
      })),
      ...leafMenus
        .filter(menu => menu.routeKind !== 'divider' && menu.path && !openedPaths.has(menu.path))
        .map(menu => ({...menu, openedTab: false})),
    ];
  }, [leafMenus, openTabs]);

  const term = keyword.trim();
  const filtered = useMemo(() => {
    if (!term) return searchItems;
    const lower = term.toLowerCase();
    return searchItems.filter(m => {
      const label = (m.openedTab
        ? (m.label || m.title || '')
        : t(m.title || '', m.label || m.title || '')).toLowerCase();
      const path = (m.path || '').toLowerCase();
      return label.includes(lower) || path.includes(lower);
    });
  }, [term, searchItems, t]);

  const visibleResults = useMemo(() => filtered.slice(0, 50), [filtered]);
  useEffect(() => { setActiveIndex(0); }, [visibleResults]);

  useEffect(() => {
    if (!open) {
      setKeyword('');
      setActiveIndex(0);
    }
  }, [open]);

  // 高亮关键词
  const highlightText = useCallback((text: string): React.ReactNode => {
    if (!term) return text;
    const idx = text.toLowerCase().indexOf(term.toLowerCase());
    if (idx === -1) return text;
    return (
      <>
        {text.slice(0, idx)}
        <mark style={{ background: 'rgba(22,119,255,0.15)', color: 'var(--ant-color-primary,#1677ff)', padding: 0, borderRadius: 2 }}>
          {text.slice(idx, idx + term.length)}
        </mark>
        {text.slice(idx + term.length)}
      </>
    );
  }, [term]);

  // 自动滚动 active 项到可见区域
  useEffect(() => {
    if (!listRef.current) return;
    const item = listRef.current.querySelector(`[data-idx="${activeIndex}"]`) as HTMLElement | null;
    item?.scrollIntoView({ block: 'nearest' });
  }, [activeIndex]);

  const handleSelect = useCallback((menu: SearchItem) => {
    if (menu.path) {
      onNavigate(menu.path);
      onClose();
    }
  }, [onNavigate, onClose]);

  const handleKeyDown = useCallback((e: React.KeyboardEvent) => {
    if (e.nativeEvent.isComposing || e.nativeEvent.keyCode === 229) {
      e.stopPropagation();
      return;
    }
    if (e.key === 'ArrowDown') {
      e.preventDefault();
      setActiveIndex(prev => Math.max(0, Math.min(prev + 1, visibleResults.length - 1)));
    } else if (e.key === 'ArrowUp') {
      e.preventDefault();
      setActiveIndex(prev => Math.max(prev - 1, 0));
    } else if (e.key === 'Enter' && visibleResults[activeIndex]) {
      handleSelect(visibleResults[activeIndex]);
    }
  }, [visibleResults, activeIndex, handleSelect]);

  return (
    <Modal
      className="nb-menu-search"
      open={open}
      afterOpenChange={isOpen => {if (isOpen) inputRef.current?.focus();}}
      onCancel={onClose}
      footer={null}
      closable={false}
      width={520}
      styles={{
        body: { padding: 0 },
        container: { padding: 0, borderRadius: 'var(--nb-search-dialog-radius, 8px)', overflow: 'hidden' },
      }}
    >
      {/* 搜索输入 */}
      <div style={{ padding: '12px 16px', borderBottom: '1px solid var(--ant-color-border-secondary, rgba(0,0,0,0.06))' }}>
        <Input
          ref={inputRef}
          role="combobox"
          aria-autocomplete="list"
          aria-expanded={open}
          aria-controls={listId}
          aria-activedescendant={visibleResults[activeIndex] ? `${listId}-${activeIndex}` : undefined}
          size="large"
          prefix={<SearchOutlined style={{ color: 'var(--ant-color-text-quaternary)', fontSize: 16 }} />}
          placeholder={t('menu.search.placeholder', '搜索菜单或已打开页签…')}
          value={keyword}
          onChange={e => setKeyword(e.target.value)}
          onKeyDown={handleKeyDown}
          allowClear
          bordered={false}
          style={{ fontSize: 15, padding: 'var(--nb-search-input-padding, 0)' }}
        />
      </div>

      {/* 结果列表 */}
      <div ref={listRef} id={listId} role="listbox" aria-label={t('menu.search.placeholder', '搜索菜单或已打开页签…')}
        style={{ maxHeight: 380, overflow: 'auto', padding: '4px 0' }}>
        <List
          size="small"
          dataSource={visibleResults}
          locale={{ emptyText: (
            <div style={{ padding: '32px 0', textAlign: 'center', opacity: 0.4 }}>
              {t('menu.search.empty', '没有匹配的菜单或页签')}
            </div>
          )}}
          renderItem={(item, index) => (
            <List.Item
              key={item.path || String(item.id)}
              id={`${listId}-${index}`}
              role="option"
              aria-selected={index === activeIndex}
              data-idx={index}
              onClick={() => handleSelect(item)}
              onMouseEnter={() => setActiveIndex(index)}
              style={{
                cursor: 'pointer',
                padding: '6px 16px',
                margin: '0 4px',
                borderRadius: 4,
                background: index === activeIndex ? 'var(--ant-color-primary-bg, #e6f4ff)' : 'transparent',
                borderBottom: 'none',
                transition: 'background 0.12s',
              }}
            >
              <List.Item.Meta
                avatar={item.icon
                  ? <span style={{ fontSize: 16, opacity: 0.75 }}>{createIcon(item.icon)}</span>
                  : undefined
                }
                title={
                  <span style={{ display: 'flex', alignItems: 'center', gap: 8, fontSize: 13, fontWeight: index === activeIndex ? 600 : 400 }}>
                    {highlightText(item.openedTab
                      ? (item.label || item.title || '')
                      : t(item.title || '', item.label || item.title || ''))}
                    {item.openedTab ? (
                      <Tag color="blue" bordered={false} style={{marginInlineEnd: 0, fontSize: 10, lineHeight: '18px'}}>
                        {t('menu.search.openedTab', '已打开')}
                      </Tag>
                    ) : null}
                  </span>
                }
                description={
                  <Typography.Text type="secondary" style={{ fontSize: 11 }}>
                    {highlightText(item.path || '')}
                  </Typography.Text>
                }
              />
            </List.Item>
          )}
        />
      </div>

      {/* 底部快捷键说明 */}
      <div style={{
        padding: '6px 16px',
        borderTop: '1px solid var(--ant-color-border-secondary, rgba(0,0,0,0.06))',
        fontSize: 11,
        display: 'flex',
        alignItems: 'center',
        gap: 12,
      }}>
        <span style={{opacity: 0.45}}>↑↓ {t('menu.search.hint.navigate', '导航')}</span>
        <span style={{opacity: 0.45}}>↵ {t('menu.search.hint.open', '打开')}</span>
        <span style={{opacity: 0.45}}>Esc {t('menu.search.hint.close', '关闭')}</span>
        <TableActions
          selectedKeys={[]}
          selectedRows={[]}
          buttons={[
            {
              key: 'askAi',
              sort: 0,
              type: 'link',
              size: 'small',
              icon: 'RobotOutlined',
              text: term ? `${t('ai.copilot.askAi', '向 AI 助手提问')}：“${term.slice(0, 18)}”` : t('ai.copilot.askAi', '向 AI 助手提问'),
              onClick: () => {
                const q = term;
                onClose();
                openGlobalAiCopilot({prompt: q || undefined, autoSend: Boolean(q)});
              },
            },
          ]}
        />
        <span style={{ marginLeft: 'auto', opacity: 0.45 }}>{visibleResults.length < filtered.length ? `${visibleResults.length} / ${filtered.length}` : visibleResults.length} {t('menu.search.hint.results', '个结果')}</span>
      </div>
    </Modal>
  );
};

export default MenuSearchModal;
