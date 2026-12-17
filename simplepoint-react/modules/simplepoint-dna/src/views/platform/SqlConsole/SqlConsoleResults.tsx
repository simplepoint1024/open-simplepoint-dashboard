import {CopyOutlined, DeleteOutlined, DownloadOutlined, EyeOutlined, PieChartOutlined, SaveOutlined} from '@simplepoint/shared/types/icon';
import {useI18n} from '@simplepoint/shared/hooks/useI18n';
import {usePageSelected} from '@simplepoint/shared/page/hooks';
import DataTable from '@simplepoint/components/DataTable';
import TableActions from '@simplepoint/components/Table/Actions';
import {Alert, App as AntApp, Descriptions, Drawer, Dropdown, Empty, Space, Tabs, Tag, Typography} from 'antd';
import type {MenuProps} from 'antd';
import type {ColumnsType} from 'antd/es/table';
import {useMemo, useState} from 'react';
import {copyTextToClipboard} from '../shared';
import {formatRowAsMarkdown, formatRowAsSqlInsert, tryFormatJsonCell} from './sqlConsoleParameters';
import {sqlQueryFields} from './sqlQueryFields';
import {SqlResultChart} from './SqlResultChart';
import type {
  ExportFormat,
  PinnedResultSnapshot,
  ResultRow,
  ResultTabKey,
  SqlExecuteResult,
  SqlExplainResult,
  SqlQueryResult,
  SqlUpdateResult,
  StatementExecutionRecord,
  StatementExecutionStatus,
} from './types';

const {Paragraph} = Typography;

const formatPushedSqls = (pushedSqls: string[]) => pushedSqls
  .map((sql, index) => `-- Pushdown SQL ${index + 1}\n${sql}`)
  .join('\n\n');

const formatPushedSql = (sql: string, type: string) => `-- ${type} Pushdown SQL\n${sql}`;

const renderTextCellValue = (value: string) => (
  <span className="dna-sql-console-result-cell" title={value}>
    {value}
  </span>
);

const renderCellValue = (value: unknown) => {
  if (value === null || value === undefined) {
    return <Tag>NULL</Tag>;
  }
  if (typeof value === 'boolean') {
    return <Tag color={value ? 'success' : 'default'}>{value ? 'true' : 'false'}</Tag>;
  }
  if (typeof value === 'object') {
    try {
      return renderTextCellValue(JSON.stringify(value));
    } catch {
      return renderTextCellValue(String(value));
    }
  }
  return renderTextCellValue(String(value));
};

type InspectedCell = {
  columnName: string;
  columnType?: string | null;
  value: unknown;
  rowIndex: number;
  rowValues: unknown[];
  columns: {name: string; typeName?: string | null}[];
};

type SqlConsoleResultsProps = {
  activeTabKey: ResultTabKey;
  busy: boolean;
  executeMessage: string | null;
  executeType: SqlExecuteResult['type'] | null;
  explainResult: SqlExplainResult | null;
  gridHeight: number;
  onExportLocal: (format: 'CSV' | 'JSON' | 'SQL') => void;
  onExportServer: (format: ExportFormat) => void;
  onPinResult: () => void;
  onRemovePinned: (id: string) => void;
  onSelectStatement: (record: StatementExecutionRecord) => void;
  onTabChange: (key: ResultTabKey) => void;
  pinnedSnapshots: PinnedResultSnapshot[];
  queryResult: SqlQueryResult | null;
  resultRevision: number;
  selectedStatementKey: number | null;
  statementExecutions: StatementExecutionRecord[];
  updateResult: SqlUpdateResult | null;
};

export const SqlConsoleResults = ({
  activeTabKey,
  busy,
  executeMessage,
  executeType,
  explainResult,
  gridHeight,
  onExportLocal,
  onExportServer,
  onPinResult,
  onRemovePinned,
  onSelectStatement,
  onTabChange,
  pinnedSnapshots,
  queryResult,
  resultRevision,
  selectedStatementKey,
  statementExecutions,
  updateResult,
}: SqlConsoleResultsProps) => {
  const {t} = useI18n();
  const {message} = AntApp.useApp();
  const pageSelected = usePageSelected();
  const analysisResult = queryResult ?? explainResult;
  const [inspectedCell, setInspectedCell] = useState<InspectedCell | null>(null);
  const [activePinnedId, setActivePinnedId] = useState<string | null>(null);

  const activePinned = useMemo(
    () => pinnedSnapshots.find(item => item.id === activePinnedId) ?? pinnedSnapshots[0] ?? null,
    [activePinnedId, pinnedSnapshots],
  );

  const buildResultColumns = (
    columns: SqlQueryResult['columns'],
    allowInspect: boolean,
  ): ColumnsType<ResultRow> => columns.map((column, index) => {
    const title = column.typeName ? `${column.name} (${column.typeName})` : column.name;
    return {
      title: (
        <span className="dna-sql-console-result-header" title={title}>
          {title}
        </span>
      ),
      width: 180,
      dataIndex: ['values', index],
      key: `${column.name}-${index}`,
      render: (value: unknown, record: ResultRow) => (
        <span
          className={allowInspect ? 'dna-sql-cell-clickable' : undefined}
          onClick={allowInspect ? () => setInspectedCell({
            columnName: column.name || `column_${index + 1}`,
            columnType: column.typeName,
            value,
            rowIndex: record.key,
            rowValues: record.values,
            columns,
          }) : undefined}
        >
          {renderCellValue(value)}
        </span>
      ),
    };
  });

  const resultColumns = useMemo<ColumnsType<ResultRow>>(
    () => buildResultColumns(queryResult?.columns ?? [], true),
    [queryResult],
  );

  const resultData = useMemo<ResultRow[]>(() => (queryResult?.rows ?? []).map((row, index) => ({
    key: index,
    values: row ?? [],
  })), [queryResult]);

  const pinnedColumns = useMemo<ColumnsType<ResultRow>>(
    () => buildResultColumns(activePinned?.result.columns ?? [], true),
    [activePinned],
  );

  const pinnedData = useMemo<ResultRow[]>(() => (activePinned?.result.rows ?? []).map((row, index) => ({
    key: index,
    values: row ?? [],
  })), [activePinned]);

  const statementExecutionColumns = useMemo<ColumnsType<StatementExecutionRecord>>(() => [
    {title: '#', dataIndex: 'sequence', key: 'sequence', width: 56},
    {
      title: t('dna.federation.sqlConsole.page.batch.status', '状态'),
      dataIndex: 'status',
      key: 'status',
      width: 100,
      render: (status: StatementExecutionStatus) => {
        const label = status === 'PENDING'
          ? t('dna.federation.sqlConsole.page.batch.pending', '等待')
          : status === 'RUNNING'
            ? t('dna.federation.sqlConsole.page.batch.running', '执行中')
            : status === 'SUCCESS'
              ? t('dna.federation.sqlConsole.page.batch.success', '成功')
              : status === 'FAILED'
                ? t('dna.federation.sqlConsole.page.batch.failed', '失败')
                : t('dna.federation.sqlConsole.page.batch.skipped', '已跳过');
        const color = status === 'SUCCESS' ? 'success'
          : status === 'FAILED' ? 'error'
            : status === 'RUNNING' ? 'processing'
              : 'default';
        return <Tag color={color}>{label}</Tag>;
      },
    },
    {
      title: t('dna.federation.sqlConsole.page.field.executionType', '执行类型'),
      dataIndex: 'type',
      key: 'type',
      width: 90,
      render: (value?: string) => value || '-',
    },
    {
      title: 'SQL',
      dataIndex: 'sql',
      key: 'sql',
      width: 360,
      render: (value: string) => renderTextCellValue(value.replace(/\s+/g, ' ')),
    },
    {
      title: t('dna.federation.sqlConsole.page.batch.summary', '结果摘要'),
      dataIndex: 'summary',
      key: 'summary',
      width: 240,
      render: (value?: string) => renderTextCellValue(value || '-'),
    },
    {
      title: t('dna.federation.sqlConsole.page.field.executionTimeMs', '执行耗时(ms)'),
      dataIndex: 'durationMs',
      key: 'durationMs',
      width: 120,
      render: (value?: number) => value ?? '-',
    },
  ], [t]);

  const scrollPane = (children: React.ReactNode) => (
    <div className="dna-sql-console-scroll-pane">{children}</div>
  );

  const exportMenuItems: MenuProps['items'] = [
    {
      type: 'group',
      label: t('dna.federation.sqlConsole.page.export.groupLocal', '导出当前结果快照'),
      children: [
        {key: 'local:CSV', label: 'CSV (.csv)'},
        {key: 'local:JSON', label: 'JSON (.json)'},
        {key: 'local:SQL', label: 'SQL INSERT (.sql)'},
      ],
    },
    {type: 'divider'},
    {
      type: 'group',
      label: t('dna.federation.sqlConsole.page.export.groupServer', '服务端完整导出'),
      children: [
        {key: 'server:XLSX', label: 'Excel (.xlsx)'},
        {key: 'server:CSV', label: 'CSV (.csv)'},
        {key: 'server:JSON', label: 'JSON (.json)'},
        {key: 'server:SQL', label: 'SQL INSERT (.sql)'},
      ],
    },
  ];

  const handleExportMenuClick: MenuProps['onClick'] = ({key}) => {
    const [scope, format] = key.split(':');
    if (scope === 'local') {
      onExportLocal(format as 'CSV' | 'JSON' | 'SQL');
    } else if (scope === 'server') {
      onExportServer(format as ExportFormat);
    }
  };

  const copyValue = async (text: string) => {
    const ok = await copyTextToClipboard(text);
    if (ok) message.success(t('dna.federation.sqlConsole.page.success.copied', '已复制到剪贴板'));
  };

  const inspectedFormatted = inspectedCell ? tryFormatJsonCell(inspectedCell.value) : null;

  const resultTab = {
    key: 'result',
    label: queryResult
      ? `${t('dna.federation.sqlConsole.page.tab.result', '执行结果')} (${queryResult.returnedRows})`
      : t('dna.federation.sqlConsole.page.tab.result', '执行结果'),
    children: scrollPane(
      <Space className="dna-sql-console-result-content" orientation="vertical" size={8} style={{display: 'flex'}}>
        {statementExecutions.length > 1 ? (
          <DataTable<StatementExecutionRecord>
            storageKey="dna.sql-console.batch-results"
            settings={false}
            query={{mode: 'local', scope: 'complete', fields: {
              sequence: {type: 'number'},
              status: {type: 'string', enum: ['PENDING', 'RUNNING', 'SUCCESS', 'FAILED', 'SKIPPED']},
              type: {type: 'string'},
              sql: {type: 'string'},
              summary: {type: 'string'},
              durationMs: {type: 'number'},
            }}}
            className="dna-sql-console-statement-table"
            size="small"
            rowKey="key"
            scroll={{x: 960, y: 150}}
            pagination={false}
            columns={statementExecutionColumns}
            dataSource={statementExecutions}
            rowClassName={record => record.key === selectedStatementKey ? 'dna-sql-console-statement-selected' : ''}
            onRow={record => ({onClick: () => onSelectStatement(record)})}
          />
        ) : null}
        {queryResult ? (<>
          {queryResult.truncated ? (
            <Alert
              type="warning"
              showIcon
              title={t('dna.federation.sqlConsole.page.alert.resultTruncated.title', '结果已按策略上限截断')}
              description={t(
                'dna.federation.sqlConsole.page.alert.resultTruncated.description',
                `当前仅返回前 ${queryResult.returnedRows} 行，请调整查询条件或放宽查询策略后再试。`,
              ).replace('{rows}', String(queryResult.returnedRows))}
            />
          ) : null}
          <DataTable<ResultRow>
            storageKey="dna.sql-console.result"
            query={{mode: 'local', scope: 'result', fields: sqlQueryFields(queryResult.columns)}}
            toolbarExtra={
              <Typography.Text type="secondary" style={{fontSize: 12}}>
                <EyeOutlined /> {t('dna.federation.sqlConsole.page.result.cellInspectHint', '点击任意单元格可查看详情 / 格式化 JSON / 复制为 SQL INSERT')}
              </Typography.Text>
            }
            includeToolbarInScroll
            key={resultRevision}
            className="dna-sql-console-result-table"
            size="small"
            rowKey="key"
            scroll={{x: 'max-content', y: Math.max(80, gridHeight
              - (statementExecutions.length > 1 ? 210 : 0)
              - (queryResult.truncated ? 100 : 0))}}
            pagination={{defaultPageSize: 50, showSizeChanger: true, size: 'small', pageSizeOptions: [50, 100, 200, 500]}}
            columns={resultColumns}
            dataSource={resultData}
          />
        </>) : updateResult ? (
          <Space orientation="vertical" size={16} style={{display: 'flex'}}>
            <Descriptions bordered size="small" column={2}>
              <Descriptions.Item label={t('dna.federation.sqlConsole.page.field.executionType', '执行类型')}>
                <Tag color={executeType === 'DDL' ? 'purple' : 'processing'}>{executeType}</Tag>
              </Descriptions.Item>
              <Descriptions.Item label={t('dna.federation.sqlConsole.page.field.catalog', '数据目录')}>{updateResult.catalogCode}</Descriptions.Item>
              <Descriptions.Item label={t('dna.federation.sqlConsole.page.field.dataSource', '执行数据源')}>{updateResult.dataSourceCode}</Descriptions.Item>
              <Descriptions.Item label={t('dna.federation.sqlConsole.page.field.affectedRows', '影响行数')}>{updateResult.affectedRows}</Descriptions.Item>
              <Descriptions.Item label={t('dna.federation.sqlConsole.page.field.executionTimeMs', '执行耗时(ms)')} span={2}>
                {updateResult.executionTimeMs}
              </Descriptions.Item>
            </Descriptions>
            {updateResult.pushedSql ? (
              <Paragraph style={{whiteSpace: 'pre-wrap', marginBottom: 0}}>
                {formatPushedSql(updateResult.pushedSql, executeType || 'SQL')}
              </Paragraph>
            ) : null}
          </Space>
        ) : executeType === 'FLUSH_CACHE' ? (
          <Alert
            type="success"
            showIcon
            title={t('dna.federation.sqlConsole.page.success.flushCache', '缓存已刷新')}
            description={executeMessage || '-'}
          />
        ) : (
          <Empty description={t('dna.federation.sqlConsole.page.empty.resultPending', '执行 SQL 后展示结果集')} />
        )}
      </Space>,
    ),
  };

  const tabs = [
    resultTab,
    {
      key: 'chart',
      label: <span><PieChartOutlined /> {t('dna.federation.sqlConsole.page.tab.chart', '可视化')}</span>,
      children: scrollPane(<SqlResultChart queryResult={queryResult} />),
    },
    ...(pinnedSnapshots.length > 0 ? [{
      key: 'pinned',
      label: `${t('dna.federation.sqlConsole.page.tab.pinned', '固定快照')} (${pinnedSnapshots.length})`,
      children: scrollPane(
        <Space orientation="vertical" size={8} style={{display: 'flex'}}>
          <Space wrap size={6}>
            {pinnedSnapshots.map(item => (
              <Tag
                key={item.id}
                color={activePinned?.id === item.id ? 'processing' : 'default'}
                closable
                style={{cursor: 'pointer'}}
                onClick={() => setActivePinnedId(item.id)}
                onClose={event => {
                  event.preventDefault();
                  onRemovePinned(item.id);
                }}
              >
                {item.title} ({item.result.returnedRows})
              </Tag>
            ))}
          </Space>
          {activePinned ? (
            <>
              <Typography.Text type="secondary" code ellipsis>{activePinned.sqlPreview}</Typography.Text>
              <DataTable<ResultRow>
                storageKey="dna.sql-console.pinned"
                query={{mode: 'local', scope: 'result', fields: sqlQueryFields(activePinned.result.columns)}}
                key={activePinned.id}
                className="dna-sql-console-result-table"
                size="small"
                rowKey="key"
                scroll={{x: 'max-content', y: Math.max(80, gridHeight - 80)}}
                pagination={{defaultPageSize: 50, showSizeChanger: true, size: 'small', pageSizeOptions: [50, 100, 200, 500]}}
                columns={pinnedColumns}
                dataSource={pinnedData}
              />
            </>
          ) : null}
        </Space>,
      ),
    }] : []),
    {
      key: 'analysis',
      label: t('dna.federation.sqlConsole.page.tab.analysis', '执行分析'),
      children: scrollPane(analysisResult ? (
        <Space orientation="vertical" size={16} style={{display: 'flex'}}>
          <Descriptions bordered size="small" column={2}>
            <Descriptions.Item label={t('dna.federation.sqlConsole.page.field.catalog', '数据目录')}>{analysisResult.catalogCode}</Descriptions.Item>
            <Descriptions.Item label={t('dna.federation.sqlConsole.page.field.policy', '查询策略')}>{analysisResult.policyCode}</Descriptions.Item>
            <Descriptions.Item label={t('dna.federation.sqlConsole.page.field.maxRows', '最大返回行数')}>{analysisResult.maxRows}</Descriptions.Item>
            <Descriptions.Item label={t('dna.federation.sqlConsole.page.field.timeoutMs', '超时(ms)')}>{analysisResult.timeoutMs}</Descriptions.Item>
            <Descriptions.Item label={t('dna.federation.sqlConsole.page.field.allowCrossSourceJoin', '允许跨源 Join')}>
              <Tag color={analysisResult.allowCrossSourceJoin ? 'success' : 'default'}>
                {analysisResult.allowCrossSourceJoin
                  ? t('dna.federation.sqlConsole.page.state.allow', '允许')
                  : t('dna.federation.sqlConsole.page.state.forbid', '禁止')}
              </Tag>
            </Descriptions.Item>
            <Descriptions.Item label={t('dna.federation.sqlConsole.page.field.crossSourceJoin', '实际跨源 Join')}>
              <Tag color={analysisResult.crossSourceJoin ? 'processing' : 'default'}>
                {analysisResult.crossSourceJoin
                  ? t('dna.federation.sqlConsole.page.state.yes', '是')
                  : t('dna.federation.sqlConsole.page.state.no', '否')}
              </Tag>
            </Descriptions.Item>
            <Descriptions.Item label={t('dna.federation.sqlConsole.page.field.platformJoin', '平台侧 Join')}>
              <Tag color={analysisResult.platformJoin ? 'warning' : 'success'}>
                {analysisResult.platformJoin
                  ? t('dna.federation.sqlConsole.page.state.yes', '是')
                  : t('dna.federation.sqlConsole.page.state.no', '否')}
              </Tag>
            </Descriptions.Item>
            <Descriptions.Item label={t('dna.federation.sqlConsole.page.field.dataSources', '命中数据源')} span={2}>
              {(analysisResult.dataSources ?? []).length > 0
                ? (analysisResult.dataSources ?? []).map((code) => <Tag key={code}>{code}</Tag>)
                : '-'}
            </Descriptions.Item>
            <Descriptions.Item label={t('dna.federation.sqlConsole.page.field.pushedDownOperators', '下推算子')} span={2}>
              {(analysisResult.pushedDownOperators ?? []).length > 0
                ? (analysisResult.pushedDownOperators ?? []).map((operator, index) => (
                  <Tag key={`${operator}-${index}`}>{operator}</Tag>
                ))
                : '-'}
            </Descriptions.Item>
            <Descriptions.Item label={t('dna.federation.sqlConsole.page.field.schemaCache', 'Schema 缓存')}>
              <Tag color={analysisResult.schemaCacheHit ? 'success' : 'default'}>
                {analysisResult.schemaCacheHit
                  ? t('dna.federation.sqlConsole.page.state.hit', '命中')
                  : t('dna.federation.sqlConsole.page.state.miss', '未命中')}
              </Tag>
            </Descriptions.Item>
            <Descriptions.Item label={t('dna.federation.sqlConsole.page.field.mountedDataSourceCount', '挂载数据源数')}>
              {analysisResult.mountedDataSourceCount}
            </Descriptions.Item>
            <Descriptions.Item label={t('dna.federation.sqlConsole.page.field.schemaAssemblyTimeMs', 'Schema 组装耗时(ms)')} span={2}>
              {analysisResult.schemaAssemblyTimeMs}
            </Descriptions.Item>
            {queryResult ? (
              <Descriptions.Item label={t('dna.federation.sqlConsole.page.field.executionTimeMs', '执行耗时(ms)')} span={2}>
                {queryResult.executionTimeMs}
              </Descriptions.Item>
            ) : null}
          </Descriptions>
          <div>
            <Paragraph style={{marginBottom: 8}}>
              <strong>{t('dna.federation.sqlConsole.page.label.pushdownSummary', '下推摘要')}</strong>
            </Paragraph>
            <Paragraph style={{whiteSpace: 'pre-wrap', marginBottom: 0}}>
              {analysisResult.pushdownSummary || t('dna.federation.sqlConsole.page.state.noPushdownSummary', '暂无下推摘要')}
            </Paragraph>
          </div>
        </Space>
      ) : (
        <Empty description={t('dna.federation.sqlConsole.page.empty.analysis', '查看执行计划或执行 SQL 后展示分析结果')} />
      )),
    },
    {
      key: 'pushedSql',
      label: t('dna.federation.sqlConsole.page.tab.pushedSql', 'JDBC 下推 SQL'),
      children: scrollPane(analysisResult ? (
        (analysisResult.pushedSqls ?? []).length > 0 ? (
          <Paragraph style={{whiteSpace: 'pre-wrap', marginBottom: 0}}>
            {formatPushedSqls(analysisResult.pushedSqls ?? [])}
          </Paragraph>
        ) : (
          <Empty description={t('dna.federation.sqlConsole.page.empty.noPushedSqlCollected', '本次执行未采集到 JDBC 下推 SQL')} />
        )
      ) : updateResult?.pushedSql ? (
        <Paragraph style={{whiteSpace: 'pre-wrap', marginBottom: 0}}>
          {formatPushedSql(updateResult.pushedSql, executeType || 'SQL')}
        </Paragraph>
      ) : (
        <Empty description={t('dna.federation.sqlConsole.page.empty.pushedSqlPending', '执行 SQL 后展示 JDBC 下推 SQL')} />
      )),
    },
    {
      key: 'plan',
      label: t('dna.federation.sqlConsole.page.tab.plan', 'Calcite 计划'),
      children: scrollPane(analysisResult ? (
        <Paragraph style={{whiteSpace: 'pre-wrap', marginBottom: 0}}>
          {analysisResult.planText || t('dna.federation.sqlConsole.page.empty.noPlan', '暂无执行计划')}
        </Paragraph>
      ) : (
        <Empty description={t('dna.federation.sqlConsole.page.empty.planPending', '查看执行计划或执行 SQL 后展示 Calcite 执行计划')} />
      )),
    },
  ];

  return (
    <>
      <Tabs
        className="dna-sql-console-tabs"
        size="small"
        activeKey={activeTabKey}
        onChange={key => onTabChange(key as ResultTabKey)}
        items={tabs}
        tabBarExtraContent={
          <Space size={4}>
            <TableActions selectedKeys={[]} selectedRows={[]} buttons={[
              {
                key: 'pinResult',
                sort: 0,
                type: 'text',
                size: 'small',
                icon: <SaveOutlined />,
                text: t('dna.federation.sqlConsole.page.button.pinResult', '固定结果'),
                disabled: busy || !queryResult,
                onClick: onPinResult,
              },
            ]} />
            <Dropdown menu={{items: exportMenuItems, onClick: handleExportMenuClick}} disabled={busy || !queryResult}>
              <span>
                <TableActions selectedKeys={[]} selectedRows={[]} buttons={[
                  {
                    key: 'exportMenu',
                    sort: 0,
                    type: 'text',
                    size: 'small',
                    icon: <DownloadOutlined />,
                    text: t('dna.federation.sqlConsole.page.button.export', '导出'),
                    disabled: busy || !queryResult,
                  },
                ]} />
              </span>
            </Dropdown>
          </Space>
        }
      />

      <Drawer
        title={inspectedCell
          ? `${t('dna.federation.sqlConsole.page.inspector.title', '单元格详情')} · ${inspectedCell.columnName} (#${inspectedCell.rowIndex + 1})`
          : ''}
        open={Boolean(inspectedCell) && pageSelected}
        onClose={() => setInspectedCell(null)}
        width={560}
        destroyOnHidden
        extra={inspectedCell ? (
          <TableActions selectedKeys={[]} selectedRows={[]} buttons={[
            {
              key: 'copyCell',
              sort: 0,
              size: 'small',
              icon: <CopyOutlined />,
              text: t('dna.federation.sqlConsole.page.inspector.copyCell', '复制值'),
              onClick: () => void copyValue(inspectedFormatted?.formatted ?? ''),
            },
            {
              key: 'copyRowJson',
              sort: 1,
              size: 'small',
              text: 'JSON',
              onClick: () => {
                const obj = Object.fromEntries(
                  inspectedCell.columns.map((c, idx) => [c.name || `column_${idx + 1}`, inspectedCell.rowValues[idx]]),
                );
                void copyValue(JSON.stringify(obj, null, 2));
              },
            },
            {
              key: 'copyRowSql',
              sort: 2,
              size: 'small',
              text: 'SQL INSERT',
              onClick: () => void copyValue(formatRowAsSqlInsert('target_table', inspectedCell.columns, inspectedCell.rowValues)),
            },
            {
              key: 'copyRowMd',
              sort: 3,
              size: 'small',
              text: 'Markdown',
              onClick: () => void copyValue(formatRowAsMarkdown(inspectedCell.columns, inspectedCell.rowValues)),
            },
          ]} />
        ) : undefined}
      >
        {inspectedCell ? (
          <Space orientation="vertical" size={12} style={{display: 'flex'}}>
            <Descriptions bordered size="small" column={2}>
              <Descriptions.Item label={t('dna.federation.sqlConsole.page.inspector.column', '列名')}>
                <Typography.Text code>{inspectedCell.columnName}</Typography.Text>
              </Descriptions.Item>
              <Descriptions.Item label={t('dna.federation.sqlConsole.page.inspector.type', '类型')}>
                {inspectedCell.columnType || '—'}
              </Descriptions.Item>
              <Descriptions.Item label={t('dna.federation.sqlConsole.page.inspector.row', '行号')}>
                #{inspectedCell.rowIndex + 1}
              </Descriptions.Item>
              <Descriptions.Item label={t('dna.federation.sqlConsole.page.inspector.format', '格式')}>
                <Tag color={inspectedFormatted?.isJson ? 'processing' : 'default'}>
                  {inspectedFormatted?.isJson ? 'JSON' : 'TEXT'}
                </Tag>
              </Descriptions.Item>
            </Descriptions>
            <pre className="dna-sql-inspector-pre">{inspectedFormatted?.formatted}</pre>
            {pinnedSnapshots.length > 0 && activeTabKey === 'pinned' ? (
              <TableActions selectedKeys={[]} selectedRows={[]} buttons={[
                {
                  key: 'removePin',
                  sort: 0,
                  danger: true,
                  icon: <DeleteOutlined />,
                  text: t('dna.federation.sqlConsole.page.button.removePin', '移除当前快照'),
                  onClick: () => {
                    if (activePinned) onRemovePinned(activePinned.id);
                  },
                },
              ]} />
            ) : null}
          </Space>
        ) : null}
      </Drawer>
    </>
  );
};
