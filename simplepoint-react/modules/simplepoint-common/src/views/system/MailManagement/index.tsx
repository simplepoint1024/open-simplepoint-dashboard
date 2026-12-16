import DataTable, {type ColumnsType} from '@simplepoint/components/DataTable';
import StatusTag from '@simplepoint/components/StatusTag';
import TableActions from '@simplepoint/components/Table/Actions';
import {resolveApiErrorMessage} from '@simplepoint/shared/api/client';
import {get, post, useData} from '@simplepoint/shared/api/methods';
import {formatDateTime} from '@simplepoint/shared/format/temporal';
import {useI18n} from '@simplepoint/shared/hooks/useI18n';
import {useQueryScope} from '@simplepoint/shared/hooks/useQueryScope';
import {MailOutlined, PaperClipOutlined} from '@simplepoint/shared/types/icon';
import {DEFAULT_TABLE_PAGE_SIZE} from '@simplepoint/shared/types/pagination';
import {
  Alert,
  App,
  Card,
  Col,
  Descriptions,
  Drawer,
  Input,
  Row,
  Segmented,
  Space,
  Statistic,
  Tabs,
  Tag,
  Typography,
} from 'antd';
import {useCallback, useEffect, useMemo, useState} from 'react';
import api from '../../../api';
import ComposeModal from './ComposeModal';
import TemplatesTab from './TemplatesTab';
import {
  formatByteSize,
  mailScopeColor,
  mailStatusTone,
  type MailAccountOption,
  type MailMessagePageView,
  type MailMessageStatus,
  type MailMessageView,
  type MailScopeType,
  type MailSendSource,
  type MailStatisticsView,
  type MailTemplateView,
} from './model';

const messagesConfig = api['mail.messages'];
const templatesConfig = api['mail.templates'];
const accountsConfig = api['system.mail-accounts'];

function MailManagementView() {
  const {t, ensure, locale} = useI18n();
  const {message} = App.useApp();

  useEffect(() => {
    void ensure([...messagesConfig.i18nNamespaces]);
  }, [ensure, locale]);

  const [activeTab, setActiveTab] = useState<'messages' | 'templates'>('messages');
  const [sendSource, setSendSource] = useState<'ALL' | MailSendSource>('ALL');
  const [statusFilter, setStatusFilter] = useState<'ALL' | 'SENT' | 'FAILED' | 'PENDING'>('ALL');
  const [searchInput, setSearchInput] = useState('');
  const [keyword, setKeyword] = useState('');
  const [page, setPage] = useState(0);
  const [size, setSize] = useState(DEFAULT_TABLE_PAGE_SIZE);

  const [composeOpen, setComposeOpen] = useState(false);
  const [inspectRow, setInspectRow] = useState<MailMessageView | null>(null);
  const [resendingId, setResendingId] = useState<string | null>(null);

  const statsQuery = useData(
    [messagesConfig.baseUrl, 'stats'],
    ({signal}) => get<MailStatisticsView>(`${messagesConfig.baseUrl}/stats`, undefined, {signal}),
    {retry: false},
  );

  const accountOptionsQuery = useData(
    [accountsConfig.baseUrl, 'options'],
    ({signal}) => get<MailAccountOption[]>(`${accountsConfig.baseUrl}/options`, undefined, {signal}),
    {retry: false},
  );

  const templateOptionsQuery = useData(
    [templatesConfig.baseUrl, 'compose-options'],
    ({signal}) => get<MailTemplateView[]>(templatesConfig.baseUrl, undefined, {signal}),
    {retry: false},
  );

  const messagesQuery = useData(
    [messagesConfig.baseUrl, 'list', page, size, sendSource, statusFilter, keyword],
    ({signal}) =>
      get<MailMessagePageView>(
        messagesConfig.baseUrl,
        {
          page,
          size,
          ...(sendSource === 'ALL' ? {} : {sendSource}),
          ...(statusFilter === 'ALL' ? {} : {status: statusFilter}),
          ...(keyword ? {keyword} : {}),
        },
        {signal},
      ),
    {enabled: activeTab === 'messages', retry: false},
  );

  const detailQuery = useData(
    [messagesConfig.baseUrl, 'detail', inspectRow?.id ?? ''],
    ({signal}) =>
      get<MailMessageView>(
        `${messagesConfig.baseUrl}/${encodeURIComponent(inspectRow?.id ?? '')}`,
        undefined,
        {signal},
      ),
    {enabled: Boolean(inspectRow?.id), retry: false},
  );

  const detail = detailQuery.data ?? inspectRow;

  const statusLabel = useCallback(
    (status: MailMessageStatus) => {
      switch (status) {
        case 'PENDING':
          return t('mail.status.PENDING', '待发送');
        case 'SENDING':
          return t('mail.status.SENDING', '发送中');
        case 'SENT':
          return t('mail.status.SENT', '已发送');
        case 'FAILED':
          return t('mail.status.FAILED', '发送失败');
        default:
          return status;
      }
    },
    [t],
  );

  const sourceLabel = useCallback(
    (source: MailSendSource) =>
      source === 'SYSTEM'
        ? t('mail.source.SYSTEM', '系统发送')
        : t('mail.source.MANUAL', '手动发送'),
    [t],
  );

  const scopeLabel = useCallback(
    (scope: MailScopeType) => {
      switch (scope) {
        case 'SYSTEM':
          return t('mail.scope.SYSTEM', '系统级');
        case 'PLATFORM':
          return t('mail.scope.PLATFORM', '平台级');
        case 'TENANT':
          return t('mail.scope.TENANT', '租户级');
      }
    },
    [t],
  );

  const refreshMessagesAndStats = useCallback(() => {
    void messagesQuery.refetch();
    void statsQuery.refetch();
  }, [messagesQuery, statsQuery]);

  const handleResend = useCallback(
    async (row: MailMessageView) => {
      if (resendingId) return;
      setResendingId(row.id);
      try {
        const updated = await post<MailMessageView>(
          `${messagesConfig.baseUrl}/${encodeURIComponent(row.id)}/resend`,
          {},
        );
        message.success(t('mail.resend.success', '邮件已重新发送'));
        if (inspectRow?.id === row.id && updated) {
          setInspectRow(updated);
          void detailQuery.refetch();
        }
        refreshMessagesAndStats();
      } catch (reason) {
        message.error(resolveApiErrorMessage(reason, t('error.operationFailed', '操作失败，请重试')));
      } finally {
        setResendingId(null);
      }
    },
    [detailQuery, inspectRow?.id, message, refreshMessagesAndStats, resendingId, t],
  );

  const columns = useMemo<ColumnsType<MailMessageView>>(
    () => [
      {
        title: t('mail.field.subject', '邮件主题'),
        dataIndex: 'subject',
        key: 'subject',
        width: 240,
        ellipsis: true,
        render: (subject?: string | null) => subject || '—',
      },
      {
        title: t('mail.field.recipients', '收件人'),
        dataIndex: 'to',
        key: 'to',
        width: 220,
        ellipsis: true,
        render: (recipients: string[]) => {
          const text = Array.isArray(recipients) && recipients.length > 0 ? recipients.join(', ') : '—';
          return <Typography.Text ellipsis={{tooltip: text}}>{text}</Typography.Text>;
        },
      },
      {
        title: t('mail.accounts.code', '账号编码'),
        dataIndex: 'accountCode',
        key: 'accountCode',
        width: 145,
        render: (value?: string | null) => (value ? <Typography.Text code>{value}</Typography.Text> : '—'),
      },
      {
        title: t('mail.field.sendSource', '发送方式'),
        dataIndex: 'sendSource',
        key: 'sendSource',
        width: 115,
        render: (source: MailSendSource) => (
          <Tag color={source === 'SYSTEM' ? 'purple' : 'blue'}>{sourceLabel(source)}</Tag>
        ),
      },
      {
        title: t('mail.field.scope', '归属作用域'),
        dataIndex: 'scopeType',
        key: 'scopeType',
        width: 105,
        render: (scope: MailScopeType) => <Tag color={mailScopeColor(scope)}>{scopeLabel(scope)}</Tag>,
      },
      {
        title: t('mail.field.status', '发送状态'),
        dataIndex: 'status',
        key: 'status',
        width: 110,
        render: (status: MailMessageStatus) => (
          <StatusTag label={statusLabel(status)} tone={mailStatusTone(status)} />
        ),
      },
      {
        title: t('mail.field.operator', '操作人'),
        dataIndex: 'operatorName',
        key: 'operatorName',
        width: 130,
        ellipsis: true,
        render: (value?: string | null) => value || '—',
      },
      {
        title: t('mail.field.sentAt', '发送时间'),
        dataIndex: 'sentAt',
        key: 'sentAt',
        width: 175,
        render: (_value: string | null | undefined, row: MailMessageView) => {
          const timestamp = row.sentAt || row.createdAt;
          return timestamp ? formatDateTime(timestamp, locale) : '—';
        },
      },
      {
        title: t('table.actions', '操作'),
        key: 'actions',
        width: 210,
        fixed: 'right',
        render: (_value: unknown, row: MailMessageView) => (
          <TableActions<MailMessageView>
            appearance="row"
            selectedKeys={[row.id]}
            selectedRows={[row]}
            isButtonDisabled={button => button.key === 'resend' && resendingId === row.id}
            buttons={[
              {
                key: 'viewDetail',
                sort: 1,
                icon: 'EyeOutlined',
                text: t('mail.action.viewDetail', '查看详情'),
              },
              {
                key: 'resend',
                sort: 2,
                icon: 'ReloadOutlined',
                text: t('mail.action.resend', '重新发送'),
                loading: resendingId === row.id,
              },
            ]}
            onButtonEvents={{
              viewDetail: () => setInspectRow(row),
              resend: () => {
                void handleResend(row);
              },
            }}
          />
        ),
      },
    ],
    [handleResend, locale, resendingId, scopeLabel, sourceLabel, statusLabel, t],
  );

  const stats = statsQuery.data;

  return (
    <div style={{height: '100%', minHeight: 0, display: 'flex', flexDirection: 'column', gap: 12}}>
      <div>
        <Typography.Title level={4} style={{margin: 0}}>
          <Space size={8}>
            <MailOutlined />
            <span>{t('mail.management.title', '邮件管理')}</span>
          </Space>
        </Typography.Title>
        <Typography.Text type="secondary">
          {t(
            'mail.management.subtitle',
            '支持对外写信、模板渲染与内容实时预览、附件与抄送密送、系统/手动来源追踪及失败重发。',
          )}
        </Typography.Text>
      </div>

      {stats && !stats.mailConfigured ? (
        <Alert
          type="warning"
          showIcon
          title={t(
            'mail.stats.notConfiguredWarning',
            '系统尚未配置启用的 SMTP 发信账号，请联系系统管理员在“邮箱配置”中添加。',
          )}
        />
      ) : null}

      <Row gutter={[12, 12]}>
        <Col xs={12} sm={8} lg={4}>
          <Card size="small">
            <Statistic title={t('mail.stats.total', '总邮件数')} value={stats?.totalCount ?? 0} />
          </Card>
        </Col>
        <Col xs={12} sm={8} lg={4}>
          <Card size="small">
            <Statistic title={t('mail.stats.sent', '发送成功')} value={stats?.sentCount ?? 0} />
          </Card>
        </Col>
        <Col xs={12} sm={8} lg={4}>
          <Card size="small">
            <Statistic title={t('mail.stats.failed', '发送失败')} value={stats?.failedCount ?? 0} />
          </Card>
        </Col>
        <Col xs={12} sm={8} lg={4}>
          <Card size="small">
            <Statistic title={t('mail.stats.system', '系统自动发送')} value={stats?.systemCount ?? 0} />
          </Card>
        </Col>
        <Col xs={12} sm={8} lg={4}>
          <Card size="small">
            <Statistic title={t('mail.stats.manual', '手动发送')} value={stats?.manualCount ?? 0} />
          </Card>
        </Col>
        <Col xs={12} sm={8} lg={4}>
          <Card size="small">
            <Statistic
              title={t('mail.stats.defaultAccount', '当前默认发信账号')}
              value={stats?.defaultAccountCode || t('mail.stats.notConfigured', '未配置')}
            />
          </Card>
        </Col>
      </Row>

      <Tabs
        activeKey={activeTab}
        onChange={key => setActiveTab(key as 'messages' | 'templates')}
        style={{marginBottom: 0}}
        items={[
          {key: 'messages', label: t('mail.tab.messages', '发送记录')},
          {key: 'templates', label: t('mail.tab.templates', '邮件模板')},
        ]}
      />

      {activeTab === 'messages' ? (
        <div style={{flex: 1, minHeight: 0, display: 'flex', flexDirection: 'column', gap: 12}}>
          <Space wrap style={{justifyContent: 'space-between', width: '100%'}}>
            <Space wrap>
              <Segmented
                value={sendSource}
                onChange={value => {
                  setSendSource(value as 'ALL' | MailSendSource);
                  setPage(0);
                }}
                options={[
                  {value: 'ALL', label: t('mail.source.all', '全部来源')},
                  {value: 'SYSTEM', label: t('mail.source.SYSTEM', '系统发送')},
                  {value: 'MANUAL', label: t('mail.source.MANUAL', '手动发送')},
                ]}
              />
              <Segmented
                value={statusFilter}
                onChange={value => {
                  setStatusFilter(value as 'ALL' | 'SENT' | 'FAILED' | 'PENDING');
                  setPage(0);
                }}
                options={[
                  {value: 'ALL', label: t('mail.status.all', '全部状态')},
                  {value: 'SENT', label: t('mail.status.SENT', '已发送')},
                  {value: 'FAILED', label: t('mail.status.FAILED', '发送失败')},
                  {value: 'PENDING', label: t('mail.status.PENDING', '待发送')},
                ]}
              />
              <Input.Search
                allowClear
                value={searchInput}
                placeholder={t('mail.searchPlaceholder', '搜索主题、收件人、账号编码或业务标识')}
                style={{width: 280}}
                onChange={event => {
                  const next = event.target.value;
                  setSearchInput(next);
                  if (!next) {
                    setKeyword('');
                    setPage(0);
                  }
                }}
                onSearch={value => {
                  setKeyword(value.trim());
                  setPage(0);
                }}
              />
            </Space>
            <TableActions
              appearance="toolbar"
              selectedKeys={[]}
              selectedRows={[]}
              buttons={[
                {
                  key: 'compose',
                  sort: 1,
                  type: 'primary',
                  icon: 'SendOutlined',
                  text: t('mail.action.compose', '写邮件'),
                  onClick: () => setComposeOpen(true),
                },
                {
                  key: 'refresh',
                  sort: 2,
                  icon: 'ReloadOutlined',
                  text: t('common.refresh', '刷新'),
                  loading: messagesQuery.isFetching || statsQuery.isFetching,
                  onClick: refreshMessagesAndStats,
                },
              ]}
            />
          </Space>

          {messagesQuery.error ? (
            <Alert
              type="error"
              showIcon
              title={resolveApiErrorMessage(messagesQuery.error, t('table.loadFail', '加载失败'))}
            />
          ) : null}

          <div style={{flex: 1, minHeight: 0}}>
            <DataTable<MailMessageView>
              rowKey="id"
              fitContainer
              defaultOrder="provided"
              selectable={false}
              storageKey="mail.messages"
              columns={columns}
              dataSource={messagesQuery.data?.content ?? []}
              loading={messagesQuery.isFetching}
              pagination={{
                current: page + 1,
                pageSize: size,
                total: messagesQuery.data?.totalElements ?? 0,
                showSizeChanger: true,
                onChange: (nextPage, nextSize) => {
                  setPage(nextPage - 1);
                  setSize(nextSize);
                },
              }}
              scroll={{x: 1450}}
            />
          </div>
        </div>
      ) : (
        <div style={{flex: 1, minHeight: 0}}>
          <TemplatesTab
            active={activeTab === 'templates'}
            templatesBaseUrl={templatesConfig.baseUrl}
            accountOptions={accountOptionsQuery.data ?? []}
            onTemplatesChanged={() => {
              void templateOptionsQuery.refetch();
            }}
          />
        </div>
      )}

      <ComposeModal
        open={composeOpen}
        messagesBaseUrl={messagesConfig.baseUrl}
        accountOptions={accountOptionsQuery.data ?? []}
        templates={templateOptionsQuery.data ?? []}
        onClose={() => setComposeOpen(false)}
        onSent={refreshMessagesAndStats}
      />

      <Drawer
        open={Boolean(inspectRow)}
        title={t('mail.detail.title', '邮件发送详情')}
        size="large"
        destroyOnHidden
        onClose={() => setInspectRow(null)}
        extra={
          detail ? (
            <TableActions
              selectedKeys={[detail.id]}
              selectedRows={[detail]}
              buttons={[
                {
                  key: 'resend',
                  sort: 1,
                  type: 'primary',
                  icon: 'ReloadOutlined',
                  text: t('mail.action.resend', '重新发送'),
                  loading: resendingId === detail.id,
                  onClick: () => {
                    void handleResend(detail);
                  },
                },
              ]}
            />
          ) : null
        }
      >
        {detail ? (
          <Space orientation="vertical" size={16} style={{width: '100%'}}>
            {detail.errorMessage ? (
              <Alert
                type="error"
                showIcon
                title={t('mail.field.errorMessage', '失败原因')}
                description={detail.errorCode ? `[${detail.errorCode}] ${detail.errorMessage}` : detail.errorMessage}
              />
            ) : null}

            <Descriptions size="small" column={2} bordered>
              <Descriptions.Item label={t('mail.field.subject', '邮件主题')} span={2}>
                {detail.subject || '—'}
              </Descriptions.Item>
              <Descriptions.Item label={t('mail.field.status', '发送状态')}>
                <StatusTag label={statusLabel(detail.status)} tone={mailStatusTone(detail.status)} />
              </Descriptions.Item>
              <Descriptions.Item label={t('mail.field.sendSource', '发送方式')}>
                <Tag color={detail.sendSource === 'SYSTEM' ? 'purple' : 'blue'}>
                  {sourceLabel(detail.sendSource)}
                </Tag>
              </Descriptions.Item>
              <Descriptions.Item label={t('mail.field.scope', '归属作用域')}>
                <Tag color={mailScopeColor(detail.scopeType)}>{scopeLabel(detail.scopeType)}</Tag>
              </Descriptions.Item>
              <Descriptions.Item label={t('mail.accounts.code', '账号编码')}>
                {detail.accountCode || '—'}
              </Descriptions.Item>
              <Descriptions.Item label={t('mail.accounts.fromAddress', '发件人邮箱')} span={2}>
                {detail.fromName
                  ? `${detail.fromName} <${detail.fromAddress ?? ''}>`
                  : detail.fromAddress || '—'}
              </Descriptions.Item>
              <Descriptions.Item label={t('mail.field.recipients', '收件人')} span={2}>
                {detail.to.length > 0 ? detail.to.join(', ') : '—'}
              </Descriptions.Item>
              {detail.cc.length > 0 ? (
                <Descriptions.Item label={t('mail.field.cc', '抄送（CC）')} span={2}>
                  {detail.cc.join(', ')}
                </Descriptions.Item>
              ) : null}
              {detail.bcc.length > 0 ? (
                <Descriptions.Item label={t('mail.field.bcc', '密送（BCC）')} span={2}>
                  {detail.bcc.join(', ')}
                </Descriptions.Item>
              ) : null}
              {detail.replyTo ? (
                <Descriptions.Item label={t('mail.field.replyTo', '回复地址（Reply-To）')} span={2}>
                  {detail.replyTo}
                </Descriptions.Item>
              ) : null}
              <Descriptions.Item label={t('mail.field.operator', '操作人')}>
                {detail.operatorName || '—'}
              </Descriptions.Item>
              <Descriptions.Item label={t('mail.field.triggerKey', '业务触发标识')}>
                {detail.triggerKey || '—'}
              </Descriptions.Item>
              <Descriptions.Item label={t('mail.field.sentAt', '发送时间')}>
                {detail.sentAt ? formatDateTime(detail.sentAt, locale) : '—'}
              </Descriptions.Item>
              <Descriptions.Item label={t('mail.field.createdAt', '创建时间')}>
                {detail.createdAt ? formatDateTime(detail.createdAt, locale) : '—'}
              </Descriptions.Item>
            </Descriptions>

            {detail.attachments.length > 0 ? (
              <Card size="small" title={t('mail.field.attachments', '邮件附件')}>
                <Space wrap size={[6, 6]}>
                  {detail.attachments.map(item => (
                    <Tag key={item.storageObjectId} icon={<PaperClipOutlined />}>
                      {`${item.fileName} (${formatByteSize(item.sizeBytes)})`}
                    </Tag>
                  ))}
                </Space>
              </Card>
            ) : null}

            {detail.htmlBody ? (
              <div>
                <Typography.Text strong style={{display: 'block', marginBottom: 6}}>
                  {t('mail.detail.htmlPreview', 'HTML 正文预览')}
                </Typography.Text>
                <iframe
                  sandbox=""
                  title={t('mail.detail.htmlPreview', 'HTML 正文预览')}
                  srcDoc={detail.htmlBody}
                  style={{
                    width: '100%',
                    height: 320,
                    border: '1px solid #d9d9d9',
                    borderRadius: 6,
                    background: '#ffffff',
                  }}
                />
              </div>
            ) : null}

            {detail.textBody ? (
              <div>
                <Typography.Text strong style={{display: 'block', marginBottom: 6}}>
                  {t('mail.detail.textPreview', '纯文本正文')}
                </Typography.Text>
                <Typography.Paragraph
                  style={{
                    whiteSpace: 'pre-wrap',
                    marginBottom: 0,
                    padding: 12,
                    borderRadius: 6,
                    border: '1px solid #f0f0f0',
                  }}
                >
                  {detail.textBody}
                </Typography.Paragraph>
              </div>
            ) : null}
          </Space>
        ) : null}
      </Drawer>
    </div>
  );
}

export default function MailManagementPage() {
  return <MailManagementView key={JSON.stringify(useQueryScope())} />;
}
