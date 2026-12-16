import type {TranslateFn} from '@simplepoint/shared/i18n/translator';
import {Input, Space, Switch, Tag, Typography} from 'antd';
import {resolveEnvironmentTagColor} from './sqlWorksheetState';
import type {
  JdbcDataSourceOption,
  SqlExecutionMode,
  SqlQueryResult,
  SqlUpdateResult,
  StatementExecutionRecord,
} from './types';

type SqlOptionsPopoverContentProps = {
  t: TranslateFn;
  busy: boolean;
  defaultSchema: string;
  parametersText: string;
  continueOnError: boolean;
  onDefaultSchemaChange: (next: string) => void;
  onParametersTextChange: (next: string) => void;
  onContinueOnErrorChange: (next: boolean) => void;
};

export function SqlOptionsPopoverContent({
  t,
  busy,
  defaultSchema,
  parametersText,
  continueOnError,
  onDefaultSchemaChange,
  onParametersTextChange,
  onContinueOnErrorChange,
}: SqlOptionsPopoverContentProps) {
  return (
    <div className="dna-sql-options">
      <label>
        {t('dna.federation.sqlConsole.page.placeholder.defaultSchema', '默认 Schema')}
        <Input value={defaultSchema} onChange={event => onDefaultSchemaChange(event.target.value)} disabled={busy} />
      </label>
      <label>
        {t('dna.federation.sqlConsole.page.placeholder.parameters', '位置参数 JSON 数组，例如 [1, "Alice", null]')}
        <Input.TextArea
          value={parametersText}
          onChange={event => onParametersTextChange(event.target.value)}
          autoSize={{minRows: 3, maxRows: 8}}
          disabled={busy}
        />
      </label>
      <label className="dna-sql-option-switch">
        <span>{t('dna.federation.sqlConsole.page.option.continueOnError', '脚本失败后继续执行')}</span>
        <Switch checked={continueOnError} onChange={onContinueOnErrorChange} disabled={busy} />
      </label>
      <Typography.Text type="secondary">
        {t(
          'dna.federation.sqlConsole.page.batch.executionHint',
          '支持 :param / ${param} 命名参数与 ? 位置参数；原生直通模式支持目标库特有函数/方言语法，仍受权限与策略保护。',
        )}
      </Typography.Text>
    </div>
  );
}

type SqlConsoleStatusBarProps = {
  t: TranslateFn;
  catalogCode?: string;
  activeDataSource?: JdbcDataSourceOption;
  executionMode: SqlExecutionMode;
  defaultSchema: string;
  statementExecutions: StatementExecutionRecord[];
  queryResult: SqlQueryResult | null;
  updateResult: SqlUpdateResult | null;
};

export function SqlConsoleStatusBar({
  t,
  catalogCode,
  activeDataSource,
  executionMode,
  defaultSchema,
  statementExecutions,
  queryResult,
  updateResult,
}: SqlConsoleStatusBarProps) {
  const envColor = resolveEnvironmentTagColor(activeDataSource?.environment);
  return (
    <div className="dna-sql-statusbar" role="status">
      <Space size={6}>
        <span>{catalogCode || '—'}</span>
        {envColor ? (
          <Tag color={envColor} style={{marginInlineEnd: 0, lineHeight: '16px'}}>
            {activeDataSource?.environment}
          </Tag>
        ) : null}
        {activeDataSource?.readOnly ? (
          <Tag color="gold" style={{marginInlineEnd: 0, lineHeight: '16px'}}>
            {t('dna.dataSources.page.tag.readOnly', '只读')}
          </Tag>
        ) : null}
        <Tag color={executionMode === 'NATIVE' ? 'purple' : 'blue'} style={{marginInlineEnd: 0, lineHeight: '16px'}}>
          {executionMode === 'NATIVE'
            ? t('dna.federation.sqlConsole.page.mode.native', '原生直通')
            : t('dna.federation.sqlConsole.page.mode.federation', '联邦')}
        </Tag>
        {defaultSchema ? <span>schema: {defaultSchema}</span> : null}
      </Space>
      <span>
        {statementExecutions.length > 1
          ? `${statementExecutions.filter(record => record.status === 'SUCCESS').length}/${statementExecutions.length} statements`
          : queryResult
            ? `${queryResult.returnedRows} rows · ${queryResult.executionTimeMs} ms`
            : updateResult
              ? `${updateResult.affectedRows} rows · ${updateResult.executionTimeMs} ms`
              : t('dna.federation.sqlConsole.page.completion.shortcut', 'Ctrl/⌘ + Space 补全 · Ctrl/⌘ + Enter 执行')}
      </span>
    </div>
  );
}
