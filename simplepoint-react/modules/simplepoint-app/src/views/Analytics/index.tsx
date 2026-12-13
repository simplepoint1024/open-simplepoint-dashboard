import DataTable, {type ColumnsType} from '@simplepoint/components/DataTable';
import TableActions from '@simplepoint/components/Table/Actions';
import {resolveApiErrorMessage} from '@simplepoint/shared/api/client';
import {useData} from '@simplepoint/shared/api/methods';
import {formatDateTime} from '@simplepoint/shared/format/temporal';
import {useI18n} from '@simplepoint/shared/hooks/useI18n';
import {useOperationScope} from '@simplepoint/shared/hooks/useOperationScope';
import {useQueryScope} from '@simplepoint/shared/hooks/useQueryScope';
import {usePageRetention} from '@simplepoint/shared/page/hooks';
import {
  Alert,
  App,
  Card,
  Col,
  Empty,
  Modal,
  Progress,
  Row,
  Space,
  Spin,
  Statistic,
  Tabs,
  Tag,
  Typography,
} from 'antd';
import {useCallback, useEffect, useMemo, useState} from 'react';
import {useNavigate} from 'react-router';
import {
  createDashboard,
  deleteDashboard,
  evaluateDashboard,
  fetchAnalyticsCapabilities,
  fetchAnalyticsTargets,
  fetchDashboards,
  formatMetricNumber,
  updateDashboard,
  type DashboardView,
  type SaveDashboardCommand,
  type Tone,
  type WidgetResult,
} from './analyticsApi';
import DashboardEditorDrawer from './DashboardEditorDrawer';

const TONE_COLOR: Record<Tone, string> = {
  DEFAULT: '#1f2937',
  PRIMARY: '#1677ff',
  SUCCESS: '#16a34a',
  WARNING: '#d97706',
  DANGER: '#dc2626',
};

const TONE_TAG: Record<Tone, string> = {
  DEFAULT: 'default',
  PRIMARY: 'blue',
  SUCCESS: 'green',
  WARNING: 'orange',
  DANGER: 'red',
};

const STATUS_TAG_COLORS: Record<string, string> = {
  正常: 'green',
  已结清: 'green',
  已完成: 'green',
  已入库: 'green',
  低库存: 'orange',
  部分回款: 'orange',
  部分付款: 'orange',
  发货中: 'processing',
  进行中: 'processing',
  待回款: 'gold',
  待付款: 'gold',
  缺货: 'red',
  已逾期: 'red',
};

export default function Analytics() {
  const scope = useQueryScope();
  return <AnalyticsSession key={JSON.stringify(scope)}/>;
}

function AnalyticsSession() {
  const {locale} = useI18n();
  const {message} = App.useApp();
  const navigate = useNavigate();
  const operation = useOperationScope();

  const [activeDashboardId, setActiveDashboardId] = useState<string>();
  const [editorOpen, setEditorOpen] = useState(false);
  const [editingDashboard, setEditingDashboard] = useState<DashboardView>();
  const [saving, setSaving] = useState(false);
  const [deleteConfirm, setDeleteConfirm] = useState<DashboardView>();

  const locked = operation.busy || editorOpen || !!deleteConfirm;
  usePageRetention(!locked, editorOpen || operation.busy || !!deleteConfirm);

  const capabilitiesQuery = useData(
    ['app', 'analytics', 'capabilities'],
    ({signal}) => fetchAnalyticsCapabilities(signal),
    {retry: false, staleTime: 30_000},
  );
  const canManage = capabilitiesQuery.data?.canManage === true;

  const dashboardsQuery = useData(
    ['app', 'analytics', 'dashboards'],
    ({signal}) => fetchDashboards(signal),
    {retry: false},
  );
  const dashboards = dashboardsQuery.data ?? [];

  useEffect(() => {
    if (!dashboards.length) {
      setActiveDashboardId(undefined);
      return;
    }
    if (!activeDashboardId || !dashboards.some(d => d.id === activeDashboardId)) {
      setActiveDashboardId(dashboards[0].id);
    }
  }, [dashboards, activeDashboardId]);

  const activeDashboard = useMemo(
    () => dashboards.find(d => d.id === activeDashboardId),
    [dashboards, activeDashboardId],
  );

  const evaluationQuery = useData(
    ['app', 'analytics', 'evaluate', activeDashboardId],
    ({signal}) => evaluateDashboard(activeDashboardId!, signal),
    {enabled: Boolean(activeDashboardId), retry: false},
  );

  const targetsQuery = useData(
    ['app', 'analytics', 'targets'],
    ({signal}) => fetchAnalyticsTargets(signal),
    {enabled: canManage && editorOpen, retry: false, staleTime: 30_000},
  );

  const refreshAll = useCallback(async () => {
    await dashboardsQuery.refetch();
    if (activeDashboardId) {
      await evaluationQuery.refetch();
    }
  }, [dashboardsQuery, evaluationQuery, activeDashboardId]);

  const openRuntimePage = useCallback(
    (applicationId: string, pageId: string) => {
      navigate(`/app/runtime/${encodeURIComponent(applicationId)}/${encodeURIComponent(pageId)}`);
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
      setEditorOpen(false);
      setEditingDashboard(undefined);
      setActiveDashboardId(saved.id);
      await dashboardsQuery.refetch();
      await evaluationQuery.refetch();
      message.success(editingDashboard ? '驾驶舱配置已更新' : '经营分析驾驶舱已创建');
    } finally {
      operation.finish(controller);
      if (operation.current()) setSaving(false);
    }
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
              经营分析驾驶舱
            </Typography.Title>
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
              ...(canManage
                ? [
                    {
                      key: 'create',
                      sort: 1,
                      text: '新建驾驶舱',
                      type: 'primary' as const,
                      icon: 'PlusOutlined',
                      argumentMinSize: 0,
                      argumentMaxSize: 1,
                      disabled: locked,
                    },
                    ...(activeDashboard
                      ? [
                          {
                            key: 'edit',
                            sort: 2,
                            text: '编排组件',
                            icon: 'EditOutlined',
                            argumentMinSize: 1,
                            argumentMaxSize: 1,
                            disabled: locked,
                          },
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
                  ]
                : []),
            ]}
            onButtonEvents={{
              refresh: () => void refreshAll(),
              create: () => {
                setEditingDashboard(undefined);
                setEditorOpen(true);
              },
              edit: () => {
                if (!activeDashboard) return;
                setEditingDashboard(activeDashboard);
                setEditorOpen(true);
              },
              delete: () => {
                if (activeDashboard) setDeleteConfirm(activeDashboard);
              },
            }}
          />
        }
      >
        {dashboards.length > 0 && (
          <Tabs
            activeKey={activeDashboardId}
            onChange={setActiveDashboardId}
            style={{marginBottom: -12}}
            items={dashboards.map(item => ({key: item.id, label: item.name}))}
          />
        )}
        {activeDashboard?.description && (
          <Typography.Paragraph type="secondary" style={{marginTop: 12, marginBottom: 0}}>
            {activeDashboard.description}
          </Typography.Paragraph>
        )}
      </Card>

      {dashboardsQuery.error && (
        <Alert showIcon type="error" title="经营分析驾驶舱列表加载失败" style={{marginBottom: 16}}/>
      )}

      {!dashboardsQuery.isLoading && dashboards.length === 0 ? (
        <Card>
          <Empty
            description={
              canManage
                ? '当前租户尚未配置经营分析驾驶舱，点击右上角「新建驾驶舱」开始跨应用指标编排'
                : '当前租户尚未发布经营分析驾驶舱'
            }
          />
        </Card>
      ) : (
        <Spin spinning={dashboardsQuery.isLoading || evaluationQuery.isFetching}>
          <Row gutter={[16, 16]}>
            {(evaluation?.widgets ?? []).map(widget => (
              <Col key={widget.widgetId} xs={24} md={Math.min(24, Math.max(widget.span, 12))} lg={widget.span}>
                <AnalyticsWidgetCard widget={widget} onOpenPage={openRuntimePage}/>
              </Col>
            ))}
          </Row>
        </Spin>
      )}

      <DashboardEditorDrawer
        open={editorOpen}
        editing={editingDashboard}
        targets={targetsQuery.data ?? []}
        saving={saving}
        onClose={() => {
          setEditorOpen(false);
          setEditingDashboard(undefined);
        }}
        onSave={handleSaveDashboard}
      />

      <Modal
        title="确认删除经营分析驾驶舱"
        open={Boolean(deleteConfirm)}
        confirmLoading={saving}
        okButtonProps={{danger: true}}
        okText="确认删除"
        cancelText="取消"
        onOk={() => void confirmDelete()}
        onCancel={() => setDeleteConfirm(undefined)}
      >
        <Typography.Text>
          确定要删除驾驶舱「{deleteConfirm?.name}」吗？该操作仅删除驾驶舱编排配置，不会影响底层业务表单数据。
        </Typography.Text>
      </Modal>
    </section>
  );
}

function AnalyticsWidgetCard({
  widget,
  onOpenPage,
}: {
  widget: WidgetResult;
  onOpenPage: (applicationId: string, pageId: string) => void;
}) {
  const sourceBadge = widget.applicationName && widget.pageName
    ? `${widget.applicationName} · ${widget.pageName}`
    : undefined;

  const extra = widget.accessible ? (
    <TableActions
      appearance="row"
      selectedKeys={[widget.widgetId]}
      selectedRows={[widget]}
      buttons={[
        {key: 'drill', sort: 0, text: '进入台账', icon: 'ExportOutlined', argumentMinSize: 1, argumentMaxSize: 1},
      ]}
      onButtonEvents={{drill: () => onOpenPage(widget.applicationId, widget.pageId)}}
    />
  ) : null;

  if (!widget.accessible) {
    return (
      <Card size="small" title={widget.title} style={{height: '100%'}}>
        <Alert
          showIcon
          type="warning"
          title="当前账号无权查看该数据指标"
          description={`受服务端页面/字段权限策略保护 (${widget.errorReason ?? 'ACCESS_DENIED'})`}
        />
      </Card>
    );
  }

  if (widget.kind === 'KPI') {
    const color = TONE_COLOR[widget.tone] ?? TONE_COLOR.DEFAULT;
    return (
      <Card
        size="small"
        hoverable
        onClick={() => onOpenPage(widget.applicationId, widget.pageId)}
        style={{height: '100%', borderTop: `3px solid ${color}`}}
      >
        <Space direction="vertical" size={4} style={{width: '100%'}}>
          <Space style={{width: '100%', justifyContent: 'space-between'}}>
            <Typography.Text type="secondary">{widget.title}</Typography.Text>
            {sourceBadge && <Tag color={TONE_TAG[widget.tone]}>{widget.applicationName}</Tag>}
          </Space>
          <Statistic
            value={formatMetricNumber(widget.value)}
            suffix={widget.unit ?? undefined}
            valueStyle={{color, fontWeight: 600}}
          />
          <Typography.Text type="secondary" style={{fontSize: 12}}>
            {widget.pageName} · 统计 {widget.recordCount} 条记录{widget.truncated ? '（已达上限抽样）' : ''}
          </Typography.Text>
        </Space>
      </Card>
    );
  }

  if (widget.kind === 'BREAKDOWN') {
    const buckets = widget.buckets ?? [];
    const maxVal = Math.max(
      ...buckets.map(b => Math.max(0, Number(b.value ?? b.count ?? 0))),
      1,
    );
    const strokeColor = TONE_COLOR[widget.tone] ?? TONE_COLOR.PRIMARY;
    return (
      <Card
        size="small"
        title={
          <Space>
            <span>{widget.title}</span>
            {sourceBadge && <Tag>{sourceBadge}</Tag>}
          </Space>
        }
        extra={extra}
        style={{height: '100%'}}
      >
        {buckets.length === 0 ? (
          <Empty image={Empty.PRESENTED_IMAGE_SIMPLE} description="暂无符合条件的数据"/>
        ) : (
          <Space direction="vertical" size={10} style={{width: '100%'}}>
            {buckets.map(bucket => {
              const numeric = Number(bucket.value ?? bucket.count ?? 0);
              const pct = Math.min(100, Math.round((numeric / maxVal) * 100));
              const sharePct = Math.round(Number(bucket.share ?? 0) * 100);
              return (
                <div key={bucket.key}>
                  <Space style={{width: '100%', justifyContent: 'space-between', marginBottom: 2}}>
                    <Typography.Text strong>{bucket.label}</Typography.Text>
                    <Typography.Text type="secondary">
                      {formatMetricNumber(bucket.value ?? bucket.count)}
                      {widget.unit ? ` ${widget.unit}` : ''} · {bucket.count} 条 ({sharePct}%)
                    </Typography.Text>
                  </Space>
                  <Progress percent={pct} showInfo={false} strokeColor={strokeColor} size="small"/>
                </div>
              );
            })}
          </Space>
        )}
      </Card>
    );
  }

  const alertColumns: ColumnsType<Record<string, unknown>> = (widget.columns ?? []).map(col => ({
    title: col.label,
    dataIndex: col.fieldId,
    key: col.fieldId,
    ellipsis: true,
    render: (value: unknown) => {
      if (value == null || value === '') return '—';
      const str = String(value);
      if (STATUS_TAG_COLORS[str]) {
        return <Tag color={STATUS_TAG_COLORS[str]}>{str}</Tag>;
      }
      if (col.type === 'DECIMAL' || col.type === 'INT32' || col.type === 'INT64') {
        return formatMetricNumber(value as number | string);
      }
      return str;
    },
  }));

  return (
    <Card
      size="small"
      title={
        <Space>
          <span>{widget.title}</span>
          <Tag color={TONE_TAG[widget.tone]}>{widget.recordCount} 条</Tag>
          {sourceBadge && <Tag>{sourceBadge}</Tag>}
        </Space>
      }
      extra={extra}
      style={{height: '100%'}}
    >
      <DataTable<Record<string, unknown>>
        rowKey="_recordId"
        size="small"
        columns={alertColumns}
        dataSource={widget.rows ?? []}
        settings={false}
        pagination={false}
        defaultOrder="provided"
        scroll={{x: 'max-content', y: 260}}
      />
    </Card>
  );
}
