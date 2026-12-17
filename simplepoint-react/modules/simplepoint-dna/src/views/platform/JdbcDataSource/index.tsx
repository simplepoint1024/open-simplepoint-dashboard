import api from '@/api';
import {CopyOutlined, LinkOutlined} from '@simplepoint/shared/types/icon';
import type {TableButtonProps} from '@simplepoint/components/Table';
import SimpleTable from '@simplepoint/components/SimpleTable';
import TableActions from '@simplepoint/components/Table/Actions';
import {get, post} from '@simplepoint/shared/api/methods';
import {useI18n} from '@simplepoint/shared/hooks/useI18n';
import {usePageSelected} from '@simplepoint/shared/page/hooks';
import type {TableSchema} from '@simplepoint/shared/hooks/useSchema';
import type {Page} from '@simplepoint/shared/types/request';
import {Alert, App as AntApp, Drawer, Input, InputNumber, Radio, Space, Tag, Typography} from 'antd';
import React, {useCallback, useEffect, useMemo, useState} from 'react';
import {copyTextToClipboard, formatDateTime, resolveErrorMessage} from '../shared';

const {Paragraph, Text} = Typography;
const baseConfig = api['platform.dna-data-sources'];
const driverBaseConfig = api['platform.dna-drivers'];

type JdbcDriverOption = {
  id: string;
  code?: string;
  name?: string;
  enabled?: boolean;
};

type JdbcDriverPreset = {
  code: string;
  name: string;
  databaseType: string;
  jdbcUrlPattern?: string;
  defaultPort?: number | null;
};

type JdbcDataSourceRow = {
  id?: string;
  driverId?: string;
  driverCode?: string;
  driverName?: string;
  jdbcUrl?: string;
  lastConnectStatus?: string;
  databaseProductName?: string;
  environment?: string;
  readOnly?: boolean;
};

type JdbcDataSourceConnectionResult = {
  driverCode?: string;
  jdbcUrl?: string;
  testedAt?: string;
  message?: string;
  databaseProductName?: string;
  databaseProductVersion?: string;
};

const connectStatusColorMap: Record<string, string> = {
  SUCCESS: 'green',
  FAILED: 'red',
};

const envColorMap: Record<string, string> = {
  PROD: 'red',
  STAGING: 'orange',
  TEST: 'blue',
  DEV: 'default',
};

const resolveDriverLabel = (driver: JdbcDriverOption, disabledSuffix: string) => {
  const primary = driver.name || driver.code || driver.id;
  const secondary = driver.code && driver.code !== primary ? ` (${driver.code})` : '';
  const disabled = driver.enabled === false ? disabledSuffix : '';
  return `${primary}${secondary}${disabled}`;
};

const buildJdbcUrlFromPreset = (
  preset: JdbcDriverPreset | undefined,
  host: string,
  port: number | null,
  database: string,
  extraParams: string,
): string => {
  const template = preset?.jdbcUrlPattern || 'jdbc:postgresql://{host}:{port}/{database}';
  let url = template
    .replace('{host}', host.trim() || '127.0.0.1')
    .replace('{port}', String(port ?? preset?.defaultPort ?? 5432))
    .replace('{database}', database.trim() || 'mydb')
    .replace('{serviceName}', database.trim() || 'orcl')
    .replace('{path}', database.trim() || '/data/app.db');
  const params = extraParams.trim();
  if (params) {
    const clean = params.replace(/^[?&;]+/, '');
    if (url.includes('?')) url += `&${clean}`;
    else if (url.includes(';')) url += `;${clean}`;
    else url += `?${clean}`;
  }
  return url;
};

const App = () => {
  const {t, ensure, locale} = useI18n();
  const {message, modal} = AntApp.useApp();
  const pageSelected = usePageSelected();
  const [tableKey, setTableKey] = useState(0);
  const [driverOptions, setDriverOptions] = useState<JdbcDriverOption[]>([]);
  const [driversLoaded, setDriversLoaded] = useState(false);

  // URL Builder Helper Drawer
  const [urlHelperOpen, setUrlHelperOpen] = useState(false);
  const [presets, setPresets] = useState<JdbcDriverPreset[]>([]);
  const [selectedPresetCode, setSelectedPresetCode] = useState<string>('postgresql');
  const [helperHost, setHelperHost] = useState('127.0.0.1');
  const [helperPort, setHelperPort] = useState<number | null>(5432);
  const [helperDb, setHelperDb] = useState('postgres');
  const [helperParams, setHelperParams] = useState('');

  useEffect(() => {
    void ensure(baseConfig.i18nNamespaces);
  }, [ensure, locale]);

  const refreshTable = useCallback(() => {
    setTableKey((value) => value + 1);
  }, []);

  const loadDrivers = useCallback(async () => {
    const page = await get<Page<JdbcDriverOption>>(driverBaseConfig.baseUrl, {page: 0, size: 200});
    setDriverOptions(page.content ?? []);
    setDriversLoaded(true);
  }, []);

  useEffect(() => {
    void loadDrivers().catch((error) => {
      setDriversLoaded(true);
      message.error(resolveErrorMessage(error, t('dna.dataSources.page.error.loadDrivers', '驱动列表加载失败')));
    });
  }, [loadDrivers, message, t]);

  const openUrlHelper = useCallback(async () => {
    setUrlHelperOpen(true);
    if (presets.length > 0) return;
    try {
      const list = await get<JdbcDriverPreset[]>(`${driverBaseConfig.baseUrl}/presets`);
      if (Array.isArray(list) && list.length > 0) {
        setPresets(list);
        setSelectedPresetCode(list[0].code);
        setHelperPort(list[0].defaultPort ?? 5432);
      }
    } catch {
      // Fallback gracefully
    }
  }, [presets.length]);

  const selectedPreset = useMemo(
    () => presets.find(item => item.code === selectedPresetCode) ?? presets[0],
    [presets, selectedPresetCode],
  );

  const generatedUrl = useMemo(
    () => buildJdbcUrlFromPreset(selectedPreset, helperHost, helperPort, helperDb, helperParams),
    [helperDb, helperHost, helperParams, helperPort, selectedPreset],
  );

  const formSchemaTransform = useCallback((schema: TableSchema) => {
    const nextSchema = structuredClone(schema ?? {});
    const properties = nextSchema?.properties ?? {};
    if (properties.driverId) {
      properties.driverId.title = t('dna.dataSources.title.driverId', '驱动');
      properties.driverId.oneOf = driverOptions.map((driver) => ({
        const: driver.id,
        title: resolveDriverLabel(driver, t('dna.dataSources.page.driver.disabledSuffix', ' - 已禁用')),
      }));
      properties.driverId.description = driverOptions.length > 0
        ? t('dna.dataSources.page.form.driver.description.available', '请选择已配置的 JDBC 驱动')
        : t('dna.dataSources.page.form.driver.description.empty', '请先在驱动管理页面新增驱动');
    }
    if (properties.environment) {
      delete properties.environment.enum;
      properties.environment.oneOf = [
        {const: 'DEV', title: t('dna.dataSources.page.env.DEV', '开发环境 (DEV)')},
        {const: 'TEST', title: t('dna.dataSources.page.env.TEST', '测试环境 (TEST)')},
        {const: 'STAGING', title: t('dna.dataSources.page.env.STAGING', '预发环境 (STAGING)')},
        {const: 'PROD', title: t('dna.dataSources.page.env.PROD', '生产环境 (PROD)')},
      ];
    }
    delete properties.driverCode;
    delete properties.driverName;
    return nextSchema;
  }, [driverOptions, t]);

  const columnOverrides = useMemo(() => ({
    driverId: {
      title: t('dna.dataSources.page.column.driver', '驱动'),
      width: 200,
      render: (value: string, record: JdbcDataSourceRow) => record.driverName || record.driverCode || value || '-',
    },
    environment: {
      title: t('dna.dataSources.page.column.environment', '环境'),
      width: 110,
      render: (value?: string) => {
        if (!value) return '—';
        const envLabelMap: Record<string, string> = {
          DEV: t('dna.dataSources.page.env.short.DEV', '开发'),
          TEST: t('dna.dataSources.page.env.short.TEST', '测试'),
          STAGING: t('dna.dataSources.page.env.short.STAGING', '预发'),
          PROD: t('dna.dataSources.page.env.short.PROD', '生产'),
        };
        return <Tag color={envColorMap[value] || 'default'}>{envLabelMap[value] || value}</Tag>;
      },
    },
    readOnly: {
      title: t('dna.dataSources.page.column.readOnly', '只读保护'),
      width: 100,
      render: (value?: boolean) => value
        ? <Tag color="gold">{t('dna.dataSources.page.tag.readOnly', '只读')}</Tag>
        : <Tag>{t('dna.dataSources.page.tag.readWrite', '读写')}</Tag>,
    },
    jdbcUrl: {
      width: 300,
      ellipsis: true,
    },
    lastConnectStatus: {
      width: 120,
      render: (value: string) => {
        const text = value === 'SUCCESS'
          ? t('dna.dataSources.page.status.success', '成功')
          : value === 'FAILED'
            ? t('dna.dataSources.page.status.failed', '失败')
            : t('dna.dataSources.page.state.notTested', '未测试');
        return <Tag color={connectStatusColorMap[value] || 'default'}>{text}</Tag>;
      },
    },
    databaseProductName: {
      width: 170,
      render: (value: string) => value || '-',
    },
  }), [t]);

  const handleConnect = useCallback(async (_keys: React.Key[], rows: JdbcDataSourceRow[]) => {
    const dataSource = rows?.[0];
    if (!dataSource?.id) {
      message.warning(t('dna.dataSources.page.warning.selectDataSource', '请选择要测试的数据源'));
      return;
    }

    const hide = message.loading(t('dna.dataSources.page.progress.connecting', '正在测试连接...'), 0);
    try {
      const result = await post<JdbcDataSourceConnectionResult>(`${baseConfig.baseUrl}/${dataSource.id}/connect`, {});
      hide();
      message.success(t('dna.dataSources.page.success.connect', '数据源连接成功'));
      modal.success({
        title: t('dna.dataSources.page.modal.connectSuccess.title', '连接测试成功'),
        content: (
          <div style={{marginTop: 16}}>
            <Paragraph>
              <Text strong>{t('dna.dataSources.page.field.driver', '驱动')}：</Text>
              {dataSource.driverName || result.driverCode || dataSource.driverCode || '-'}
            </Paragraph>
            <Paragraph>
              <Text strong>{t('dna.dataSources.page.field.jdbcUrl', 'JDBC URL')}：</Text>
              <Text code>{result.jdbcUrl || dataSource.jdbcUrl || '-'}</Text>
            </Paragraph>
            <Paragraph>
              <Text strong>{t('dna.dataSources.page.field.databaseProductName', '数据库产品')}：</Text>
              {result.databaseProductName || '-'}
            </Paragraph>
            <Paragraph>
              <Text strong>{t('dna.dataSources.page.field.databaseProductVersion', '数据库版本')}：</Text>
              {result.databaseProductVersion || '-'}
            </Paragraph>
            <Paragraph>
              <Text strong>{t('dna.dataSources.page.field.lastTestedAt', '测试时间')}：</Text>
              {formatDateTime(result.testedAt)}
            </Paragraph>
            <Paragraph style={{marginBottom: 0}}>
              <Text strong>{t('dna.dataSources.page.field.result', '结果')}：</Text>
              {result.message || t('dna.dataSources.page.state.connectSuccess', '连接成功')}
            </Paragraph>
          </div>
        ),
      });
      refreshTable();
    } catch (error) {
      hide();
      message.error(resolveErrorMessage(error, t('dna.dataSources.page.error.connect', '数据源连接失败')));
    }
  }, [message, modal, refreshTable, t]);

  const customButtons = useMemo<TableButtonProps[]>(() => [
    {
      key: 'urlHelper',
      sort: 15,
      icon: <LinkOutlined />,
      text: t('dna.dataSources.page.button.urlHelper', 'JDBC URL 拼装助手'),
    },
  ], [t]);

  const customButtonEvents: Record<string, (selectedRowKeys: React.Key[], selectedRows: JdbcDataSourceRow[],
    props: TableButtonProps) => void> = {
    connect: (selectedRowKeys, selectedRows) => {
      void handleConnect(selectedRowKeys, selectedRows);
    },
    urlHelper: () => {
      void openUrlHelper();
    },
  };

  return (
    <div style={{height: '100%', minHeight: 0, display: 'flex', flexDirection: 'column', overflow: 'hidden'}}>
      {driversLoaded && driverOptions.length === 0 ? (
        <Alert
          type="warning"
          showIcon
          style={{marginBottom: 16, flexShrink: 0}}
          title={t('dna.dataSources.page.alert.noDrivers.title', '当前还没有可用驱动')}
          description={t(
            'dna.dataSources.page.alert.noDrivers.description',
            '请先到驱动管理页面新增并下载 JDBC 驱动，再回来配置数据源。',
          )}
        />
      ) : null}
      <div style={{flex: 1, minHeight: 0}}>
        <SimpleTable
          key={tableKey}
          {...baseConfig}
          customButtons={customButtons}
          customButtonEvents={customButtonEvents}
          formSchemaTransform={formSchemaTransform}
          columnOverrides={columnOverrides}
          errorMessageResolver={(err) => resolveErrorMessage(err, '') || undefined}
        />
      </div>

      <Drawer
        title={t('dna.dataSources.page.urlHelper.title', 'JDBC URL 拼装助手')}
        open={urlHelperOpen && pageSelected}
        onClose={() => setUrlHelperOpen(false)}
        width={680}
        destroyOnHidden
      >
        <Space orientation="vertical" size={14} style={{display: 'flex'}}>
          <div>
            <Text strong>{t('dna.dataSources.page.urlHelper.databaseType', '选择数据库类型')}</Text>
            <div style={{marginTop: 8}}>
              <Radio.Group
                optionType="button"
                size="small"
                value={selectedPresetCode}
                onChange={e => {
                  const code = e.target.value as string;
                  setSelectedPresetCode(code);
                  const found = presets.find(item => item.code === code);
                  if (found?.defaultPort != null) setHelperPort(found.defaultPort);
                }}
                options={presets.map(item => ({label: item.name, value: item.code}))}
              />
            </div>
          </div>
          <Space wrap size={12} style={{width: '100%'}}>
            <div>
              <Text type="secondary">{t('dna.dataSources.page.urlHelper.host', '主机 Host')}</Text>
              <Input value={helperHost} onChange={e => setHelperHost(e.target.value)} style={{width: 200, marginTop: 4}} />
            </div>
            <div>
              <Text type="secondary">{t('dna.dataSources.page.urlHelper.port', '端口 Port')}</Text>
              <InputNumber min={1} max={65535} value={helperPort} onChange={setHelperPort} style={{width: 110, marginTop: 4, display: 'block'}} />
            </div>
            <div>
              <Text type="secondary">{t('dna.dataSources.page.urlHelper.database', '数据库名 / 服务名 / 路径')}</Text>
              <Input value={helperDb} onChange={e => setHelperDb(e.target.value)} style={{width: 220, marginTop: 4}} />
            </div>
          </Space>
          <div>
            <Text type="secondary">{t('dna.dataSources.page.urlHelper.params', '附加连接参数（如 sslmode=require&connectTimeout=10）')}</Text>
            <Input value={helperParams} onChange={e => setHelperParams(e.target.value)} style={{marginTop: 4}} placeholder="useSSL=false&serverTimezone=Asia/Shanghai" />
          </div>
          <Alert
            type="success"
            title={t('dna.dataSources.page.urlHelper.preview', '生成结果')}
            description={<Text code copyable>{generatedUrl}</Text>}
            action={
              <TableActions selectedKeys={[]} selectedRows={[]} buttons={[
                {
                  key: 'copyUrl',
                  sort: 0,
                  size: 'small',
                  type: 'primary',
                  icon: <CopyOutlined />,
                  text: t('dna.dataSources.page.urlHelper.copy', '复制 URL'),
                  onClick: () => void copyTextToClipboard(generatedUrl).then(ok => {
                    if (ok) message.success(t('dna.dataSources.page.success.copied', '已复制到剪贴板'));
                  }),
                },
              ]} />
            }
          />
        </Space>
      </Drawer>
    </div>
  );
};

export default App;
