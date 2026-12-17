import api from '@/api';
import {CodeOutlined, CopyOutlined, EyeOutlined} from '@simplepoint/shared/types/icon';
import SimpleTable from '@simplepoint/components/SimpleTable';
import TableActions from '@simplepoint/components/Table/Actions';
import type {TableButtonProps} from '@simplepoint/components/Table';
import {useI18n} from '@simplepoint/shared/hooks/useI18n';
import {useQueryScope} from '@simplepoint/shared/hooks/useQueryScope';
import {usePageSelected} from '@simplepoint/shared/page/hooks';
import {Alert, App as AntApp, Descriptions, Drawer, Space, Tag, Typography} from 'antd';
import {useCallback, useEffect, useMemo, useState} from 'react';
import {useNavigate} from 'react-router';
import {copyTextToClipboard, formatDateTime, SQL_CONSOLE_ROUTE, stashSqlConsoleHandoff} from '../shared';

const baseConfig = api['platform.dna-federation-query-audits'];

type QueryAuditRow = {
  id?: string;
  catalogCode?: string;
  policyCode?: string;
  status?: string;
  queryText?: string;
  pushdownSummary?: string;
  errorMessage?: string;
  resultRows?: number;
  executionTimeMs?: number;
  executedBy?: string;
  executedAt?: string;
};

const statusColorMap: Record<string, string> = {
  SUCCESS: 'green',
  FAILED: 'red',
  REJECTED: 'gold',
};

const App = () => {
  const {t, ensure, locale} = useI18n();
  const {message} = AntApp.useApp();
  const navigate = useNavigate();
  const selected = usePageSelected();
  const [selectedAudit, setSelectedAudit] = useState<QueryAuditRow | null>(null);

  useEffect(() => {
    void ensure(baseConfig.i18nNamespaces);
  }, [ensure, locale]);

  const replayInConsole = useCallback((row?: QueryAuditRow | null) => {
    if (!row?.queryText) return;
    stashSqlConsoleHandoff({
      catalogCode: row.catalogCode,
      sql: row.queryText,
      title: `audit_${row.catalogCode || 'sql'}.sql`,
    });
    void navigate(SQL_CONSOLE_ROUTE);
  }, [navigate]);

  const columnOverrides = useMemo(() => ({
    status: {
      width: 120,
      render: (value: string) => <Tag color={statusColorMap[value] || 'default'}>{value || '-'}</Tag>,
    },
    executedAt: {
      width: 180,
      render: (value?: string) => formatDateTime(value),
    },
    queryText: {
      width: 320,
      ellipsis: true,
    },
    pushdownSummary: {
      width: 260,
      ellipsis: true,
    },
    errorMessage: {
      width: 240,
      ellipsis: true,
    },
  }), []);

  const customButtons = useMemo<TableButtonProps[]>(() => [
    {
      key: 'inspectAudit',
      sort: 10,
      argumentMinSize: 1,
      argumentMaxSize: 1,
      icon: <EyeOutlined />,
      text: t('dna.federation.queryAudits.page.button.inspect', '查看详情'),
    },
    {
      key: 'replayInConsole',
      sort: 11,
      argumentMinSize: 1,
      argumentMaxSize: 1,
      icon: <CodeOutlined />,
      text: t('dna.federation.queryAudits.page.button.replay', '在 SQL 控制台复现'),
    },
  ], [t]);

  const customButtonEvents = useMemo(() => ({
    inspectAudit: (_keys: React.Key[], rows: QueryAuditRow[]) => {
      if (rows[0]) setSelectedAudit(rows[0]);
    },
    replayInConsole: (_keys: React.Key[], rows: QueryAuditRow[]) => {
      replayInConsole(rows[0]);
    },
  }), [replayInConsole]);

  return (
    <>
      <SimpleTable<QueryAuditRow>
        {...baseConfig}
        columnOverrides={columnOverrides}
        customButtons={customButtons}
        customButtonEvents={customButtonEvents}
        onRowDoubleClick={record => setSelectedAudit(record)}
      />
      <Drawer
        title={t('dna.federation.queryAudits.page.drawer.title', 'SQL 执行审计详情')}
        open={Boolean(selectedAudit) && selected}
        onClose={() => setSelectedAudit(null)}
        width={680}
        destroyOnHidden
        extra={selectedAudit ? (
          <TableActions selectedKeys={[]} selectedRows={[]} buttons={[
            {
              key: 'copySql',
              sort: 0,
              size: 'small',
              icon: <CopyOutlined />,
              text: t('dna.federation.queryAudits.page.button.copySql', '复制 SQL'),
              onClick: () => void copyTextToClipboard(selectedAudit.queryText || '').then(ok => {
                if (ok) message.success(t('dna.federation.queryAudits.page.success.copied', '已复制到剪贴板'));
              }),
            },
            {
              key: 'replay',
              sort: 1,
              size: 'small',
              type: 'primary',
              icon: <CodeOutlined />,
              text: t('dna.federation.queryAudits.page.button.replay', '在 SQL 控制台复现'),
              onClick: () => {
                replayInConsole(selectedAudit);
                setSelectedAudit(null);
              },
            },
          ]} />
        ) : undefined}
      >
        {selectedAudit ? (
          <Space orientation="vertical" size={14} style={{display: 'flex'}}>
            <Descriptions bordered size="small" column={2}>
              <Descriptions.Item label={t('dna.federation.queryAudits.title.status', '状态')}>
                <Tag color={statusColorMap[selectedAudit.status || ''] || 'default'}>{selectedAudit.status || '-'}</Tag>
              </Descriptions.Item>
              <Descriptions.Item label={t('dna.federation.queryAudits.title.catalogCode', '数据源')}>
                {selectedAudit.catalogCode || '—'}
              </Descriptions.Item>
              <Descriptions.Item label={t('dna.federation.queryAudits.title.policyCode', '策略')}>
                {selectedAudit.policyCode || '—'}
              </Descriptions.Item>
              <Descriptions.Item label={t('dna.federation.queryAudits.title.executionTimeMs', '耗时(ms)')}>
                {selectedAudit.executionTimeMs ?? '—'}
              </Descriptions.Item>
              <Descriptions.Item label={t('dna.federation.queryAudits.title.resultRows', '返回行数')}>
                {selectedAudit.resultRows ?? '—'}
              </Descriptions.Item>
              <Descriptions.Item label={t('dna.federation.queryAudits.title.executedAt', '执行时间')}>
                {formatDateTime(selectedAudit.executedAt)}
              </Descriptions.Item>
            </Descriptions>
            {selectedAudit.errorMessage ? (
              <Alert
                type="error"
                showIcon
                title={t('dna.federation.queryAudits.title.errorMessage', '错误信息')}
                description={<pre style={{whiteSpace: 'pre-wrap', margin: 0, fontFamily: 'monospace'}}>{selectedAudit.errorMessage}</pre>}
              />
            ) : null}
            <div>
              <Typography.Text strong>{t('dna.federation.queryAudits.title.queryText', '完整 SQL')}</Typography.Text>
              <pre style={{marginTop: 6, padding: 12, borderRadius: 6, border: '1px solid rgba(148,163,184,0.35)', whiteSpace: 'pre-wrap', fontFamily: 'monospace'}}>
                {selectedAudit.queryText || '—'}
              </pre>
            </div>
            {selectedAudit.pushdownSummary ? (
              <div>
                <Typography.Text strong>{t('dna.federation.queryAudits.title.pushdownSummary', '下推摘要')}</Typography.Text>
                <pre style={{marginTop: 6, padding: 12, borderRadius: 6, border: '1px solid rgba(148,163,184,0.35)', whiteSpace: 'pre-wrap', fontFamily: 'monospace'}}>
                  {selectedAudit.pushdownSummary}
                </pre>
              </div>
            ) : null}
          </Space>
        ) : null}
      </Drawer>
    </>
  );
};

export default function ScopedQueryAudit() {
  const scope = useQueryScope();
  return <App key={JSON.stringify(scope)} />;
}
