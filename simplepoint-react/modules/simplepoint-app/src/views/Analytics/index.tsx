import {DATE_RANGE_LABELS} from '@simplepoint/components/DashboardDesigner/registry';
import AnalyticsWidgetCard from '@simplepoint/components/DashboardDesigner/WidgetCard';
import PluginAnalyticsPanel from '@simplepoint/components/DashboardDesigner/PluginAnalyticsPanel';
import StatusTag from '@simplepoint/components/StatusTag';
import TableActions from '@simplepoint/components/Table/Actions';
import {resolveApiErrorMessage} from '@simplepoint/shared/api/client';
import {useData} from '@simplepoint/shared/api/methods';
import {formatDateTime} from '@simplepoint/shared/format/temporal';
import {useI18n} from '@simplepoint/shared/hooks/useI18n';
import {useOperationScope} from '@simplepoint/shared/hooks/useOperationScope';
import {useQueryScope} from '@simplepoint/shared/hooks/useQueryScope';
import {usePageRetention} from '@simplepoint/shared/page/hooks';
import {Alert, App, Card, Col, Empty, Modal, Row, Segmented, Space, Spin, Tabs, Tag, Typography} from 'antd';
import {Suspense, lazy, useCallback, useEffect, useMemo, useState} from 'react';
import {useNavigate} from 'react-router';
import AnalyticsNavigationDrawer from '@simplepoint/components/DashboardDesigner/AnalyticsNavigationDrawer';
import {
  archiveDashboard,
  createDashboard,
  deleteDashboard,
  evaluateDashboard,
  fetchAnalyticsCapabilities,
  fetchAnalyticsNavigation,
  fetchAnalyticsTargets,
  fetchDashboards,
  previewWidget,
  publishDashboard,
  saveAnalyticsNavigation,
  searchAnalyticsParentDirectories,
  updateDashboard,
  type DashboardStatus,
  type DashboardView,
  type DateRangePreset,
  type SaveDashboardCommand,
  type WidgetResult,
} from './analyticsApi';

const STATUS_TONE: Record<DashboardStatus, 'success' | 'warning' | 'neutral'> = {
  PUBLISHED: 'success',
  DRAFT: 'warning',
  ARCHIVED: 'neutral',
};

const DashboardDesigner = lazy(() => import('@simplepoint/components/DashboardDesigner'));

const DATE_RANGE_OPTIONS = (Object.keys(DATE_RANGE_LABELS) as DateRangePreset[]).map((value) => ({
  value,
  label: DATE_RANGE_LABELS[value],
}));

export default function Analytics() {
  const scope = useQueryScope();
  return <AnalyticsSession key={JSON.stringify(scope)} />;
}

function AnalyticsSession() {
  const {t, locale, ensure} = useI18n();
  const {message, modal} = App.useApp();
  const navigate = useNavigate();
  const operation = useOperationScope();

  const [activeDashboardId, setActiveDashboardId] = useState<string>();
  const [dateRange, setDateRange] = useState<DateRangePreset>('ALL');
  const [designerOpen, setDesignerOpen] = useState(false);
  const [navigationOpen, setNavigationOpen] = useState(false);
  const [editingDashboard, setEditingDashboard] = useState<DashboardView>();
  const [newDashboardCode, setNewDashboardCode] = useState('');
  const [saving, setSaving] = useState(false);
  const [deleteConfirm, setDeleteConfirm] = useState<DashboardView>();
  const [pluginRefreshTick, setPluginRefreshTick] = useState(0);

  useEffect(() => {
    void ensure(['app-workbench', 'common']);
  }, [ensure, locale]);

  const locked = operation.busy || designerOpen || !!deleteConfirm || navigationOpen;
  usePageRetention(!locked, designerOpen || operation.busy || !!deleteConfirm || navigationOpen);

  const capabilitiesQuery = useData(
    ['app', 'analytics', 'capabilities'],
    ({signal}) => fetchAnalyticsCapabilities(signal),
    {retry: false, staleTime: 30_000},
  );
  const caps = capabilitiesQuery.data;
  const canManage = caps?.canManage === true;
  const canCreate = canManage || caps?.canCreate === true;
  const canEdit = canManage || caps?.canEdit === true;
  const canDelete = canManage || caps?.canDelete === true;
  const canPublish = canManage || caps?.canPublish === true;
  const canNavigate = canManage || caps?.canNavigate === true;

  const dashboardsQuery = useData(['app', 'analytics', 'dashboards'], ({signal}) => fetchDashboards(signal), {
    retry: false,
    staleTime: 30_000,
  });
  const dashboards = dashboardsQuery.data ?? [];

  useEffect(() => {
    if (!dashboards.length) {
      setActiveDashboardId(undefined);
      return;
    }
    if (!activeDashboardId || !dashboards.some((d) => d.id === activeDashboardId)) {
      setActiveDashboardId(dashboards[0].id);
    }
  }, [dashboards, activeDashboardId]);

  const activeDashboard = useMemo(
    () => dashboards.find((d) => d.id === activeDashboardId),
    [dashboards, activeDashboardId],
  );

  const supportsDateRange = useMemo(
    () => Boolean(activeDashboard?.definition.widgets.some((w) => Boolean(w.timeFieldId))),
    [activeDashboard],
  );

  useEffect(() => {
    if (!supportsDateRange && dateRange !== 'ALL') {
      setDateRange('ALL');
    }
  }, [supportsDateRange, dateRange]);

  const effectiveRange: DateRangePreset = supportsDateRange ? dateRange : 'ALL';

  const evaluationQuery = useData(
    ['app', 'analytics', 'evaluate', activeDashboardId, effectiveRange],
    ({signal}) => evaluateDashboard(activeDashboardId!, effectiveRange, signal),
    {enabled: Boolean(activeDashboardId) && !designerOpen, retry: false, staleTime: 15_000},
  );

  const targetsQuery = useData(['app', 'analytics', 'targets'], ({signal}) => fetchAnalyticsTargets(signal), {
    enabled: (canCreate || canEdit) && designerOpen,
    retry: false,
    staleTime: 30_000,
  });

  const refreshAll = useCallback(async () => {
    setPluginRefreshTick((tick) => tick + 1);
    await dashboardsQuery.refetch();
    if (activeDashboardId) {
      await evaluationQuery.refetch();
    }
  }, [dashboardsQuery, evaluationQuery, activeDashboardId]);

  const openRuntimePage = useCallback(
    (applicationId: string, pageId: string) => {
      void navigate(`/app/runtime/${encodeURIComponent(applicationId)}/${encodeURIComponent(pageId)}`);
    },
    [navigate],
  );

  const handleSaveDashboard = async (command: SaveDashboardCommand) => {
    const controller = operation.begin();
    if (!controller) return;
    setSaving(true);
    try {
      const saved = editingDashboard
        ? await updateDashboard(editingDashboard.id, command, controller.signal)
        : await createDashboard(command, controller.signal);
      if (!operation.current(controller.signal)) return;
      setDesignerOpen(false);
      setEditingDashboard(undefined);
      setActiveDashboardId(saved.id);
      await dashboardsQuery.refetch();
      await evaluationQuery.refetch();
      message.success(editingDashboard ? '驾驶舱配置已更新' : '经营分析驾驶舱已创建');
    } catch (cause) {
      if (operation.current(controller.signal)) {
        throw new Error(resolveApiErrorMessage(cause, '保存驾驶舱失败'));
      }
    } finally {
      operation.finish(controller);
      if (operation.current()) setSaving(false);
    }
  };

  const handlePublish = (dashboard: DashboardView) => {
    modal.confirm({
      title: t('app.analytics.action.publish', '发布驾驶舱为托管资源'),
      content: t(
        'app.analytics.confirm.publish',
        '发布后将自动注册为租户托管资源并接入数据权限目录，可在角色管理中分配给角色并配置独立数据范围（与底层表单数据权限严格取交集）。确认发布吗？',
      ),
      onOk: async () => {
        const controller = operation.begin();
        if (!controller) return;
        setSaving(true);
        try {
          await publishDashboard(dashboard.id, controller.signal);
          if (!operation.current(controller.signal)) return;
          await dashboardsQuery.refetch();
          await evaluationQuery.refetch();
          message.success(t('app.analytics.message.published', '驾驶舱已发布并注册为托管资源'));
        } catch (cause) {
          if (operation.current(controller.signal)) {
            message.error(resolveApiErrorMessage(cause, '发布驾驶舱失败'));
          }
        } finally {
          operation.finish(controller);
          if (operation.current()) setSaving(false);
        }
      },
    });
  };

  const handleArchive = (dashboard: DashboardView) => {
    modal.confirm({
      title: t('app.analytics.action.archive', '下线归档驾驶舱'),
      content: t(
        'app.analytics.confirm.archive',
        '下线归档后将撤销普通角色的托管资源授权并隐藏独立菜单入口，确认继续吗？',
      ),
      okButtonProps: {danger: true},
      onOk: async () => {
        const controller = operation.begin();
        if (!controller) return;
        setSaving(true);
        try {
          await archiveDashboard(dashboard.id, controller.signal);
          if (!operation.current(controller.signal)) return;
          await dashboardsQuery.refetch();
          message.success(t('app.analytics.message.archived', '驾驶舱已下线归档'));
        } catch (cause) {
          if (operation.current(controller.signal)) {
            message.error(resolveApiErrorMessage(cause, '下线驾驶舱失败'));
          }
        } finally {
          operation.finish(controller);
          if (operation.current()) setSaving(false);
        }
      },
    });
  };

  const confirmDelete = async () => {
    if (!deleteConfirm) return;
    const controller = operation.begin();
    if (!controller) return;
    setSaving(true);
    try {
      await deleteDashboard(deleteConfirm.id, controller.signal);
      if (!operation.current(controller.signal)) return;
      setDeleteConfirm(undefined);
      setActiveDashboardId(undefined);
      await dashboardsQuery.refetch();
      message.success('已删除驾驶舱');
    } catch (cause) {
      if (operation.current(controller.signal)) {
        message.error(resolveApiErrorMessage(cause, '删除驾驶舱失败'));
      }
    } finally {
      operation.finish(controller);
      if (operation.current()) setSaving(false);
    }
  };

  const evaluation = evaluationQuery.data;

  const initialPreviews = useMemo(() => {
    if (!editingDashboard || !evaluation || evaluation.dashboardId !== editingDashboard.id) {
      return undefined;
    }
    const map: Record<string, WidgetResult> = {};
    for (const widget of evaluation.widgets) {
      map[widget.widgetId] = widget;
    }
    return map;
  }, [editingDashboard, evaluation]);

  if (designerOpen) {
    const initialMeta = editingDashboard
      ? {
          code: editingDashboard.code,
          name: editingDashboard.name,
          description: editingDashboard.description ?? '',
          sortOrder: editingDashboard.sortOrder,
        }
      : {
          code: newDashboardCode,
          name: '',
          description: '',
          sortOrder: 0,
        };
    return (
      <section style={{height: '100%', display: 'flex', flexDirection: 'column', minHeight: 0}}>
        <Suspense
          fallback={
            <div style={{flex: 1, display: 'flex', alignItems: 'center', justifyContent: 'center'}}>
              <Spin size="large" tip="正在加载可视化驾驶舱设计器…" />
            </div>
          }
        >
          <DashboardDesigner
            key={editingDashboard?.id ?? 'new'}
            meta={initialMeta}
            widgets={editingDashboard?.definition.widgets ?? []}
            targets={targetsQuery.data ?? []}
            saving={saving}
            initialPreviews={initialPreviews}
            onPreviewWidget={previewWidget}
            onSave={handleSaveDashboard}
            onCancel={() => {
              setDesignerOpen(false);
              setEditingDashboard(undefined);
            }}
          />
        </Suspense>
      </section>
    );
  }

  return (
    <section
      className="app-analytics-cockpit"
      style={{height: '100%', overflow: 'auto', padding: 16, boxSizing: 'border-box'}}
    >
      <Card
        size="small"
        style={{marginBottom: 16}}
        title={
          <Space wrap>
            <Typography.Title level={4} style={{margin: 0}}>
              {t('menu.app.analytics', '经营分析驾驶舱')}
            </Typography.Title>
            {activeDashboard?.status && (
              <StatusTag
                tone={STATUS_TONE[activeDashboard.status] ?? 'neutral'}
                label={
                  activeDashboard.status === 'PUBLISHED'
                    ? t('app.analytics.status.PUBLISHED', '已发布')
                    : activeDashboard.status === 'DRAFT'
                      ? t('app.analytics.status.DRAFT', '草稿')
                      : activeDashboard.status === 'ARCHIVED'
                        ? t('app.analytics.status.ARCHIVED', '已归档')
                        : activeDashboard.status
                }
              />
            )}
            {activeDashboard?.resourceCode && (
              <Tag color="geekblue" style={{marginInlineEnd: 0}}>
                {activeDashboard.resourceCode}
              </Tag>
            )}
            {evaluation?.evaluatedAt && (
              <Typography.Text type="secondary" style={{fontSize: 12}}>
                实时统计于 {formatDateTime(evaluation.evaluatedAt, locale)}
              </Typography.Text>
            )}
          </Space>
        }
        extra={
          <TableActions
            selectedKeys={activeDashboard ? [activeDashboard.id] : []}
            selectedRows={activeDashboard ? [activeDashboard] : []}
            buttons={[
              {
                key: 'refresh',
                sort: 0,
                text: '刷新数据',
                icon: 'ReloadOutlined',
                argumentMinSize: 0,
                argumentMaxSize: 1,
                disabled: locked || evaluationQuery.isFetching,
              },
              ...(canNavigate
                ? [
                    {
                      key: 'navigation',
                      sort: 0.5,
                      text: t('app.analytics.nav.button', '目录与菜单'),
                      icon: 'ApartmentOutlined',
                      argumentMinSize: 0,
                      argumentMaxSize: 1,
                      disabled: locked,
                    },
                  ]
                : []),
              ...(canCreate
                ? [
                    {
                      key: 'create',
                      sort: 1,
                      text: t('app.analytics.perm.create', '新建驾驶舱'),
                      type: 'primary' as const,
                      icon: 'PlusOutlined',
                      argumentMinSize: 0,
                      argumentMaxSize: 1,
                      disabled: locked,
                    },
                  ]
                : []),
              ...(activeDashboard && canEdit
                ? [
                    {
                      key: 'edit',
                      sort: 2,
                      text: '拖拽编排',
                      icon: 'EditOutlined',
                      argumentMinSize: 1,
                      argumentMaxSize: 1,
                      disabled: locked,
                    },
                  ]
                : []),
              ...(activeDashboard && canPublish
                ? activeDashboard.status === 'PUBLISHED' && activeDashboard.resourceCode
                  ? [
                      {
                        key: 'archive',
                        sort: 2.5,
                        text: t('app.analytics.action.archive', '下线归档'),
                        icon: 'StopOutlined',
                        argumentMinSize: 1,
                        argumentMaxSize: 1,
                        disabled: locked,
                      },
                    ]
                  : [
                      {
                        key: 'publish',
                        sort: 2.5,
                        text: t('app.analytics.action.publish', '发布资源'),
                        icon: 'RocketOutlined',
                        argumentMinSize: 1,
                        argumentMaxSize: 1,
                        disabled: locked,
                      },
                    ]
                : []),
              ...(activeDashboard && canDelete
                ? [
                    {
                      key: 'delete',
                      sort: 3,
                      text: '删除',
                      danger: true,
                      icon: 'DeleteOutlined',
                      argumentMinSize: 1,
                      argumentMaxSize: 1,
                      disabled: locked,
                    },
                  ]
                : []),
            ]}
            onButtonEvents={{
              refresh: () => void refreshAll(),
              navigation: () => {
                if (!locked && operation.isSelected()) setNavigationOpen(true);
              },
              create: () => {
                setEditingDashboard(undefined);
                setNewDashboardCode(`cockpit_${Date.now().toString(36)}`);
                setDesignerOpen(true);
              },
              edit: () => {
                if (!activeDashboard) return;
                setEditingDashboard(activeDashboard);
                setDesignerOpen(true);
              },
              publish: () => {
                if (activeDashboard) handlePublish(activeDashboard);
              },
              archive: () => {
                if (activeDashboard) handleArchive(activeDashboard);
              },
              delete: () => {
                if (activeDashboard && !locked && operation.isSelected()) setDeleteConfirm(activeDashboard);
              },
            }}
          />
        }
      >
        <div
          style={{display: 'flex', alignItems: 'center', justifyContent: 'space-between', flexWrap: 'wrap', gap: 12}}
        >
          {dashboards.length > 0 && (
            <Tabs
              activeKey={activeDashboardId}
              onChange={setActiveDashboardId}
              style={{marginBottom: -12, flex: 1, minWidth: 200}}
              items={dashboards.map((item) => ({key: item.id, label: item.name}))}
            />
          )}
          {supportsDateRange && (
            <Segmented
              size="small"
              value={dateRange}
              options={DATE_RANGE_OPTIONS}
              onChange={(val) => setDateRange(val as DateRangePreset)}
            />
          )}
        </div>
        {activeDashboard?.description && (
          <Typography.Paragraph type="secondary" style={{marginTop: 12, marginBottom: 0}}>
            {activeDashboard.description}
          </Typography.Paragraph>
        )}
      </Card>

      {dashboardsQuery.error && (
        <Alert showIcon type="error" title="经营分析驾驶舱列表加载失败" style={{marginBottom: 16}} />
      )}

      {!dashboardsQuery.isLoading && dashboards.length === 0 ? (
        <Card>
          <Empty
            description={
              canManage
                ? '当前租户尚未配置经营分析驾驶舱，点击右上角「新建驾驶舱」开始拖拽式跨应用指标编排'
                : '当前租户尚未发布经营分析驾驶舱'
            }
          />
        </Card>
      ) : (
        <Spin spinning={dashboardsQuery.isLoading || evaluationQuery.isFetching}>
          <Row gutter={[16, 16]}>
            {(evaluation?.widgets ?? []).map((widget) => (
              <Col key={widget.widgetId} xs={24} md={Math.min(24, Math.max(widget.span, 12))} lg={widget.span}>
                <AnalyticsWidgetCard
                  widget={widget}
                  onOpenPage={openRuntimePage}
                  onDrillRoute={(route) => void navigate(route)}
                />
              </Col>
            ))}
          </Row>
          <PluginAnalyticsPanel
            dateRange={effectiveRange}
            refreshToken={pluginRefreshTick}
            onDrillRoute={(route) => void navigate(route)}
          />
        </Spin>
      )}

      <Modal
        title="确认删除经营分析驾驶舱"
        open={Boolean(deleteConfirm) && operation.selected}
        destroyOnHidden={!deleteConfirm}
        confirmLoading={saving}
        closable={!saving}
        mask={{closable: !saving}}
        keyboard={!saving}
        okButtonProps={{danger: true}}
        okText="确认删除"
        cancelText="取消"
        cancelButtonProps={{disabled: saving}}
        onOk={() => void confirmDelete()}
        onCancel={() => {
          if (!saving && operation.isSelected()) setDeleteConfirm(undefined);
        }}
      >
        <Typography.Text>
          确定要删除驾驶舱「{deleteConfirm?.name}」吗？该操作仅删除驾驶舱编排配置，不会影响底层业务表单数据。
        </Typography.Text>
      </Modal>

      <AnalyticsNavigationDrawer
        open={navigationOpen && operation.selected}
        locale={locale}
        t={t}
        loadNavigation={fetchAnalyticsNavigation}
        saveNavigation={saveAnalyticsNavigation}
        searchParentDirectories={searchAnalyticsParentDirectories}
        onClose={() => setNavigationOpen(false)}
        onSaved={() => void dashboardsQuery.refetch()}
      />
    </section>
  );
}
