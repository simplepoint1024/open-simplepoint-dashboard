import {useQueryScope} from '@simplepoint/shared/hooks/useQueryScope';
import {PLUGINS_CHANGED_EVENT} from '@simplepoint/shared/plugins/dynamicRemoteRuntime';
import {ApiOutlined} from '@simplepoint/shared/types/icon';
import {Card, Col, Row, Space, Spin, Tag, Typography} from 'antd';
import {useCallback, useEffect, useState} from 'react';
import DynamicRemoteMount from '../PluginRuntime/DynamicRemoteMount';
import TableActions from '../Table/Actions';
import AnalyticsWidgetCard from './WidgetCard';
import {
  evaluatePluginAnalyticsWidgets,
  fetchActiveAnalyticsPluginSources,
  fetchActiveAnalyticsWidgetExtensions,
  resolveAnalyticsWidgetRemoteSpec,
  resolveAnalyticsWidgetSpan,
  type AnalyticsPluginExtension,
} from './pluginSources';
import type {DateRangePreset, WidgetResult} from './types';

export interface PluginAnalyticsPanelProps {
  dateRange: DateRangePreset;
  refreshToken?: number;
  onDrillRoute?: (route: string) => void;
}

interface RemoteAnalyticsWidgetItem {
  extension: AnalyticsPluginExtension;
  remoteSpec: string;
  span: number;
}

/**
 * Cockpit EP-04 Plugin Analytics Source & Remote Widget panel.
 * Automatically discovers active tenant ANALYTICS_DATASOURCE and ANALYTICS_WIDGET plugin
 * extensions (such as invoice.tax_summary@1, invoice.compliance_metrics@1, and Tier 2
 * Module Federation remote analytics widgets) and renders them inside isolated boundaries.
 */
export default function PluginAnalyticsPanel({dateRange, refreshToken = 0, onDrillRoute}: PluginAnalyticsPanelProps) {
  const scope = useQueryScope();
  const [sources, setSources] = useState<AnalyticsPluginExtension[]>([]);
  const [widgets, setWidgets] = useState<WidgetResult[]>([]);
  const [remoteWidgets, setRemoteWidgets] = useState<RemoteAnalyticsWidgetItem[]>([]);
  const [loading, setLoading] = useState(false);

  const load = useCallback(
    async (signal?: AbortSignal) => {
      setLoading(true);
      try {
        const [activeSources, activeWidgetExts] = await Promise.all([
          fetchActiveAnalyticsPluginSources(signal),
          fetchActiveAnalyticsWidgetExtensions(signal),
        ]);
        if (signal?.aborted) return;

        setSources(activeSources);
        const resolvedRemotes: RemoteAnalyticsWidgetItem[] = [];
        for (const ext of activeWidgetExts) {
          const remoteSpec = resolveAnalyticsWidgetRemoteSpec(ext);
          if (remoteSpec) {
            resolvedRemotes.push({
              extension: ext,
              remoteSpec,
              span: resolveAnalyticsWidgetSpan(ext),
            });
          }
        }
        setRemoteWidgets(resolvedRemotes);

        if (activeSources.length === 0) {
          setWidgets([]);
          return;
        }
        const evaluated = await evaluatePluginAnalyticsWidgets(activeSources, dateRange, signal);
        if (!signal?.aborted) {
          setWidgets(evaluated.filter((item) => item.accessible || item.errorReason !== 'ACCESS_DENIED'));
        }
      } finally {
        if (!signal?.aborted) setLoading(false);
      }
    },
    [dateRange],
  );

  useEffect(() => {
    const controller = new AbortController();
    void load(controller.signal);
    return () => controller.abort();
  }, [load, scope, refreshToken]);

  useEffect(() => {
    if (typeof window === 'undefined') return;
    let activeController: AbortController | null = null;
    const onPluginsChanged = () => {
      activeController?.abort();
      activeController = new AbortController();
      void load(activeController.signal);
    };
    window.addEventListener(PLUGINS_CHANGED_EVENT, onPluginsChanged);
    return () => {
      window.removeEventListener(PLUGINS_CHANGED_EVENT, onPluginsChanged);
      activeController?.abort();
    };
  }, [load]);

  if (!loading && sources.length === 0 && remoteWidgets.length === 0) {
    return null;
  }

  return (
    <Card
      size="small"
      style={{marginTop: 16}}
      title={
        <Space wrap size={8}>
          <ApiOutlined style={{color: '#1677ff'}} />
          <Typography.Text strong>插件扩展分析指标</Typography.Text>
          {sources.map((src) => (
            <Tag key={src.extensionKey} color="gold">
              {src.pluginName} · {src.title}
            </Tag>
          ))}
          {remoteWidgets.map(({extension}) => (
            <Tag key={`remote_${extension.extensionKey}`} color="geekblue">
              {extension.pluginName} · {extension.title || extension.extensionKey}
            </Tag>
          ))}
        </Space>
      }
      extra={
        <TableActions
          selectedKeys={[]}
          selectedRows={[]}
          buttons={[
            {
              key: 'refreshPluginAnalytics',
              sort: 0,
              icon: 'ReloadOutlined',
              text: '刷新插件指标',
              disabled: loading,
              onClick: () => void load(),
            },
          ]}
        />
      }
    >
      <Spin spinning={loading}>
        <Row gutter={[16, 16]}>
          {widgets.map((widget) => (
            <Col key={widget.widgetId} xs={24} md={Math.min(24, Math.max(widget.span, 12))} lg={widget.span}>
              <AnalyticsWidgetCard widget={widget} onDrillRoute={onDrillRoute} />
            </Col>
          ))}
          {remoteWidgets.map(({extension, remoteSpec, span}) => (
            <Col
              key={`remote_widget_${extension.extensionKey}`}
              xs={24}
              md={Math.min(24, Math.max(span, 12))}
              lg={span}
            >
              <DynamicRemoteMount
                remoteSpec={remoteSpec}
                pluginId={extension.pluginId}
                title={extension.title || extension.extensionKey}
                componentProps={{
                  dateRange,
                  onDrillRoute,
                  extensionKey: extension.extensionKey,
                  descriptor: extension.descriptor,
                }}
              />
            </Col>
          ))}
        </Row>
      </Spin>
    </Card>
  );
}
