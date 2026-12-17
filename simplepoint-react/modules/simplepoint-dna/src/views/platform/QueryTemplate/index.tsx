import api from '@/api';
import {ApiOutlined, CodeOutlined, CopyOutlined, PlayCircleOutlined} from '@simplepoint/shared/types/icon';
import DataTable from '@simplepoint/components/DataTable';
import SimpleTable from '@simplepoint/components/SimpleTable';
import TableActions from '@simplepoint/components/Table/Actions';
import type {TableButtonProps} from '@simplepoint/components/Table';
import {get, post} from '@simplepoint/shared/api/methods';
import {useI18n} from '@simplepoint/shared/hooks/useI18n';
import {useQueryScope} from '@simplepoint/shared/hooks/useQueryScope';
import type {TableSchema} from '@simplepoint/shared/hooks/useSchema';
import {usePageSelected} from '@simplepoint/shared/page/hooks';
import {DEFAULT_TABLE_PAGE_SIZE, TABLE_PAGE_SIZES} from '@simplepoint/shared/types/pagination';
import type {Page} from '@simplepoint/shared/types/request';
import {Alert, App as AntApp, Drawer, Input, InputNumber, Segmented, Space, Tag, Typography} from 'antd';
import type {ColumnsType} from 'antd/es/table';
import {useCallback, useEffect, useMemo, useState} from 'react';
import {useNavigate} from 'react-router';
import {
  copyTextToClipboard,
  resolveErrorMessage,
  resolveSqlDiagnosticError,
  SQL_CONSOLE_ROUTE,
  stashSqlConsoleHandoff,
  type SqlDiagnosticError,
} from '../shared';
import {coerceParameterValue, extractSqlParameters, type ParameterValueType} from '../SqlConsole/sqlConsoleParameters';
import {SqlErrorBanner} from '../SqlConsole/SqlErrorBanner';
import type {ResultRow, SqlExecutionMode, SqlQueryResult} from '../SqlConsole/types';

const baseConfig = api['platform.dna-federation-query-templates'];
const dataSourceConfig = api['platform.dna-data-sources'];

type JdbcDataSourceOption = {
  id: string;
  code?: string;
  name?: string;
  enabled?: boolean;
};

type QueryTemplateRow = {
  id: string;
  code?: string;
  name?: string;
  catalogId?: string;
  catalogCode?: string;
  catalogName?: string;
  sql?: string;
  description?: string;
  isPublic?: boolean;
  enabled?: boolean;
};

type ApiParamField = {
  key: string;
  label: string;
  kind: 'named' | 'positional';
  value: string;
  valueType: ParameterValueType;
};

const App = () => {
  const {t, ensure, locale} = useI18n();
  const {message} = AntApp.useApp();
  const navigate = useNavigate();
  const selected = usePageSelected();
  const [dataSources, setDataSources] = useState<JdbcDataSourceOption[]>([]);
  const [dataSourcesLoaded, setDataSourcesLoaded] = useState(false);

  // Data API test runner state
  const [apiTarget, setApiTarget] = useState<QueryTemplateRow | null>(null);
  const [apiParams, setApiParams] = useState<ApiParamField[]>([]);
  const [apiMode, setApiMode] = useState<SqlExecutionMode>('FEDERATION');
  const [apiMaxRows, setApiMaxRows] = useState<number | null>(100);
  const [apiRunning, setApiRunning] = useState(false);
  const [apiResult, setApiResult] = useState<SqlQueryResult | null>(null);
  const [apiError, setApiError] = useState<SqlDiagnosticError | null>(null);

  useEffect(() => {
    void ensure([...baseConfig.i18nNamespaces, ...dataSourceConfig.i18nNamespaces]);
  }, [ensure, locale]);

  const loadDataSources = useCallback(async () => {
    const page = await get<Page<JdbcDataSourceOption>>(dataSourceConfig.baseUrl, {page: 0, size: 200});
    setDataSources((page.content ?? []).filter((ds) => ds.enabled !== false));
    setDataSourcesLoaded(true);
  }, []);

  useEffect(() => {
    void loadDataSources().catch((error) => {
      setDataSourcesLoaded(true);
      message.error(resolveErrorMessage(error, t('dna.federation.queryTemplates.error.loadDataSources', '数据源列表加载失败')));
    });
  }, [loadDataSources, message, t]);

  const openApiRunner = useCallback((row: QueryTemplateRow) => {
    const detected = extractSqlParameters(row.sql || '');
    const fields: ApiParamField[] = [
      ...detected.named.map(name => ({
        key: name,
        label: `:${name}`,
        kind: 'named' as const,
        value: '',
        valueType: 'string' as const,
      })),
      ...Array.from({length: detected.positionalCount}, (_, idx) => ({
        key: `pos_${idx + 1}`,
        label: `? (#${idx + 1})`,
        kind: 'positional' as const,
        value: '',
        valueType: 'string' as const,
      })),
    ];
    setApiTarget(row);
    setApiParams(fields);
    setApiMode('FEDERATION');
    setApiMaxRows(100);
    setApiResult(null);
    setApiError(null);
  }, []);

  const executeTemplateApi = useCallback(async () => {
    if (!apiTarget) return;
    setApiRunning(true);
    setApiError(null);
    try {
      const namedParameters: Record<string, unknown> = {};
      const parameters: unknown[] = [];
      for (const field of apiParams) {
        const coerced = coerceParameterValue(field.value, field.valueType);
        if (field.kind === 'named') {
          namedParameters[field.key] = coerced;
        } else {
          parameters.push(coerced);
        }
      }
      const res = await post<SqlQueryResult>(`${baseConfig.baseUrl}/${encodeURIComponent(apiTarget.id)}/execute`, {
        catalogCode: apiTarget.catalogCode || undefined,
        executionMode: apiMode,
        maxRows: apiMaxRows || undefined,
        ...(parameters.length > 0 ? {parameters} : {}),
        ...(Object.keys(namedParameters).length > 0 ? {namedParameters} : {}),
      });
      setApiResult(res);
    } catch (error) {
      setApiError(resolveSqlDiagnosticError(error, t('dna.federation.queryTemplates.page.error.execute', '模板执行失败')));
    } finally {
      setApiRunning(false);
    }
  }, [apiMaxRows, apiMode, apiParams, apiTarget, t]);

  const formSchemaTransform = useCallback((schema: TableSchema) => {
    const nextSchema = structuredClone(schema ?? {});
    const properties = nextSchema?.properties ?? {};
    if (properties.catalogId) {
      properties.catalogId.title = t('dna.federation.queryTemplates.title.catalogId', '数据源');
      properties.catalogId.oneOf = dataSources.map((ds) => ({
        const: ds.id,
        title: ds.name || ds.code || ds.id,
      }));
    }
    if (properties.sql) {
      properties.sql['x-ui'] = {...(properties.sql['x-ui'] ?? {}), widget: 'textarea'};
    }
    delete properties.catalogCode;
    delete properties.catalogName;
    return nextSchema;
  }, [dataSources, t]);

  const columnOverrides = useMemo(() => ({
    catalogId: {
      title: t('dna.federation.queryTemplates.title.catalogId', '数据源'),
      width: 180,
      render: (_: string, record: {catalogName?: string; catalogCode?: string}) =>
        record.catalogName || record.catalogCode || '-',
    },
    isPublic: {
      title: t('dna.federation.queryTemplates.title.isPublic', '公开'),
      width: 80,
      render: (value?: boolean) => (
        <Tag color={value ? 'green' : 'default'}>
          {value
            ? t('dna.federation.queryTemplates.value.public', '是')
            : t('dna.federation.queryTemplates.value.private', '否')}
        </Tag>
      ),
    },
    enabled: {
      title: t('dna.federation.queryTemplates.title.enabled', '状态'),
      width: 80,
      render: (value?: boolean) => (
        <Tag color={value ? 'green' : 'red'}>
          {value
            ? t('dna.federation.queryTemplates.value.enabled', '启用')
            : t('dna.federation.queryTemplates.value.disabled', '禁用')}
        </Tag>
      ),
    },
  }), [t]);

  const customButtons = useMemo<TableButtonProps[]>(() => [
    {
      key: 'openInConsole',
      sort: 10,
      argumentMinSize: 1,
      argumentMaxSize: 1,
      icon: <CodeOutlined />,
      text: t('dna.federation.queryTemplates.page.button.openInConsole', '在 SQL 控制台打开'),
    },
    {
      key: 'testDataApi',
      sort: 11,
      argumentMinSize: 1,
      argumentMaxSize: 1,
      icon: <ApiOutlined />,
      text: t('dna.federation.queryTemplates.page.button.testApi', '试运行 Data API'),
    },
  ], [t]);

  const customButtonEvents = useMemo(() => ({
    openInConsole: (_keys: React.Key[], rows: QueryTemplateRow[]) => {
      const row = rows[0];
      if (!row?.sql) return;
      stashSqlConsoleHandoff({
        catalogCode: row.catalogCode,
        sql: row.sql,
        title: `${row.name || row.code || 'template'}.sql`,
      });
      void navigate(SQL_CONSOLE_ROUTE);
    },
    testDataApi: (_keys: React.Key[], rows: QueryTemplateRow[]) => {
      if (rows[0]) openApiRunner(rows[0]);
    },
  }), [navigate, openApiRunner]);

  const apiResultColumns = useMemo<ColumnsType<ResultRow>>(() => (apiResult?.columns ?? []).map((col, idx) => ({
    key: `${col.name}-${idx}`,
    dataIndex: ['values', idx],
    title: col.name,
    width: 160,
    ellipsis: true,
    render: value => value == null ? <Tag>NULL</Tag> : typeof value === 'object' ? JSON.stringify(value) : String(value),
  })), [apiResult]);

  const apiResultRows = useMemo<ResultRow[]>(() => (apiResult?.rows ?? []).map((row, idx) => ({
    key: idx,
    values: row ?? [],
  })), [apiResult]);

  const apiEndpointPath = apiTarget?.code
    ? `${baseConfig.baseUrl}/code/${encodeURIComponent(apiTarget.code)}/execute`
    : apiTarget
      ? `${baseConfig.baseUrl}/${encodeURIComponent(apiTarget.id)}/execute`
      : '';

  const curlSnippet = apiTarget ? (() => {
    const sampleNamed = Object.fromEntries(apiParams.filter(p => p.kind === 'named').map(p => [p.key, p.value || 'value']));
    const body = JSON.stringify({
      executionMode: apiMode,
      maxRows: apiMaxRows || 100,
      ...(Object.keys(sampleNamed).length > 0 ? {namedParameters: sampleNamed} : {}),
    });
    return `curl -X POST "${window.location.origin}${apiEndpointPath}" \\\n  -H "Content-Type: application/json" \\\n  -H "Authorization: Bearer <YOUR_TOKEN>" \\\n  -d '${body}'`;
  })() : '';

  return (
    <div style={{height: '100%', minHeight: 0, display: 'flex', flexDirection: 'column', overflow: 'hidden'}}>
      {dataSourcesLoaded && dataSources.length === 0 ? (
        <Alert
          type="info"
          closable
          showIcon
          style={{marginBottom: 12, flexShrink: 0}}
          title={t(
            'dna.federation.queryTemplates.message.noDataSources',
            '暂无可用数据源，查询模板可不绑定数据源。'
          )}
        />
      ) : null}
      <div style={{flex: 1, minHeight: 0}}>
        <SimpleTable<QueryTemplateRow>
          {...baseConfig}
          formSchemaTransform={formSchemaTransform}
          columnOverrides={columnOverrides}
          customButtons={customButtons}
          customButtonEvents={customButtonEvents}
        />
      </div>

      <Drawer
        title={apiTarget
          ? `${t('dna.federation.queryTemplates.page.api.title', '模板 Data API 试运行')} · ${apiTarget.name || apiTarget.code}`
          : ''}
        open={Boolean(apiTarget) && selected}
        onClose={() => setApiTarget(null)}
        width={780}
        destroyOnHidden
        extra={apiTarget ? (
          <TableActions selectedKeys={[]} selectedRows={[]} buttons={[
            {
              key: 'copyCurl',
              sort: 0,
              size: 'small',
              icon: <CopyOutlined />,
              text: t('dna.federation.queryTemplates.page.api.copyCurl', '复制 cURL'),
              onClick: () => void copyTextToClipboard(curlSnippet).then(ok => {
                if (ok) message.success(t('dna.federation.queryTemplates.page.success.copied', '已复制到剪贴板'));
              }),
            },
            {
              key: 'run',
              sort: 1,
              size: 'small',
              type: 'primary',
              icon: <PlayCircleOutlined />,
              loading: apiRunning,
              text: t('dna.federation.queryTemplates.page.api.execute', '执行测试'),
              onClick: () => void executeTemplateApi(),
            },
          ]} />
        ) : undefined}
      >
        {apiTarget ? (
          <Space orientation="vertical" size={14} style={{display: 'flex'}}>
            <Alert
              type="info"
              showIcon
              title={`POST ${apiEndpointPath}`}
              description={<pre style={{whiteSpace: 'pre-wrap', margin: 0, fontFamily: 'monospace', fontSize: 12}}>{apiTarget.sql}</pre>}
            />
            <Space wrap size={12}>
              <Segmented
                size="small"
                value={apiMode}
                onChange={v => setApiMode(v as SqlExecutionMode)}
                options={[
                  {label: t('dna.federation.queryTemplates.page.api.federation', '联邦'), value: 'FEDERATION'},
                  {label: t('dna.federation.queryTemplates.page.api.native', '原生直通'), value: 'NATIVE'},
                ]}
              />
              <Space size={6}>
                <Typography.Text type="secondary">{t('dna.federation.queryTemplates.page.api.maxRows', '最大行数')}:</Typography.Text>
                <InputNumber size="small" min={1} max={10000} value={apiMaxRows} onChange={setApiMaxRows} />
              </Space>
            </Space>
            {apiParams.length > 0 ? (
              <Space orientation="vertical" size={8} style={{display: 'flex'}}>
                <Typography.Text strong>{t('dna.federation.queryTemplates.page.api.params', '模板参数')}</Typography.Text>
                {apiParams.map((field, idx) => (
                  <Space key={field.key} orientation="vertical" size={4} style={{display: 'flex'}}>
                    <Space style={{justifyContent: 'space-between', width: '100%'}}>
                      <Typography.Text code>{field.label}</Typography.Text>
                      <Segmented
                        size="small"
                        value={field.valueType}
                        onChange={val => setApiParams(prev => prev.map((item, i) => i === idx ? {...item, valueType: val as ParameterValueType} : item))}
                        options={[
                          {label: '文本', value: 'string'},
                          {label: '数字', value: 'number'},
                          {label: '布尔', value: 'boolean'},
                          {label: 'NULL', value: 'null'},
                        ]}
                      />
                    </Space>
                    <Input
                      disabled={field.valueType === 'null'}
                      value={field.valueType === 'null' ? 'NULL' : field.value}
                      onChange={e => setApiParams(prev => prev.map((item, i) => i === idx ? {...item, value: e.target.value} : item))}
                    />
                  </Space>
                ))}
              </Space>
            ) : null}
            {apiError ? <SqlErrorBanner error={apiError} onClose={() => setApiError(null)} /> : null}
            {apiResult ? (
              <Space orientation="vertical" size={8} style={{display: 'flex'}}>
                <Typography.Text type="secondary">
                  {t('dna.federation.queryTemplates.page.api.summary', '返回 {rows} 行 · 耗时 {ms} ms')
                    .replace('{rows}', String(apiResult.returnedRows))
                    .replace('{ms}', String(apiResult.executionTimeMs))}
                </Typography.Text>
                <DataTable<ResultRow>
                  storageKey="dna.query-template.api-preview"
                  rowKey="key"
                  dataSource={apiResultRows}
                  columns={apiResultColumns}
                  data-query-exception="query-template-api-preview"
                  size="small"
                  scroll={{x: 'max-content', y: 320}}
                  pagination={{
                    defaultPageSize: DEFAULT_TABLE_PAGE_SIZE,
                    showSizeChanger: true,
                    pageSizeOptions: [...TABLE_PAGE_SIZES],
                  }}
                />
              </Space>
            ) : null}
          </Space>
        ) : null}
      </Drawer>
    </div>
  );
};

export default function ScopedQueryTemplate() {
  const scope = useQueryScope();
  return <App key={JSON.stringify(scope)} />;
}
