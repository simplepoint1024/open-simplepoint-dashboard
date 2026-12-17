import {
  DndContext,
  KeyboardSensor,
  PointerSensor,
  closestCenter,
  useSensor,
  useSensors,
  type DragEndEvent,
} from '@dnd-kit/core';
import {
  SortableContext,
  rectSortingStrategy,
  sortableKeyboardCoordinates,
  useSortable,
} from '@dnd-kit/sortable';
import {CSS} from '@dnd-kit/utilities';
import {usePageSelected} from '@simplepoint/shared/page/hooks';
import {createIcon} from '@simplepoint/shared/types/icon';
import {Alert, App, Badge, Drawer, Empty, Input, Space, Tag, Tooltip, Typography} from 'antd';
import {useEffect, useMemo, useState} from 'react';
import TableActions from '../Table/Actions';
import {
  buildPersonalOverlayFromDesktop,
  movePortalWidget,
  resizePortalWidget,
  resolvePortalText,
} from './model';
import {PortalWidgetHost} from './registry';
import type {
  ActivePortalBundleView,
  PortalWidgetContext,
  PortalWidgetDefinition,
  PortalWidgetInstance,
  SavePersonalOverlayCommand,
} from './types';
import {ensureBuiltinPortalWidgetsRegistered} from './widgets';
import './style.css';

const QUICK_SPANS = [8, 12, 16, 24];

export interface PortalRendererProps {
  bundle: ActivePortalBundleView;
  context: Omit<PortalWidgetContext, 'designMode' | 'customizeMode'>;
  switching?: boolean;
  savingOverlay?: boolean;
  onSwitchPortal: (portalId: string) => Promise<void>;
  onSavePersonalOverlay: (portalId: string, command: SavePersonalOverlayCommand) => Promise<void>;
  onResetPersonalOverlay: (portalId: string) => Promise<void>;
  onOpenManage?: () => void;
}

export default function PortalRenderer({
  bundle,
  context,
  switching = false,
  savingOverlay = false,
  onSwitchPortal,
  onSavePersonalOverlay,
  onResetPersonalOverlay,
  onOpenManage,
}: PortalRendererProps) {
  ensureBuiltinPortalWidgetsRegistered();
  const {modal} = App.useApp();
  const pageSelected = usePageSelected();

  const effectiveWidgets = useMemo(
    () => (Array.isArray(bundle.effectiveDocument?.widgets) ? bundle.effectiveDocument.widgets : []),
    [bundle.effectiveDocument],
  );
  const baseWidgets = useMemo(
    () => (Array.isArray(bundle.baseDocument?.widgets) ? bundle.baseDocument.widgets : effectiveWidgets),
    [bundle.baseDocument, effectiveWidgets],
  );
  const widgetCatalog = useMemo(
    () => (Array.isArray(bundle.widgetCatalog) ? bundle.widgetCatalog : []),
    [bundle.widgetCatalog],
  );
  const availablePortals = useMemo(
    () => (Array.isArray(bundle.availablePortals) ? bundle.availablePortals : []),
    [bundle.availablePortals],
  );
  const personalOverlay = bundle.personalOverlay ?? {hiddenInstanceIds: [], widgetOrder: [], widgetSpans: {}};
  const activePortalId = bundle.activePortal?.id ?? '';

  const [customizeMode, setCustomizeMode] = useState(false);
  const [hiddenDrawerOpen, setHiddenDrawerOpen] = useState(false);
  const [switcherDrawerOpen, setSwitcherDrawerOpen] = useState(false);
  const [switcherKeyword, setSwitcherKeyword] = useState('');
  const [dockExpanded, setDockExpanded] = useState(false);
  const [draftWidgets, setDraftWidgets] = useState<PortalWidgetInstance[]>(effectiveWidgets);

  useEffect(() => {
    setDraftWidgets(effectiveWidgets);
    setCustomizeMode(false);
    setSwitcherDrawerOpen(false);
    setDockExpanded(false);
  }, [activePortalId, effectiveWidgets]);

  const catalogMap = useMemo(
    () => new Map(widgetCatalog.map(def => [def.widgetType, def])),
    [widgetCatalog],
  );

  const displayedWidgets = customizeMode ? draftWidgets : effectiveWidgets;
  const visibleIds = useMemo(() => new Set(draftWidgets.map(w => w.instanceId)), [draftWidgets]);

  const hiddenUnlockedWidgets = useMemo(
    () =>
      baseWidgets.filter(
        w => !w.locked && !visibleIds.has(w.instanceId),
      ),
    [baseWidgets, visibleIds],
  );

  const hasPersonalOverrides =
    (personalOverlay.hiddenInstanceIds?.length ?? 0) > 0 ||
    (personalOverlay.widgetOrder?.length ?? 0) > 0 ||
    Object.keys(personalOverlay.widgetSpans ?? {}).length > 0;

  const sensors = useSensors(
    useSensor(PointerSensor, {activationConstraint: {distance: 6}}),
    useSensor(KeyboardSensor, {coordinateGetter: sortableKeyboardCoordinates}),
  );

  const widgetContext = useMemo<PortalWidgetContext>(
    () => ({
      ...context,
      designMode: false,
      customizeMode,
    }),
    [context, customizeMode],
  );

  const handleDragEnd = (event: DragEndEvent) => {
    const {active, over} = event;
    if (!over || active.id === over.id) return;
    setDraftWidgets(prev => movePortalWidget(prev, String(active.id), String(over.id)));
  };

  const handleHideWidget = (instanceId: string) => {
    setDraftWidgets(prev => {
      const target = prev.find(w => w.instanceId === instanceId);
      if (!target || target.locked) return prev;
      return prev.filter(w => w.instanceId !== instanceId);
    });
  };

  const handleRestoreWidget = (widget: PortalWidgetInstance) => {
    setDraftWidgets(prev => {
      if (prev.some(w => w.instanceId === widget.instanceId)) return prev;
      return [...prev, widget];
    });
  };

  const handleCycleSpan = (widget: PortalWidgetInstance) => {
    if (widget.locked) return;
    const currentIdx = QUICK_SPANS.indexOf(widget.layout.span);
    const nextSpan = QUICK_SPANS[(currentIdx + 1) % QUICK_SPANS.length];
    setDraftWidgets(prev => resizePortalWidget(prev, widget.instanceId, nextSpan));
  };

  const handleSaveOverlay = async () => {
    const command = buildPersonalOverlayFromDesktop(bundle.baseDocument, draftWidgets);
    await onSavePersonalOverlay(bundle.activePortal.id, command);
    setCustomizeMode(false);
  };

  const handleReset = () => {
    modal.confirm({
      title: context.t('portal.personal.resetConfirm', '恢复默认门户布局？'),
      content: context.t(
        'portal.personal.resetConfirmDesc',
        '将清除您在此门户上的所有个人顺序、宽度与隐藏设置，恢复为管理员发布的默认门户。',
      ),
      okButtonProps: {danger: true},
      onOk: async () => {
        await onResetPersonalOverlay(bundle.activePortal.id);
        setCustomizeMode(false);
      },
    });
  };

  const canSwitch = (bundle.capabilities?.runtimeSwitch ?? true) && availablePortals.length > 1;
  const canCustomize = Boolean(bundle.canCustomize) && (bundle.capabilities?.runtimeCustomize ?? true);
  const canReset = canCustomize && (bundle.capabilities?.runtimeReset ?? true);
  const canManage = Boolean((bundle.capabilities?.manageView ?? bundle.canManage) && onOpenManage);
  const hasAnyDockAction = canSwitch || canCustomize || canManage;

  const activePortalTitle = resolvePortalText(
    bundle.activePortal?.nameLocalization,
    bundle.activePortal?.name ?? '',
    context.locale,
  );

  const filteredSwitchPortals = useMemo(() => {
    const q = switcherKeyword.trim().toLowerCase();
    if (!q) return availablePortals;
    return availablePortals.filter(option => {
      const name = resolvePortalText(option.nameLocalization, option.name, context.locale).toLowerCase();
      const desc = resolvePortalText(
        option.descriptionLocalization,
        option.description ?? '',
        context.locale,
      ).toLowerCase();
      return name.includes(q) || desc.includes(q) || option.code.toLowerCase().includes(q);
    });
  }, [availablePortals, switcherKeyword, context.locale]);

  const handleSelectPortal = async (portalId: string) => {
    if (portalId === activePortalId || switching) {
      setSwitcherDrawerOpen(false);
      return;
    }
    await onSwitchPortal(portalId);
    setSwitcherDrawerOpen(false);
    setDockExpanded(false);
  };

  return (
    <div className={`sp-portal-runtime${customizeMode ? ' is-customize-mode' : ''}`}>
      {customizeMode && (
        <div className="sp-portal-customize-banner">
          <Alert
            type="info"
            showIcon
            title={context.t(
              'portal.personal.customizeBanner',
              '正在微调个人门户：可拖拽调整顺序、切换宽度或隐藏未锁定区块；带锁图标的核心区块由管理员锁定保护。',
            )}
            action={
              <TableActions
                selectedKeys={[]}
                selectedRows={[]}
                buttons={[
                  {
                    key: 'hiddenDrawer',
                    sort: 0,
                    icon: 'EyeInvisibleOutlined',
                    text: `${context.t('portal.action.addHiddenWidget', '已隐藏区块')} (${hiddenUnlockedWidgets.length})`,
                    onClick: () => setHiddenDrawerOpen(true),
                  },
                  ...(canReset
                    ? [
                        {
                          key: 'reset',
                          sort: 1,
                          icon: 'UndoOutlined',
                          text: context.t('portal.action.resetDefault', '恢复默认门户'),
                          disabled: savingOverlay,
                          onClick: handleReset,
                        },
                      ]
                    : []),
                  {
                    key: 'cancelCustomize',
                    sort: 2,
                    icon: 'CloseOutlined',
                    text: context.t('cancel', '取消'),
                    disabled: savingOverlay,
                    onClick: () => {
                      setDraftWidgets(effectiveWidgets);
                      setCustomizeMode(false);
                    },
                  },
                  {
                    key: 'saveCustomize',
                    sort: 3,
                    icon: 'CheckOutlined',
                    type: 'primary',
                    text: context.t('portal.action.saveCustomize', '保存个人布局'),
                    loading: savingOverlay,
                    onClick: () => void handleSaveOverlay(),
                  },
                ]}
              />
            }
          />
        </div>
      )}

      {displayedWidgets.length === 0 ? (
        <Empty description={context.t('portal.designer.canvasEmpty', '当前门户暂无可展示区块')} />
      ) : customizeMode ? (
        <DndContext
          sensors={sensors}
          collisionDetection={closestCenter}
          onDragEnd={handleDragEnd}
        >
          <SortableContext
            items={displayedWidgets.map(w => w.instanceId)}
            strategy={rectSortingStrategy}
          >
            <div className="sp-portal-grid">
              {displayedWidgets.map(widget => (
                <SortableRuntimeTile
                  key={widget.instanceId}
                  widget={widget}
                  definition={catalogMap.get(widget.widgetType)}
                  context={widgetContext}
                  onCycleSpan={() => handleCycleSpan(widget)}
                  onHide={() => handleHideWidget(widget.instanceId)}
                />
              ))}
            </div>
          </SortableContext>
        </DndContext>
      ) : (
        <div className="sp-portal-grid">
          {displayedWidgets.map(widget => (
            <div
              key={widget.instanceId}
              className="sp-portal-grid-item"
              style={{
                gridColumn: `span ${widget.layout.span}`,
                minHeight: widget.layout.minHeight ?? undefined,
              }}
            >
              <div className="sp-portal-item-body">
                <PortalWidgetHost
                  instance={widget}
                  definition={catalogMap.get(widget.widgetType)}
                  context={widgetContext}
                />
              </div>
            </div>
          ))}
        </div>
      )}

      {!customizeMode && hasAnyDockAction && (
        <div
          className={`sp-portal-fab-dock${dockExpanded ? ' is-expanded' : ''}`}
          role="region"
          aria-label={context.t('portal.dock.ariaLabel', '门户快捷工具栏')}
        >
          {dockExpanded && (
            <div className="sp-portal-fab-actions">
              {canSwitch && (
                <Tooltip
                  placement="left"
                  title={`${context.t('portal.dock.switch', '切换门户')} · ${activePortalTitle}`}
                >
                  <Badge count={availablePortals.length} size="small" offset={[-4, 4]}>
                    <span className="sp-portal-fab-btn-wrap">
                      <TableActions
                        selectedKeys={[]}
                        selectedRows={[]}
                        buttons={[
                          {
                            key: 'dockSwitch',
                            sort: 0,
                            icon: 'SwapOutlined',
                            iconOnly: true,
                            text: context.t('portal.dock.switch', '切换门户'),
                            loading: switching,
                            onClick: () => {
                              setSwitcherKeyword('');
                              setSwitcherDrawerOpen(true);
                            },
                          },
                        ]}
                      />
                    </span>
                  </Badge>
                </Tooltip>
              )}
              {canCustomize && (
                <Tooltip placement="left" title={context.t('portal.action.customize', '自定义门户')}>
                  <span className="sp-portal-fab-btn-wrap">
                    <TableActions
                      selectedKeys={[]}
                      selectedRows={[]}
                      buttons={[
                        {
                          key: 'dockCustomize',
                          sort: 1,
                          icon: 'SlidersOutlined',
                          iconOnly: true,
                          text: context.t('portal.action.customize', '自定义门户'),
                          onClick: () => {
                            setDockExpanded(false);
                            setCustomizeMode(true);
                          },
                        },
                      ]}
                    />
                  </span>
                </Tooltip>
              )}
              {canReset && hasPersonalOverrides && (
                <Tooltip placement="left" title={context.t('portal.action.resetDefault', '恢复默认门户')}>
                  <span className="sp-portal-fab-btn-wrap">
                    <TableActions
                      selectedKeys={[]}
                      selectedRows={[]}
                      buttons={[
                        {
                          key: 'dockReset',
                          sort: 2,
                          icon: 'UndoOutlined',
                          iconOnly: true,
                          text: context.t('portal.action.resetDefault', '恢复默认门户'),
                          onClick: () => {
                            setDockExpanded(false);
                            handleReset();
                          },
                        },
                      ]}
                    />
                  </span>
                </Tooltip>
              )}
              {canManage && onOpenManage && (
                <Tooltip placement="left" title={context.t('portal.action.manage', '管理门户')}>
                  <span className="sp-portal-fab-btn-wrap">
                    <TableActions
                      selectedKeys={[]}
                      selectedRows={[]}
                      buttons={[
                        {
                          key: 'dockManage',
                          sort: 3,
                          icon: 'LayoutOutlined',
                          iconOnly: true,
                          text: context.t('portal.action.manage', '管理门户'),
                          onClick: () => {
                            setDockExpanded(false);
                            onOpenManage();
                          },
                        },
                      ]}
                    />
                  </span>
                </Tooltip>
              )}
            </div>
          )}
          <Tooltip
            placement="left"
            title={
              dockExpanded
                ? context.t('portal.dock.collapse', '收起门户操作')
                : `${context.t('portal.dock.expand', '展开门户操作')} · ${activePortalTitle}`
            }
          >
            <span className="sp-portal-fab-trigger-wrap">
              <TableActions
                selectedKeys={[]}
                selectedRows={[]}
                buttons={[
                  {
                    key: 'dockToggle',
                    sort: 0,
                    type: 'primary',
                    icon: dockExpanded ? 'CloseOutlined' : 'AppstoreOutlined',
                    iconOnly: true,
                    text: dockExpanded
                      ? context.t('portal.dock.collapse', '收起门户操作')
                      : context.t('portal.dock.expand', '展开门户操作'),
                    onClick: () => setDockExpanded(prev => !prev),
                  },
                ]}
              />
            </span>
          </Tooltip>
        </div>
      )}

      <Drawer
        title={
          <Space size={8}>
            {createIcon('SwapOutlined')}
            <span>{context.t('portal.switcher.drawerTitle', '切换工作台门户')}</span>
            <Tag color="blue" style={{marginInlineEnd: 0}}>
              {availablePortals.length}
            </Tag>
          </Space>
        }
        open={switcherDrawerOpen && pageSelected}
        width={420}
        onClose={() => setSwitcherDrawerOpen(false)}
        destroyOnHidden
      >
        <div className="sp-portal-switcher-drawer">
          {availablePortals.length > 4 && (
            <Input.Search
              allowClear
              value={switcherKeyword}
              placeholder={context.t('portal.switcher.searchPlaceholder', '搜索门户名称或说明')}
              onChange={e => setSwitcherKeyword(e.target.value)}
            />
          )}
          {filteredSwitchPortals.length === 0 ? (
            <Empty
              image={Empty.PRESENTED_IMAGE_SIMPLE}
              description={context.t('portal.switcher.empty', '没有匹配的可用门户')}
            />
          ) : (
            <div className="sp-portal-switcher-list">
              {filteredSwitchPortals.map((option, index) => {
                const isActive = option.id === bundle.activePortal.id;
                const name = resolvePortalText(option.nameLocalization, option.name, context.locale);
                const desc = resolvePortalText(
                  option.descriptionLocalization,
                  option.description ?? '',
                  context.locale,
                );
                return (
                  <div
                    key={option.id}
                    role="button"
                    tabIndex={0}
                    aria-pressed={isActive}
                    className={`sp-portal-switcher-card${isActive ? ' is-active' : ''}`}
                    onClick={() => void handleSelectPortal(option.id)}
                    onKeyDown={e => {
                      if (e.key === 'Enter' || e.key === ' ') {
                        e.preventDefault();
                        void handleSelectPortal(option.id);
                      }
                    }}
                  >
                    <div className="sp-portal-switcher-card-icon">
                      {createIcon(option.icon || 'AppstoreOutlined')}
                    </div>
                    <div className="sp-portal-switcher-card-body">
                      <div className="sp-portal-switcher-card-head">
                        <Typography.Text strong ellipsis>
                          {name}
                        </Typography.Text>
                        <Space size={4} style={{flexShrink: 0}}>
                          {index === 0 && !switcherKeyword.trim() && (
                            <Tag color="blue" style={{marginInlineEnd: 0}}>
                              {context.t('portal.switcher.defaultBadge', '默认')}
                            </Tag>
                          )}
                          <Tag style={{marginInlineEnd: 0}}>P{option.priority}</Tag>
                          {isActive && (
                            <Tag color="success" icon={createIcon('CheckOutlined')} style={{marginInlineEnd: 0}}>
                              {context.t('portal.switcher.activeBadge', '当前')}
                            </Tag>
                          )}
                        </Space>
                      </div>
                      {desc && (
                        <Typography.Paragraph
                          type="secondary"
                          ellipsis={{rows: 2}}
                          style={{margin: '4px 0 0', fontSize: 12}}
                        >
                          {desc}
                        </Typography.Paragraph>
                      )}
                    </div>
                  </div>
                );
              })}
            </div>
          )}
        </div>
      </Drawer>

      <Drawer
        title={context.t('portal.personal.hiddenDrawerTitle', '已隐藏的非锁定区块')}
        open={hiddenDrawerOpen && pageSelected}
        width={380}
        onClose={() => setHiddenDrawerOpen(false)}
      >
        {hiddenUnlockedWidgets.length === 0 ? (
          <Empty
            image={Empty.PRESENTED_IMAGE_SIMPLE}
            description={context.t('portal.personal.noHidden', '当前没有已隐藏的区块')}
          />
        ) : (
          <Space orientation="vertical" size={10} style={{width: '100%'}}>
            {hiddenUnlockedWidgets.map(widget => (
              <div
                key={widget.instanceId}
                className="sp-portal-prop-row"
                style={{
                  padding: '10px 12px',
                  borderRadius: 8,
                  border: '1px solid var(--ant-color-border-secondary)',
                }}
              >
                <Typography.Text strong>
                  {resolvePortalText(widget.titleLocalization, widget.title, context.locale)}
                </Typography.Text>
                <TableActions
                  appearance="row"
                  selectedKeys={[]}
                  selectedRows={[]}
                  buttons={[
                    {
                      key: 'restore',
                      sort: 0,
                      icon: 'EyeOutlined',
                      text: context.t('portal.personal.restore', '重新显示'),
                      onClick: () => handleRestoreWidget(widget),
                    },
                  ]}
                />
              </div>
            ))}
          </Space>
        )}
      </Drawer>
    </div>
  );
}

function SortableRuntimeTile({
  widget,
  definition,
  context,
  onCycleSpan,
  onHide,
}: {
  widget: PortalWidgetInstance;
  definition?: PortalWidgetDefinition;
  context: PortalWidgetContext;
  onCycleSpan: () => void;
  onHide: () => void;
}) {
  const {attributes, listeners, setNodeRef, transform, transition} = useSortable({
    id: widget.instanceId,
  });

  const style = {
    gridColumn: `span ${widget.layout.span}`,
    minHeight: widget.layout.minHeight ?? undefined,
    transform: CSS.Transform.toString(transform),
    transition,
  };

  return (
    <div
      ref={setNodeRef}
      style={style}
      className={`sp-portal-grid-item is-customizing${widget.locked ? ' is-locked' : ''}`}
    >
      <div className="sp-portal-item-chrome">
        <span className="sp-portal-item-drag" {...attributes} {...listeners}>
          {createIcon('HolderOutlined')}
          <span>{resolvePortalText(widget.titleLocalization, widget.title, context.locale)}</span>
          {widget.locked && (
            <Tooltip title={context.t('portal.designer.lockedHint', '此区块由管理员锁定，不可隐藏或缩放')}>
              <Tag color="gold" icon={createIcon('LockOutlined')} style={{marginInlineEnd: 0}}>
                {context.t('portal.designer.locked', '已锁定')}
              </Tag>
            </Tooltip>
          )}
        </span>
        {!widget.locked && (
          <TableActions
            appearance="row"
            selectedKeys={[]}
            selectedRows={[]}
            buttons={[
              {
                key: 'span',
                sort: 0,
                icon: 'ColumnWidthOutlined',
                text: `${widget.layout.span}/24`,
                onClick: onCycleSpan,
              },
              {
                key: 'hide',
                sort: 1,
                icon: 'EyeInvisibleOutlined',
                text: '隐藏',
                onClick: onHide,
              },
            ]}
          />
        )}
      </div>
      <div className="sp-portal-item-body">
        <PortalWidgetHost instance={widget} definition={definition} context={context} />
      </div>
    </div>
  );
}
