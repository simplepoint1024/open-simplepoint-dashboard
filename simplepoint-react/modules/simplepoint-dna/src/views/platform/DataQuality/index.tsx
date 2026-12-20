import StatusTag from '@simplepoint/components/StatusTag';
import {useRegisterPageAiContext} from '@simplepoint/components/AiCopilot/pageContext';
import {formatDateTime} from '@simplepoint/shared/format/temporal';
import api from '@/api';
import SimpleTable from '@simplepoint/components/SimpleTable';
import {get} from '@simplepoint/shared/api/methods';
import {useI18n} from '@simplepoint/shared/hooks/useI18n';
import {usePageSelected} from '@simplepoint/shared/page/hooks';
import type {TableSchema} from '@simplepoint/shared/hooks/useSchema';
import type {Page} from '@simplepoint/shared/types/request';
import {Alert, App as AntApp, Tag} from 'antd';
import {useCallback, useEffect, useMemo, useState} from 'react';
import {resolveErrorMessage} from '../shared';

const baseConfig = api['platform.dna-data-quality'];
const dataSourceConfig = api['platform.dna-data-sources'];

type DataSourceOption = {
  id: string;
  code?: string;
  name?: string;
  enabled?: boolean;
};

const SEVERITY_COLORS: Record<string, string> = {
  INFO: 'blue',
  WARNING: 'orange',
  ERROR: 'red',
  CRITICAL: 'magenta',
};

const App = () => {
  const {t, ensure, locale} = useI18n();
  const {message} = AntApp.useApp();
  const selected = usePageSelected();
  useRegisterPageAiContext(
    {
      domain: 'DNA',
      route: '/dna/data-management/data-quality',
      title: t('menu.dna.dataQuality', '数据质量'),
      preferredAgentCode: 'dna-copilot',
      suggestedPrompts: ['列出当前已配置的数据质量校验规则', '帮我起草一条非空检查数据质量规则并提交确认'],
    },
    selected,
  );
  const [dataSources, setDataSources] = useState<DataSourceOption[]>([]);
  const [loaded, setLoaded] = useState(false);

  const ruleTypes = useMemo(() => [
    {const: 'NOT_NULL', title: t('dna.dataQuality.ruleType.NOT_NULL', '非空检查 (NOT_NULL)')},
    {const: 'UNIQUE', title: t('dna.dataQuality.ruleType.UNIQUE', '唯一性检查 (UNIQUE)')},
    {const: 'RANGE', title: t('dna.dataQuality.ruleType.RANGE', '范围检查 (RANGE)')},
    {const: 'REGEX', title: t('dna.dataQuality.ruleType.REGEX', '正则匹配 (REGEX)')},
    {const: 'ROW_COUNT', title: t('dna.dataQuality.ruleType.ROW_COUNT', '行数检查 (ROW_COUNT)')},
    {const: 'CUSTOM_SQL', title: t('dna.dataQuality.ruleType.CUSTOM_SQL', '自定义SQL (CUSTOM_SQL)')},
  ], [t]);

  const severities = useMemo(() => [
    {const: 'INFO', title: t('dna.dataQuality.severity.INFO', '信息 (INFO)')},
    {const: 'WARNING', title: t('dna.dataQuality.severity.WARNING', '警告 (WARNING)')},
    {const: 'ERROR', title: t('dna.dataQuality.severity.ERROR', '错误 (ERROR)')},
    {const: 'CRITICAL', title: t('dna.dataQuality.severity.CRITICAL', '严重 (CRITICAL)')},
  ], [t]);

  useEffect(() => {
    void ensure([...baseConfig.i18nNamespaces, ...dataSourceConfig.i18nNamespaces]);
  }, [ensure, locale]);

  const loadDataSources = useCallback(async () => {
    const page = await get<Page<DataSourceOption>>(dataSourceConfig.baseUrl, {page: 0, size: 200});
    setDataSources((page.content ?? []).filter((ds) => ds.enabled !== false));
    setLoaded(true);
  }, []);

  useEffect(() => {
    void loadDataSources().catch((error) => {
      setLoaded(true);
      message.error(resolveErrorMessage(error, t('dna.dataQuality.error.loadDataSources', 'Failed to load data source list')));
    });
  }, [loadDataSources, message, t]);

  const formSchemaTransform = useCallback((schema: TableSchema) => {
    const nextSchema = structuredClone(schema ?? {});
    const properties = nextSchema?.properties ?? {};
    if (properties.catalogId) {
      properties.catalogId.title = t('dna.dataQuality.title.catalogId', 'Data Source');
      properties.catalogId.oneOf = dataSources.map((ds) => ({
        const: ds.id,
        title: ds.name || ds.code || ds.id,
      }));
    }
    if (properties.ruleType) {
      properties.ruleType.oneOf = ruleTypes;
    }
    if (properties.severity) {
      properties.severity.oneOf = severities;
    }
    delete properties.catalogName;
    delete properties.lastRunStatus;
    delete properties.lastRunMessage;
    delete properties.lastRunAt;
    return nextSchema;
  }, [dataSources, ruleTypes, severities, t]);

  const columnOverrides = useMemo(() => ({
    catalogId: {
      title: t('dna.dataQuality.title.catalogId', 'Data Source'),
      width: 150,
      render: (_: string, record: {catalogName?: string}) =>
        record.catalogName || '-',
    },
    ruleType: {
      title: t('dna.dataQuality.title.ruleType', 'Rule Type'),
      width: 130,
      render: (value?: string) => {
        const label = ruleTypes.find((rt) => rt.const === value)?.title ?? value;
        return <Tag color="blue">{label}</Tag>;
      },
    },
    severity: {
      title: t('dna.dataQuality.title.severity', 'Severity'),
      width: 90,
      render: (value?: string) => (
        <Tag color={SEVERITY_COLORS[value ?? ''] ?? 'default'}>{severities.find(item => item.const === value)?.title ?? value ?? '—'}</Tag>
      ),
    },
    lastRunStatus: {
      title: t('dna.dataQuality.title.lastRunStatus', 'Last Status'),
      width: 100,
      render: (value?: string) =>
        value ? <StatusTag tone={value === 'PASSED' ? 'success' : value === 'FAILED' || value === 'ERROR' ? 'error' : 'neutral'}
          label={value === 'PASSED' ? t('dna.dataQuality.status.passed', '通过') : value === 'FAILED' ? t('dna.dataQuality.status.failed', '未通过')
            : value === 'ERROR' ? t('dna.dataQuality.status.error', '执行错误') : value}/> : '—',
    },
    lastRunAt: {
      title: t('dna.dataQuality.title.lastRunAt', 'Last Run'),
      width: 170,
      render: (value?: string) =>
        value ? formatDateTime(value) : '-',
    },
    enabled: {
      title: t('dna.dataQuality.title.enabled', 'Status'),
      width: 80,
      render: (value?: boolean) => (
        <Tag color={value ? 'green' : 'red'}>{value ? t('dna.dataQuality.state.enabled', 'Enabled') : t('dna.dataQuality.state.disabled', 'Disabled')}</Tag>
      ),
    },
  }), [ruleTypes, severities, t]);

  return (
    <div style={{height: '100%', minHeight: 0, display: 'flex', flexDirection: 'column', overflow: 'hidden'}}>
      {loaded && dataSources.length === 0 ? (
        <Alert type="warning" showIcon style={{marginBottom: 16, flexShrink: 0}}
          message={t('dna.dataQuality.alert.noDataSources', 'No data sources available. Please add and enable a data source first.')}
        />
      ) : null}
      <div style={{flex: 1, minHeight: 0}}>
        <SimpleTable
          {...baseConfig}
          formSchemaTransform={formSchemaTransform}
          columnOverrides={columnOverrides}
        />
      </div>
    </div>
  );
};

export default App;
