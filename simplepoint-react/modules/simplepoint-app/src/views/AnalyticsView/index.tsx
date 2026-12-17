import {DATE_RANGE_LABELS} from '@simplepoint/components/DashboardDesigner/registry';
import AnalyticsWidgetCard from '@simplepoint/components/DashboardDesigner/WidgetCard';
import PluginAnalyticsPanel from '@simplepoint/components/DashboardDesigner/PluginAnalyticsPanel';
import TableActions from '@simplepoint/components/Table/Actions';
import {resolveApiErrorMessage} from '@simplepoint/shared/api/client';
import {useData} from '@simplepoint/shared/api/methods';
import {formatDateTime} from '@simplepoint/shared/format/temporal';
import {useI18n} from '@simplepoint/shared/hooks/useI18n';
import {useQueryScope} from '@simplepoint/shared/hooks/useQueryScope';
import {usePageLocation} from '@simplepoint/shared/page/hooks';
import {Alert, Card, Col, Empty, Row, Segmented, Space, Spin, Typography} from 'antd';
import {useCallback, useEffect, useMemo, useState} from 'react';
import {useNavigate} from 'react-router';
import {evaluateDashboard, fetchDashboard, type DateRangePreset} from '../Analytics/analyticsApi';

const DATE_RANGE_OPTIONS = (Object.keys(DATE_RANGE_LABELS) as DateRangePreset[]).map((value) => ({
  value,
  label: DATE_RANGE_LABELS[value],
}));

function parseDashboardIdFromLocation(location: string): string | null {
  const segments = location.split(/[?#]/)[0].split('/').filter(Boolean);
  if (segments.length === 4 && segments[0] === 'app' && segments[1] === 'analytics' && segments[2] === 'view') {
    return decodeURIComponent(segments[3]);
  }
  return null;
}

export default function AnalyticsViewPage() {
  const location = usePageLocation();
  const scope = useQueryScope();
  return <AnalyticsViewWorkspace key={JSON.stringify([scope, location])} location={location} />;
}

function AnalyticsViewWorkspace({location}: {location: string}) {
  const {t, locale, ensure} = useI18n();
  const navigate = useNavigate();
  const dashboardId = useMemo(() => parseDashboardIdFromLocation(location), [location]);
  const [dateRange, setDateRange] = useState<DateRangePreset>('ALL');
  const [pluginRefreshTick, setPluginRefreshTick] = useState(0);

  useEffect(() => {
    void ensure(['app-workbench', 'common']);
  }, [ensure, locale]);

  const dashboardQuery = useData(
    ['app', 'analytics', 'dashboard', dashboardId],
    ({signal}) => fetchDashboard(dashboardId!, signal),
    {enabled: Boolean(dashboardId), retry: false, staleTime: 30_000},
  );
  const dashboard = dashboardQuery.data;

  const supportsDateRange = useMemo(
    () => Boolean(dashboard?.definition.widgets.some((w) => Boolean(w.timeFieldId))),
    [dashboard],
  );
  const effectiveRange: DateRangePreset = supportsDateRange ? dateRange : 'ALL';

  const evaluationQuery = useData(
    ['app', 'analytics', 'view-evaluate', dashboardId, effectiveRange],
    ({signal}) => evaluateDashboard(dashboardId!, effectiveRange, signal),
    {enabled: Boolean(dashboardId) && !dashboardQuery.isError, retry: false, staleTime: 15_000},
  );

  const openRuntimePage = useCallback(
    (applicationId: string, pageId: string) => {
      void navigate(`/app/runtime/${encodeURIComponent(applicationId)}/${encodeURIComponent(pageId)}`);
    },
    [navigate],
  );

  if (!dashboardId) {
    return (
      <div style={{padding: 16}}>
        <Alert type="error" showIcon title={t('app.analytics.view.invalidRoute', '驾驶舱页面地址无效')} />
      </div>
    );
  }

  const loadError = dashboardQuery.error ?? evaluationQuery.error;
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
              {dashboard?.name || evaluation?.name || t('menu.app.analytics', '经营分析驾驶舱')}
            </Typography.Title>
            {evaluation?.evaluatedAt && (
              <Typography.Text type="secondary" style={{fontSize: 12}}>
                实时统计于 {formatDateTime(evaluation.evaluatedAt, locale)}
              </Typography.Text>
            )}
          </Space>
        }
        extra={
          <Space size={10} wrap>
            {supportsDateRange && (
              <Segmented
                size="small"
                value={dateRange}
                options={DATE_RANGE_OPTIONS}
                onChange={(val) => setDateRange(val as DateRangePreset)}
              />
            )}
            <TableActions
              selectedKeys={[]}
              selectedRows={[]}
              buttons={[
                {
                  key: 'refresh',
                  sort: 0,
                  icon: 'ReloadOutlined',
                  text: t('action.refresh', '刷新'),
                  disabled: dashboardQuery.isFetching || evaluationQuery.isFetching,
                  onClick: () => {
                    setPluginRefreshTick((tick) => tick + 1);
                    void dashboardQuery.refetch();
                    void evaluationQuery.refetch();
                  },
                },
              ]}
            />
          </Space>
        }
      >
        {(dashboard?.description || evaluation?.description) && (
          <Typography.Paragraph type="secondary" style={{margin: 0}}>
            {dashboard?.description || evaluation?.description}
          </Typography.Paragraph>
        )}
      </Card>

      {loadError ? (
        <Alert
          type="error"
          showIcon
          title={resolveApiErrorMessage(
            loadError,
            t('app.analytics.view.loadFailed', '无权访问或无法加载该经营分析驾驶舱'),
          )}
        />
      ) : (
        <Spin spinning={dashboardQuery.isLoading || evaluationQuery.isFetching}>
          {(evaluation?.widgets?.length ?? 0) === 0 && !evaluationQuery.isLoading ? (
            <Card>
              <Empty description={t('app.analytics.view.empty', '当前驾驶舱暂无可展示指标卡片')} />
            </Card>
          ) : (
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
          )}
          <PluginAnalyticsPanel
            dateRange={effectiveRange}
            refreshToken={pluginRefreshTick}
            onDrillRoute={(route) => void navigate(route)}
          />
        </Spin>
      )}
    </section>
  );
}
