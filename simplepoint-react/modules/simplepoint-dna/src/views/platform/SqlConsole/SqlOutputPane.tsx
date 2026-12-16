import {StopOutlined} from '@simplepoint/shared/types/icon';
import TableActions from '@simplepoint/components/Table/Actions';
import type {TranslateFn} from '@simplepoint/shared/i18n/translator';
import {Spin} from 'antd';
import type {RefObject} from 'react';
import type {SqlDiagnosticError} from '../shared';
import {SqlConsoleResults} from './SqlConsoleResults';
import {SqlErrorBanner} from './SqlErrorBanner';
import type {LocalExportFormat} from './sqlWorksheetState';
import type {
  ExportFormat,
  PinnedResultSnapshot,
  ResultTabKey,
  SqlExplainResult,
  SqlQueryResult,
  SqlUpdateResult,
  StatementExecutionRecord,
} from './types';

type SqlOutputPaneProps = {
  t: TranslateFn;
  outputRef: RefObject<HTMLDivElement | null>;
  executionError: SqlDiagnosticError | null;
  onDismissError: () => void;
  onJumpToPosition: (line: number, column?: number, endLine?: number, endColumn?: number) => void;
  loadingMode: 'explain' | 'query' | null;
  statementProgress: {current: number; total: number} | null;
  activeExecutionId: string | null;
  cancelling: boolean;
  onCancelExecution: () => void;
  activeTabKey: ResultTabKey;
  busy: boolean;
  executeMessage: string | null;
  executeType: string | null;
  explainResult: SqlExplainResult | null;
  gridHeight: number;
  onExportLocal: (format: LocalExportFormat) => void;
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

export function SqlOutputPane({
  t,
  outputRef,
  executionError,
  onDismissError,
  onJumpToPosition,
  loadingMode,
  statementProgress,
  activeExecutionId,
  cancelling,
  onCancelExecution,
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
}: SqlOutputPaneProps) {
  return (
    <div className="dna-sql-output" ref={outputRef}>
      {executionError ? (
        <SqlErrorBanner
          error={executionError}
          onClose={onDismissError}
          onJumpToPosition={onJumpToPosition}
        />
      ) : null}
      {loadingMode && (
        <div role="status" className="dna-sql-progress">
          <Spin size="small" />
          <span>
            {loadingMode === 'explain'
              ? t('dna.federation.sqlConsole.page.progress.explain', '正在生成执行计划...')
              : statementProgress
                ? t('dna.federation.sqlConsole.page.progress.batch', '正在执行第 {current}/{total} 条 SQL...')
                    .replace('{current}', String(statementProgress.current))
                    .replace('{total}', String(statementProgress.total))
                : t('dna.federation.sqlConsole.page.progress.query', '正在执行 SQL...')}
          </span>
          {activeExecutionId ? (
            <TableActions
              selectedKeys={[]}
              selectedRows={[]}
              buttons={[
                {
                  key: 'inlineCancel',
                  sort: 0,
                  size: 'small',
                  type: 'link',
                  danger: true,
                  icon: <StopOutlined />,
                  loading: cancelling,
                  text: t('dna.federation.sqlConsole.page.button.cancel', '停止'),
                  onClick: onCancelExecution,
                },
              ]}
            />
          ) : null}
        </div>
      )}
      <SqlConsoleResults
        activeTabKey={activeTabKey}
        busy={busy}
        executeMessage={executeMessage}
        executeType={executeType}
        explainResult={explainResult}
        gridHeight={gridHeight}
        onExportLocal={onExportLocal}
        onExportServer={onExportServer}
        onPinResult={onPinResult}
        onRemovePinned={onRemovePinned}
        onSelectStatement={onSelectStatement}
        onTabChange={onTabChange}
        pinnedSnapshots={pinnedSnapshots}
        queryResult={queryResult}
        resultRevision={resultRevision}
        selectedStatementKey={selectedStatementKey}
        statementExecutions={statementExecutions}
        updateResult={updateResult}
      />
    </div>
  );
}
