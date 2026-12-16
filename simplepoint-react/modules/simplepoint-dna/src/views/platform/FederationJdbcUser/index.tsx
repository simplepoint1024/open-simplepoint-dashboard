import api from '@/api';
import {
  CloudDownloadOutlined,
  CopyOutlined,
  DeleteOutlined,
  KeyOutlined,
  PlusOutlined,
  ReloadOutlined,
} from '@simplepoint/shared/types/icon';
import DataTable from '@simplepoint/components/DataTable';
import SimpleTable from '@simplepoint/components/SimpleTable';
import TableActions from '@simplepoint/components/Table/Actions';
import type {TableButtonProps} from '@simplepoint/components/Table';
import UserSelect from '@simplepoint/components/UserSelect';
import {userPickerOption} from '@simplepoint/components/UserSelect/model';
import {request} from '@simplepoint/shared/api/client';
import {get, post} from '@simplepoint/shared/api/methods';
import {useQueryScope} from '@simplepoint/shared/hooks/useQueryScope';
import {useI18n} from '@simplepoint/shared/hooks/useI18n';
import {useSchema, type TableSchema} from '@simplepoint/shared/hooks/useSchema';
import {Alert, App as AntApp, Descriptions, Drawer, Input, InputNumber, Modal, Segmented, Space, Switch, Tabs, Tag, Typography} from 'antd';
import type {ColumnsType} from 'antd/es/table';
import {useCallback, useEffect, useMemo, useRef, useState} from 'react';
import DataSourceConfig from './config/dataSource';
import {copyTextToClipboard, formatDateTime, resolveErrorMessage} from '../shared';

const baseConfig = api['platform.dna-federation-jdbc-users'];
const endpoint = baseConfig.baseUrl;

type Grant = {
  id: string;
  userId: string;
  userDisplayName?: string;
  userEmail?: string;
  userPhoneNumber?: string;
  catalogName?: string;
  operationPermissions?: string[];
  enabled?: boolean;
};
type UserOption = {id: string; name?: string; email?: string; phoneNumber?: string};

type DriverInfo = {
  driverClassName: string;
  artifactName: string;
  version: string;
  socketEnabled: boolean;
  host: string;
  port: number;
  sslEnabled: boolean;
  downloadAvailable: boolean;
  jarSizeBytes: number;
  urlTemplate: string;
  tokenUrlTemplate: string;
};

type AccessTokenItem = {
  id: string;
  userId: string;
  userDisplayName?: string;
  tokenName: string;
  tokenPrefix: string;
  catalogCode?: string;
  readOnly?: boolean;
  enabled?: boolean;
  expiresAt?: string;
  lastUsedAt?: string;
  createdAt?: string;
};

type CreatedTokenResponse = AccessTokenItem & {
  plainToken: string;
};

const userLabel = (user: UserOption, unnamed: string) => userPickerOption(user, unnamed)?.label ?? unnamed;

const formatBytes = (bytes: number) => {
  if (!bytes || bytes <= 0) return '0 B';
  if (bytes >= 1024 * 1024) return `${(bytes / (1024 * 1024)).toFixed(2)} MB`;
  if (bytes >= 1024) return `${(bytes / 1024).toFixed(1)} KB`;
  return `${bytes} B`;
};

function FederationJdbcUserSession() {
  const {t, ensure, locale} = useI18n();
  const {message} = AntApp.useApp();
  const {data: tableSchema} = useSchema(endpoint);
  const [revision, setRevision] = useState(0);
  const [selectedUser, setSelectedUser] = useState<UserOption>();
  const [drawerOpen, setDrawerOpen] = useState(false);
  const [pickerOpen, setPickerOpen] = useState(false);
  const [pickedUser, setPickedUser] = useState<UserOption>();
  const [assignmentBusy, setAssignmentBusy] = useState(false);
  const assignmentBusyRef = useRef(false);

  // Driver guide & download drawer
  const [guideOpen, setGuideOpen] = useState(false);
  const [driverInfo, setDriverInfo] = useState<DriverInfo | null>(null);
  const [downloadingJar, setDownloadingJar] = useState(false);
  const [wizCatalog, setWizCatalog] = useState('default');
  const [wizAuthMode, setWizAuthMode] = useState<'token' | 'password'>('token');
  const [wizExecMode, setWizExecMode] = useState<'FEDERATION' | 'NATIVE'>('FEDERATION');
  const [wizFetchSize, setWizFetchSize] = useState<number | null>(500);
  const [wizAutoReconnect, setWizAutoReconnect] = useState(true);

  // Access Token Drawer
  const [tokensOpen, setTokensOpen] = useState(false);
  const [tokensLoading, setTokensLoading] = useState(false);
  const [tokens, setTokens] = useState<AccessTokenItem[]>([]);
  const [tokenCreateOpen, setTokenCreateOpen] = useState(false);
  const [tokenName, setTokenName] = useState('');
  const [tokenCatalog, setTokenCatalog] = useState('');
  const [tokenReadOnly, setTokenReadOnly] = useState(true);
  const [tokenExpireDays, setTokenExpireDays] = useState<number | null>(90);
  const [tokenCreating, setTokenCreating] = useState(false);
  const [createdToken, setCreatedToken] = useState<CreatedTokenResponse | null>(null);

  useEffect(() => { void ensure(baseConfig.i18nNamespaces); }, [ensure, locale]);

  const actions = tableSchema?.buttons ?? [];
  const canCreate = actions.some(action => action.key === 'add');
  const canEdit = actions.some(action => action.key === 'edit');
  const canDelete = actions.some(action => action.key === 'delete');

  const openConfiguration = useCallback((user: UserOption) => {
    setSelectedUser(user);
    setDrawerOpen(true);
  }, []);

  const openDriverGuide = useCallback(async () => {
    setGuideOpen(true);
    try {
      const info = await get<DriverInfo>(`${endpoint}/driver-info`);
      setDriverInfo(info);
    } catch (error) {
      message.error(resolveErrorMessage(error, t('dna.federation.jdbcUsers.page.error.driverInfo', '加载驱动信息失败')));
    }
  }, [message, t]);

  const downloadDriverJar = useCallback(async () => {
    setDownloadingJar(true);
    try {
      const blob = await request<Blob>(`${endpoint}/driver-download`, {
        method: 'GET',
        responseType: 'blob',
      });
      const url = URL.createObjectURL(blob);
      const anchor = document.createElement('a');
      anchor.href = url;
      anchor.download = driverInfo?.artifactName || 'simplepoint-dna-jdbc-driver-standalone.jar';
      document.body.appendChild(anchor);
      anchor.click();
      anchor.remove();
      window.setTimeout(() => URL.revokeObjectURL(url), 1000);
      message.success(t('dna.federation.jdbcUsers.page.success.downloadJar', '驱动包下载已开始'));
    } catch (error) {
      message.error(resolveErrorMessage(error, t('dna.federation.jdbcUsers.page.error.downloadJar', '驱动包下载失败')));
    } finally {
      setDownloadingJar(false);
    }
  }, [driverInfo?.artifactName, message, t]);

  const loadTokens = useCallback(async () => {
    setTokensLoading(true);
    try {
      const list = await get<AccessTokenItem[]>(`${endpoint}/tokens`);
      setTokens(Array.isArray(list) ? list : []);
    } catch (error) {
      message.error(resolveErrorMessage(error, t('dna.federation.jdbcUsers.page.error.loadTokens', '加载访问令牌失败')));
    } finally {
      setTokensLoading(false);
    }
  }, [message, t]);

  const openTokensDrawer = useCallback(() => {
    setTokensOpen(true);
    setCreatedToken(null);
    void loadTokens();
  }, [loadTokens]);

  const handleCreateToken = useCallback(async () => {
    if (!tokenName.trim()) {
      message.warning(t('dna.federation.jdbcUsers.page.token.nameRequired', '请输入令牌名称'));
      return;
    }
    setTokenCreating(true);
    try {
      const created = await post<CreatedTokenResponse>(`${endpoint}/tokens`, {
        tokenName: tokenName.trim(),
        catalogCode: tokenCatalog.trim() || undefined,
        readOnly: tokenReadOnly,
        expiresInDays: tokenExpireDays || undefined,
      });
      setCreatedToken(created);
      setTokenCreateOpen(false);
      setTokenName('');
      setTokenCatalog('');
      message.success(t('dna.federation.jdbcUsers.page.token.created', '访问令牌已签发，请立即妥善保存明文'));
      void loadTokens();
    } catch (error) {
      message.error(resolveErrorMessage(error, t('dna.federation.jdbcUsers.page.error.createToken', '创建访问令牌失败')));
    } finally {
      setTokenCreating(false);
    }
  }, [loadTokens, message, t, tokenCatalog, tokenExpireDays, tokenName, tokenReadOnly]);

  const handleRevokeToken = useCallback(async (id: string) => {
    try {
      await request(`${endpoint}/tokens/${encodeURIComponent(id)}`, {method: 'DELETE'});
      message.success(t('dna.federation.jdbcUsers.page.token.revoked', '令牌已吊销'));
      void loadTokens();
    } catch (error) {
      message.error(resolveErrorMessage(error, t('dna.federation.jdbcUsers.page.error.revokeToken', '吊销令牌失败')));
    }
  }, [loadTokens, message, t]);

  const schemaTransform = useCallback((schema: TableSchema) => {
    const next = structuredClone(schema ?? {});
    const visible = new Set(['userDisplayName', 'userEmail', 'userPhoneNumber',
      'catalogName', 'operationPermissions', 'enabled']);
    for (const [key, property] of Object.entries(next.properties ?? {})) {
      property['x-ui'] = {...property['x-ui'], 'x-list-visible': visible.has(key)};
    }
    return next;
  }, []);

  const permissionLabel = useCallback((operation: string) => {
    switch (operation) {
      case 'METADATA': return t('dna.federation.jdbcUsers.page.permission.METADATA', '元数据');
      case 'QUERY': return t('dna.federation.jdbcUsers.page.permission.QUERY', '查询');
      case 'EXPLAIN': return t('dna.federation.jdbcUsers.page.permission.EXPLAIN', '执行计划');
      case 'DDL': return t('dna.federation.jdbcUsers.page.permission.DDL', 'DDL');
      case 'DML': return t('dna.federation.jdbcUsers.page.permission.DML', 'DML');
      default: return operation;
    }
  }, [t]);

  const columns = useMemo(() => ({
    userDisplayName: {width: 180, render: (value?: string) => value || '—'},
    userEmail: {width: 200, render: (value?: string) => value || '—'},
    userPhoneNumber: {width: 150, render: (value?: string) => value || '—'},
    catalogName: {width: 200, render: (value?: string) => value || '—'},
    operationPermissions: {width: 250, render: (values?: string[]) =>
      <Space size={[4, 4]} wrap>{(values ?? []).map(value =>
        <Tag key={value} style={{marginInlineEnd: 0}}>{permissionLabel(value)}</Tag>)}</Space>},
    enabled: {width: 110, render: (value?: boolean) =>
      <Tag color={value === false ? 'default' : 'green'}>{value === false
        ? t('dna.federation.jdbcUsers.page.state.disabled', '已禁用')
        : t('dna.federation.jdbcUsers.page.state.enabled', '已启用')}</Tag>},
  }), [permissionLabel, t]);

  const customButtons = useMemo<TableButtonProps[]>(() => [
    {
      key: 'driverGuide',
      sort: 10,
      icon: <CloudDownloadOutlined />,
      text: t('dna.federation.jdbcUsers.page.button.driverGuide', '驱动下载与连接向导'),
    },
    {
      key: 'accessTokens',
      sort: 11,
      icon: <KeyOutlined />,
      text: t('dna.federation.jdbcUsers.page.button.tokens', '访问令牌 (Token)'),
    },
  ], [t]);

  const builtJdbcUrl = useMemo(() => {
    const host = driverInfo?.host || window.location.hostname || '127.0.0.1';
    const port = driverInfo?.port || 15432;
    const params: string[] = [`catalogCode=${wizCatalog.trim() || 'default'}`];
    if (wizAuthMode === 'token') params.push('token=sp_dna_YOUR_ACCESS_TOKEN');
    if (wizExecMode === 'NATIVE') params.push('executionMode=NATIVE');
    if (wizFetchSize && wizFetchSize > 0) params.push(`fetchSize=${wizFetchSize}`);
    if (wizAutoReconnect) params.push('autoReconnect=true');
    if (driverInfo?.sslEnabled) params.push('ssl=true');
    return `jdbc:simplepoint:dna://${host}:${port}?${params.join('&')}`;
  }, [driverInfo, wizAuthMode, wizAutoReconnect, wizCatalog, wizExecMode, wizFetchSize]);

  const tokenColumns: ColumnsType<AccessTokenItem> = [
    {title: t('dna.federation.jdbcUsers.page.token.name', '令牌名称'), dataIndex: 'tokenName', key: 'tokenName', width: 160},
    {title: t('dna.federation.jdbcUsers.page.token.prefix', '前缀'), dataIndex: 'tokenPrefix', key: 'tokenPrefix', width: 150, render: v => <Typography.Text code>{v}</Typography.Text>},
    {title: t('dna.federation.jdbcUsers.page.token.catalog', '限定目录'), dataIndex: 'catalogCode', key: 'catalogCode', width: 120, render: v => v || t('dna.federation.jdbcUsers.page.token.allCatalogs', '全部授权目录')},
    {
      title: t('dna.federation.jdbcUsers.page.token.readOnly', '权限'),
      dataIndex: 'readOnly',
      key: 'readOnly',
      width: 90,
      render: v => v === false
        ? <Tag color="volcano">{t('dna.federation.jdbcUsers.page.token.accessReadWrite', '读写')}</Tag>
        : <Tag color="green">{t('dna.federation.jdbcUsers.page.token.accessReadOnly', '只读')}</Tag>,
    },
    {title: t('dna.federation.jdbcUsers.page.token.expiresAt', '过期时间'), dataIndex: 'expiresAt', key: 'expiresAt', width: 155, render: v => v ? formatDateTime(v) : t('dna.federation.jdbcUsers.page.token.neverExpires', '永不过期')},
    {title: t('dna.federation.jdbcUsers.page.token.lastUsedAt', '最近使用'), dataIndex: 'lastUsedAt', key: 'lastUsedAt', width: 155, render: v => v ? formatDateTime(v) : t('dna.federation.jdbcUsers.page.token.unused', '未使用')},
    {
      title: t('dna.federation.jdbcUsers.page.token.actions', '操作'),
      key: 'actions',
      width: 90,
      render: (_v, row) => (
        <TableActions selectedKeys={[]} selectedRows={[]} buttons={[
          {
            key: 'revoke',
            sort: 0,
            size: 'small',
            danger: true,
            icon: <DeleteOutlined />,
            disabled: !canDelete && !canEdit,
            text: t('dna.federation.jdbcUsers.page.token.revoke', '吊销'),
            onClick: () => void handleRevokeToken(row.id),
          },
        ]} />
      ),
    },
  ];

  const springCodeSnippet = `spring.datasource.driver-class-name=org.simplepoint.plugin.dna.jdbc.driver.DnaJdbcDriver
spring.datasource.url=${builtJdbcUrl}${wizAuthMode === 'password' ? '\nspring.datasource.username=<YOUR_USERNAME>\nspring.datasource.password=<YOUR_PASSWORD>' : ''}`;

  return <>
    <SimpleTable<Grant> {...baseConfig} queryContext={String(revision)} virtual={false}
      schemaTransform={schemaTransform} columnOverrides={columns}
      customButtons={customButtons}
      isButtonDisabled={(button, _keys, rows) => button.key === 'edit' && !rows[0]?.userId}
      customButtonEvents={{
        add: () => {if (canCreate) {setPickedUser(undefined); setPickerOpen(true);}},
        edit: (_keys, rows) => {if (rows[0]) openConfiguration({id: rows[0].userId,
          name: rows[0].userDisplayName, email: rows[0].userEmail,
          phoneNumber: rows[0].userPhoneNumber});},
        driverGuide: () => {void openDriverGuide();},
        accessTokens: () => {openTokensDrawer();},
      }}/>

    <Modal title={t('dna.federation.jdbcUsers.page.button.addUser', '添加连接用户')}
      open={pickerOpen} destroyOnHidden okText={t('dna.federation.jdbcUsers.page.button.assignDataSources', '分配数据源')}
      okButtonProps={{disabled: !pickedUser || !canCreate}}
      onCancel={() => setPickerOpen(false)}
      onOk={() => {
        if (!pickedUser || !canCreate) return;
        setPickerOpen(false);
        openConfiguration(pickedUser);
      }}>
      <UserSelect directory="accounts" accountOptions={{endpoint: `${endpoint}/user-options`}} resolveAccounts={false} disabled={!canCreate}
        placeholder={t('dna.federation.jdbcUsers.page.search.userPlaceholder', '输入邮箱或手机号前缀（至少 3 位）')}
        value={pickedUser?.id} onChange={(value, option) => setPickedUser(value && option ? {id: value, name: option.label} : undefined)}/>
    </Modal>

    <Drawer rootClassName="sp-simple-table-drawer"
      title={selectedUser ? t('dna.federation.jdbcUsers.page.drawer.title',
        '分配数据源 - {user}', {user: userLabel(selectedUser, t('form.userPicker.unnamed', '未设置姓名或邮箱'))}) : undefined}
      open={drawerOpen} onClose={() => {
        if (!assignmentBusyRef.current) {setDrawerOpen(false); setSelectedUser(undefined);}
      }} closable={!assignmentBusy} maskClosable={!assignmentBusy} keyboard={!assignmentBusy}
      width={900} destroyOnHidden>
      <DataSourceConfig key={selectedUser?.id} userId={selectedUser?.id ?? null}
        canAuthorize={canCreate || canEdit} canEditPermissions={canEdit}
        canUnauthorize={canEdit || canDelete}
        onBusyChange={busy => {assignmentBusyRef.current = busy; setAssignmentBusy(busy);}}
        onChanged={() => setRevision(value => value + 1)}/>
    </Drawer>

    <Drawer
      title={t('dna.federation.jdbcUsers.page.guide.title', 'DNA JDBC 驱动下载与连接向导')}
      open={guideOpen}
      onClose={() => setGuideOpen(false)}
      width={780}
      destroyOnHidden
      extra={
        <TableActions selectedKeys={[]} selectedRows={[]} buttons={[
          {
            key: 'downloadDriver',
            sort: 0,
            type: 'primary',
            icon: <CloudDownloadOutlined />,
            loading: downloadingJar,
            disabled: driverInfo?.downloadAvailable === false,
            text: t('dna.federation.jdbcUsers.page.guide.downloadJar', '下载 Standalone JAR'),
            onClick: () => void downloadDriverJar(),
          },
        ]} />
      }
    >
      <Space orientation="vertical" size={16} style={{display: 'flex'}}>
        <Descriptions bordered size="small" column={2}>
          <Descriptions.Item label={t('dna.federation.jdbcUsers.page.guide.driverClass', '驱动类名')} span={2}>
            <Typography.Text code copyable>{driverInfo?.driverClassName || 'org.simplepoint.plugin.dna.jdbc.driver.DnaJdbcDriver'}</Typography.Text>
          </Descriptions.Item>
          <Descriptions.Item label={t('dna.federation.jdbcUsers.page.guide.endpoint', 'Socket 服务地址')}>
            {driverInfo ? `${driverInfo.host}:${driverInfo.port}` : '—'}
          </Descriptions.Item>
          <Descriptions.Item label={t('dna.federation.jdbcUsers.page.guide.status', '服务状态')}>
            <Space size={6}>
              <Tag color={driverInfo?.socketEnabled ? 'green' : 'red'}>
                {driverInfo?.socketEnabled
                  ? t('dna.federation.jdbcUsers.page.guide.statusEnabled', '已启用')
                  : t('dna.federation.jdbcUsers.page.guide.statusDisabled', '未启用')}
              </Tag>
              <Tag color={driverInfo?.sslEnabled ? 'blue' : 'default'}>
                {driverInfo?.sslEnabled ? 'TLS/SSL' : t('dna.federation.jdbcUsers.page.guide.plaintext', '明文')}
              </Tag>
            </Space>
          </Descriptions.Item>
          <Descriptions.Item label={t('dna.federation.jdbcUsers.page.guide.artifact', '驱动文件')}>
            {driverInfo?.artifactName || 'simplepoint-dna-jdbc-driver-standalone.jar'}
          </Descriptions.Item>
          <Descriptions.Item label={t('dna.federation.jdbcUsers.page.guide.size', '包体大小')}>
            {driverInfo?.downloadAvailable
              ? formatBytes(driverInfo.jarSizeBytes)
              : <Tag color="warning">{t('dna.federation.jdbcUsers.page.guide.notPackaged', '未打包')}</Tag>}
          </Descriptions.Item>
        </Descriptions>

        <Space orientation="vertical" size={10} style={{display: 'flex'}}>
          <Typography.Text strong>{t('dna.federation.jdbcUsers.page.guide.wizard', '交互式连接 URL 生成器')}</Typography.Text>
          <Space wrap size={12}>
            <Input
              addonBefore="catalogCode"
              value={wizCatalog}
              onChange={e => setWizCatalog(e.target.value)}
              style={{width: 240}}
            />
            <Segmented
              size="small"
              value={wizAuthMode}
              onChange={v => setWizAuthMode(v as 'token' | 'password')}
              options={[
                {label: t('dna.federation.jdbcUsers.page.guide.authToken', '个人访问令牌 (推荐)'), value: 'token'},
                {label: t('dna.federation.jdbcUsers.page.guide.authPassword', '账号密码'), value: 'password'},
              ]}
            />
            <Segmented
              size="small"
              value={wizExecMode}
              onChange={v => setWizExecMode(v as 'FEDERATION' | 'NATIVE')}
              options={[
                {label: t('dna.federation.jdbcUsers.page.guide.modeFederation', '联邦模式'), value: 'FEDERATION'},
                {label: t('dna.federation.jdbcUsers.page.guide.modeNative', '原生直通'), value: 'NATIVE'},
              ]}
            />
            <Space size={4}>
              <Typography.Text type="secondary">fetchSize:</Typography.Text>
              <InputNumber size="small" min={50} max={10000} value={wizFetchSize} onChange={setWizFetchSize} style={{width: 90}} />
            </Space>
            <Space size={4}>
              <Typography.Text type="secondary">autoReconnect:</Typography.Text>
              <Switch size="small" checked={wizAutoReconnect} onChange={setWizAutoReconnect} />
            </Space>
          </Space>
          <Alert
            type="success"
            title="JDBC URL"
            description={<Typography.Text code copyable>{builtJdbcUrl}</Typography.Text>}
            action={
              <TableActions selectedKeys={[]} selectedRows={[]} buttons={[
                {
                  key: 'copyBuiltUrl',
                  sort: 0,
                  size: 'small',
                  icon: <CopyOutlined />,
                  text: t('dna.federation.jdbcUsers.page.guide.copy', '复制'),
                  onClick: () => void copyTextToClipboard(builtJdbcUrl).then(ok => {
                    if (ok) message.success(t('dna.federation.jdbcUsers.page.success.copied', '已复制到剪贴板'));
                  }),
                },
              ]} />
            }
          />
        </Space>

        <Tabs
          size="small"
          items={[
            {
              key: 'ide',
              label: 'DataGrip / DBeaver',
              children: (
                <Space orientation="vertical" size={6} style={{display: 'flex'}}>
                  <Typography.Paragraph style={{marginBottom: 4}}>
                    {t('dna.federation.jdbcUsers.page.guide.step1', '1. 点击右上角「下载 Standalone JAR」（已内嵌全部依赖，无需额外安装第三方 JAR）。')}
                  </Typography.Paragraph>
                  <Typography.Paragraph style={{marginBottom: 4}}>
                    {t('dna.federation.jdbcUsers.page.guide.step2', '2. 在 DataGrip / DBeaver 中新建自定义驱动，添加下载的 JAR，驱动类填写 {driverClass}。', {
                      driverClass: driverInfo?.driverClassName || 'org.simplepoint.plugin.dna.jdbc.driver.DnaJdbcDriver',
                    })}
                  </Typography.Paragraph>
                  <Typography.Paragraph style={{marginBottom: 0}}>
                    {t('dna.federation.jdbcUsers.page.guide.step3', '3. URL 粘贴上方生成的连接串；若选择 Token 鉴权，用户名/密码可留空；若选择账号密码，请填写系统登录账号与密码。')}
                  </Typography.Paragraph>
                </Space>
              ),
            },
            {
              key: 'spring',
              label: 'Java / Spring Boot',
              children: (
                <pre style={{padding: 12, borderRadius: 6, border: '1px solid rgba(148,163,184,0.35)', fontFamily: 'monospace', whiteSpace: 'pre-wrap', margin: 0}}>
                  {springCodeSnippet}
                </pre>
              ),
            },
            {
              key: 'bi',
              label: 'FineBI / DataEase / BI',
              children: (
                <Typography.Paragraph style={{marginBottom: 0}}>
                  {t('dna.federation.jdbcUsers.page.guide.biNote', '将 {artifact} 放入 BI 工具的外部 JDBC 驱动目录，重启后选择自定义 JDBC 连接；建议开启只读访问令牌 (Token) 并配置 fetchSize=500 以启用流式分块拉取，避免大表查询内存溢出。', {
                    artifact: driverInfo?.artifactName || 'simplepoint-dna-jdbc-driver-standalone.jar',
                  })}
                </Typography.Paragraph>
              ),
            },
          ]}
        />
      </Space>
    </Drawer>

    <Drawer
      title={<span><KeyOutlined /> {t('dna.federation.jdbcUsers.page.token.drawerTitle', 'DNA JDBC 个人访问令牌 (PAT)')}</span>}
      open={tokensOpen}
      onClose={() => setTokensOpen(false)}
      width={880}
      destroyOnHidden
      extra={
        <TableActions selectedKeys={[]} selectedRows={[]} buttons={[
          {
            key: 'refreshTokens',
            sort: 0,
            size: 'small',
            icon: <ReloadOutlined />,
            loading: tokensLoading,
            text: t('action.refresh', '刷新'),
            onClick: () => void loadTokens(),
          },
          ...(canCreate || canEdit ? [{
            key: 'newToken',
            sort: 1,
            size: 'small' as const,
            type: 'primary' as const,
            icon: <PlusOutlined />,
            text: t('dna.federation.jdbcUsers.page.token.create', '签发新令牌'),
            onClick: () => setTokenCreateOpen(true),
          }] : []),
        ]} />
      }
    >
      <Space orientation="vertical" size={14} style={{display: 'flex'}}>
        {createdToken ? (
          <Alert
            type="warning"
            showIcon
            closable
            onClose={() => setCreatedToken(null)}
            title={t('dna.federation.jdbcUsers.page.token.onceWarning', '令牌明文仅显示一次，关闭后将无法再次查看，请立即复制保存！')}
            description={
              <Space orientation="vertical" size={6} style={{display: 'flex'}}>
                <Typography.Text code copyable>{createdToken.plainToken}</Typography.Text>
                <Typography.Text type="secondary">
                  {t('dna.federation.jdbcUsers.page.token.jdbcUrlExample', 'JDBC URL 示例')}: <Typography.Text code copyable>
                    {`jdbc:simplepoint:dna://${driverInfo?.host || window.location.hostname}:${driverInfo?.port || 15432}?catalogCode=${createdToken.catalogCode || '{catalogCode}'}&token=${createdToken.plainToken}`}
                  </Typography.Text>
                </Typography.Text>
              </Space>
            }
          />
        ) : null}
        <DataTable<AccessTokenItem>
          storageKey="dna.jdbc-users.access-tokens"
          rowKey="id"
          loading={tokensLoading}
          dataSource={tokens}
          columns={tokenColumns}
          query={{mode: 'local', scope: 'complete', fields: {
            tokenName: {type: 'string'},
            tokenPrefix: {type: 'string'},
            catalogCode: {type: 'string'},
            readOnly: {type: 'boolean'},
          }}}
          size="small"
          scroll={{x: 820}}
          pagination={{defaultPageSize: 50, showSizeChanger: true, pageSizeOptions: [50, 100]}}
        />
      </Space>
    </Drawer>

    <Modal
      title={t('dna.federation.jdbcUsers.page.token.createTitle', '签发 DNA JDBC 访问令牌')}
      open={tokenCreateOpen}
      confirmLoading={tokenCreating}
      onCancel={() => !tokenCreating && setTokenCreateOpen(false)}
      onOk={() => void handleCreateToken()}
      destroyOnHidden
    >
      <Space orientation="vertical" size={12} style={{display: 'flex'}}>
        <div>
          <Typography.Text strong>{t('dna.federation.jdbcUsers.page.token.name', '令牌名称')} *</Typography.Text>
          <Input value={tokenName} onChange={e => setTokenName(e.target.value)} placeholder="e.g. FineBI Analytics ReadOnly" style={{marginTop: 4}} />
        </div>
        <div>
          <Typography.Text strong>{t('dna.federation.jdbcUsers.page.token.catalogOptional', '限定数据源/目录编码（留空不限）')}</Typography.Text>
          <Input value={tokenCatalog} onChange={e => setTokenCatalog(e.target.value)} placeholder="e.g. erp_pg" style={{marginTop: 4}} />
        </div>
        <div style={{display: 'flex', justifyContent: 'space-between', alignItems: 'center'}}>
          <Typography.Text strong>{t('dna.federation.jdbcUsers.page.token.readOnlyLabel', '只读令牌（禁止一切 DML/DDL 写入）')}</Typography.Text>
          <Switch checked={tokenReadOnly} onChange={setTokenReadOnly} />
        </div>
        <div>
          <Typography.Text strong>{t('dna.federation.jdbcUsers.page.token.expireDays', '有效期（天，留空为永不过期）')}</Typography.Text>
          <InputNumber min={1} max={3650} value={tokenExpireDays} onChange={setTokenExpireDays} style={{width: '100%', marginTop: 4}} />
        </div>
      </Space>
    </Modal>
  </>;
}

export default function FederationJdbcUser() {
  const scope = useQueryScope();
  return <FederationJdbcUserSession key={JSON.stringify(scope)}/>;
}
