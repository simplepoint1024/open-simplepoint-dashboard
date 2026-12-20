import {
  BookOutlined,
  CodeOutlined,
  ControlOutlined,
  EyeOutlined,
  HistoryOutlined,
  PlayCircleOutlined,
  RobotOutlined,
  SaveOutlined,
  StopOutlined,
  ThunderboltOutlined,
} from '@simplepoint/shared/types/icon';
import {openGlobalAiCopilot} from '@simplepoint/components/AiCopilot/pageContext';
import TableActions from '@simplepoint/components/Table/Actions';
import type {TranslateFn} from '@simplepoint/shared/i18n/translator';
import {AutoComplete, Dropdown, InputNumber, Popover, Segmented, type MenuProps} from 'antd';
import type {ReactNode} from 'react';
import JdbcDataSourceSelect, {type JdbcSourceOption} from '../JdbcDataSource/select';
import type {SqlExecutionMode} from './types';

export type SqlConsoleToolbarProps = {
  t: TranslateFn;
  busy: boolean;
  canExecute: boolean;
  canExplain: boolean;
  canViewTemplates: boolean;
  canManageTemplates: boolean;
  canManageViews: boolean;
  catalogCode?: string;
  defaultSchema: string;
  schemas: string[];
  executionMode: SqlExecutionMode;
  maxRows: number | null;
  sql: string;
  loadingMode: 'explain' | 'query' | null;
  cancelling: boolean;
  hasStatementProgress: boolean;
  selected: boolean;
  optionsOpen: boolean;
  optionsContent: ReactNode;
  formatButton: ReactNode;
  optionsTrigger: ReactNode;
  onExecute: () => void;
  onRunScript: () => void;
  onCancelExecution: () => void;
  onExplain: () => void;
  onExecutionModeChange: (mode: SqlExecutionMode) => void;
  onSelectDataSource: (code?: string, row?: JdbcSourceOption) => void;
  onDefaultSchemaChange: (schema: string) => void;
  onMaxRowsChange: (value: number | null) => void;
  onOpenParams: () => void;
  onOpenTemplates: () => void;
  onOpenHistory: () => void;
  onOpenActiveQueries: () => void;
  onSaveArtifact: (mode: 'template' | 'view') => void;
  onOptionsOpenChange: (open: boolean) => void;
};

export function SqlConsoleToolbar({
  t,
  busy,
  canExecute,
  canExplain,
  canViewTemplates,
  canManageTemplates,
  canManageViews,
  catalogCode,
  defaultSchema,
  schemas,
  executionMode,
  maxRows,
  sql,
  loadingMode,
  cancelling,
  hasStatementProgress,
  selected,
  optionsOpen,
  optionsContent,
  formatButton,
  optionsTrigger,
  onExecute,
  onRunScript,
  onCancelExecution,
  onExplain,
  onExecutionModeChange,
  onSelectDataSource,
  onDefaultSchemaChange,
  onMaxRowsChange,
  onOpenParams,
  onOpenTemplates,
  onOpenHistory,
  onOpenActiveQueries,
  onSaveArtifact,
  onOptionsOpenChange,
}: SqlConsoleToolbarProps) {
  const saveMenuItems: MenuProps['items'] = [
    ...(canManageTemplates
      ? [{key: 'template', icon: <BookOutlined />, label: t('dna.federation.sqlConsole.page.save.asTemplate', '保存为查询模板')}]
      : []),
    ...(canManageViews
      ? [{key: 'view', icon: <EyeOutlined />, label: t('dna.federation.sqlConsole.page.save.asView', '保存为联邦视图')}]
      : []),
  ];

  return (
    <div className="dna-sql-toolbar">
      <TableActions
        selectedKeys={[]}
        selectedRows={[]}
        buttons={[
          ...(canExecute
            ? [
                {
                  key: 'execute',
                  sort: 0,
                  type: 'text' as const,
                  className: 'dna-sql-run',
                  icon: <PlayCircleOutlined />,
                  loading: loadingMode === 'query' && !hasStatementProgress,
                  disabled: busy || !catalogCode,
                  title: t('dna.federation.sqlConsole.page.runHint', '执行选中语句或光标所在语句；选中多条时顺序执行（Ctrl/⌘ + Enter）'),
                  text: t('dna.federation.sqlConsole.page.button.query', '执行'),
                  onClick: onExecute,
                },
                {
                  key: 'runScript',
                  sort: 1,
                  type: 'text' as const,
                  icon: <CodeOutlined />,
                  loading: hasStatementProgress,
                  disabled: busy || !catalogCode,
                  title: t('dna.federation.sqlConsole.page.button.runScriptHint', '顺序执行编辑器中的全部 SQL'),
                  text: t('dna.federation.sqlConsole.page.button.runScript', '脚本'),
                  onClick: onRunScript,
                },
              ]
            : []),
          ...(loadingMode !== null
            ? [
                {
                  key: 'cancelQuery',
                  sort: 2,
                  type: 'text' as const,
                  danger: true,
                  icon: <StopOutlined />,
                  loading: cancelling,
                  text: t('dna.federation.sqlConsole.page.button.cancel', '停止'),
                  onClick: onCancelExecution,
                },
              ]
            : []),
        ]}
      />
      {formatButton}
      <TableActions
        selectedKeys={[]}
        selectedRows={[]}
        buttons={
          canExplain
            ? [
                {
                  key: 'explain',
                  sort: 0,
                  type: 'text',
                  loading: loadingMode === 'explain',
                  disabled: busy || !catalogCode,
                  text: t('dna.federation.sqlConsole.page.button.explain', '计划'),
                  onClick: onExplain,
                },
              ]
            : []
        }
      />
      <Segmented
        size="small"
        disabled={busy}
        value={executionMode}
        onChange={val => onExecutionModeChange(val as SqlExecutionMode)}
        options={[
          {label: t('dna.federation.sqlConsole.page.mode.federation', '联邦'), value: 'FEDERATION'},
          {label: t('dna.federation.sqlConsole.page.mode.native', '原生直通'), value: 'NATIVE'},
        ]}
      />
      <JdbcDataSourceSelect
        className="dna-sql-source-select"
        placeholder={t('dna.federation.sqlConsole.page.warning.selectCatalog', '请选择数据源')}
        value={catalogCode}
        disabled={busy}
        onChange={onSelectDataSource}
      />
      <AutoComplete
        className="dna-sql-schema-select"
        size="small"
        allowClear
        disabled={busy || !catalogCode}
        value={defaultSchema}
        onChange={onDefaultSchemaChange}
        options={schemas.map(name => ({value: name}))}
        placeholder={t('dna.federation.sqlConsole.page.placeholder.schemaShort', 'Schema')}
        filterOption={(input, option) =>
          String(option?.value ?? '').toLowerCase().includes(input.toLowerCase())
        }
      />
      <InputNumber
        size="small"
        min={1}
        max={1000000}
        precision={0}
        value={maxRows}
        aria-label={t('dna.federation.sqlConsole.page.field.maxRows', '最大返回行数')}
        title={t('dna.federation.sqlConsole.page.field.maxRows', '最大返回行数')}
        onChange={onMaxRowsChange}
        disabled={busy}
      />
      <TableActions
        selectedKeys={[]}
        selectedRows={[]}
        buttons={[
          {
            key: 'aiSql',
            sort: 0,
            type: 'text',
            size: 'small',
            icon: <RobotOutlined />,
            text: t('ai.copilot.dnaWriteSql', 'AI 写 SQL'),
            onClick: () =>
              openGlobalAiCopilot({
                agentCode: 'dna-copilot',
                prompt: catalogCode
                  ? `请基于数据目录 ${catalogCode} 帮我探索结构并编写一条只读查询 SQL`
                  : undefined,
              }),
          },
          {
            key: 'params',
            sort: 1,
            type: 'text',
            size: 'small',
            icon: <ControlOutlined />,
            text: t('dna.federation.sqlConsole.page.button.params', '参数'),
            disabled: busy,
            onClick: onOpenParams,
          },
          ...(canViewTemplates
            ? [
                {
                  key: 'templates',
                  sort: 1,
                  type: 'text' as const,
                  size: 'small' as const,
                  icon: <BookOutlined />,
                  text: t('dna.federation.sqlConsole.page.button.templates', '模板'),
                  onClick: onOpenTemplates,
                },
              ]
            : []),
          {
            key: 'history',
            sort: 2,
            type: 'text',
            size: 'small',
            icon: <HistoryOutlined />,
            text: t('dna.federation.sqlConsole.page.button.history', '历史'),
            onClick: onOpenHistory,
          },
          {
            key: 'activeQueries',
            sort: 3,
            type: 'text',
            size: 'small',
            icon: <ThunderboltOutlined />,
            text: t('dna.federation.sqlConsole.page.button.activeQueries', '任务'),
            onClick: onOpenActiveQueries,
          },
        ]}
      />
      {saveMenuItems.length > 0 ? (
        <Dropdown
          menu={{
            items: saveMenuItems,
            onClick: ({key}) => onSaveArtifact(key as 'template' | 'view'),
          }}
        >
          <span>
            <TableActions
              selectedKeys={[]}
              selectedRows={[]}
              buttons={[
                {
                  key: 'saveMenu',
                  sort: 0,
                  type: 'text',
                  size: 'small',
                  icon: <SaveOutlined />,
                  text: t('dna.federation.sqlConsole.page.button.save', '保存'),
                  disabled: !sql.trim(),
                },
              ]}
            />
          </span>
        </Dropdown>
      ) : null}
      <Popover trigger="click" placement="bottomRight" content={optionsContent} open={selected && optionsOpen} onOpenChange={onOptionsOpenChange}>
        {optionsTrigger}
      </Popover>
    </div>
  );
}
