import api from '@/api';
import {FontSizeOutlined, SettingOutlined} from '@simplepoint/shared/types/icon';
import {usePageRetention, usePageSelected} from '@simplepoint/shared/page/hooks';
import {get, useData} from '@simplepoint/shared/api/methods';
import {useI18n} from '@simplepoint/shared/hooks/useI18n';
import {useQueryScope} from '@simplepoint/shared/hooks/useQueryScope';
import {Alert, Button, Splitter, Tabs, theme} from 'antd';
import {
  useAiClientActionHandler,
  useRegisterPageAiContext,
} from '@simplepoint/components/AiCopilot/pageContext';
import TableActions from '@simplepoint/components/Table/Actions';
import {useCallback, useEffect, useRef, useState} from 'react';
import {SqlEditor, type SqlEditorRef} from './SqlEditor';
import {SqlMetadataExplorer} from './SqlMetadataExplorer';
import {SqlConsoleDialogs, type DangerModalState} from './SqlConsoleDialogs';
import {SqlConsoleStatusBar, SqlOptionsPopoverContent} from './SqlConsoleStatusBar';
import {SqlConsoleToolbar} from './SqlConsoleToolbar';
import {SqlMetadataNodeTitle} from './SqlMetadataNodeTitle';
import {SqlOutputPane} from './SqlOutputPane';
import {useSqlConsoleActions} from './useSqlConsoleActions';
import {useSqlExecution} from './useSqlExecution';
import {useSqlMetadataExplorer} from './useSqlMetadataExplorer';
import {useSqlWorksheets} from './useSqlWorksheets';
import {DEFAULT_SQL} from './sqlWorksheetState';
import type {DangerousSqlCheck} from './sqlConsoleParameters';
import type {SqlHistoryItem} from './types';
import type {MetadataNodeType, MetadataTreeNode} from '../metadataTree';
import {
  SQL_CONSOLE_HANDOFF_EVENT,
  consumeSqlConsoleHandoff,
  type SqlConsoleHandoffPayload,
} from '../shared';
import './index.css';

const dataSourceConfig = api['platform.dna-data-sources'];
const sqlConsoleConfig = api['platform.dna-federation-sql-console'];

type WorkbenchPermissions = {
  canExecute: boolean;
  canExplain: boolean;
  canViewTemplates?: boolean;
  canManageTemplates?: boolean;
  canManageViews?: boolean;
};

const App = () => {
  const {t, ensure, locale} = useI18n();
  const permissions = useData(
    ['dna-sql-permissions', sqlConsoleConfig.baseUrl],
    ({signal}) => get<WorkbenchPermissions>(`${sqlConsoleConfig.baseUrl}/workbench-permissions`, undefined, {signal}),
    {retry: false},
  );
  const canExecute = permissions.data?.canExecute === true;
  const canExplain = permissions.data?.canExplain === true;
  const canViewTemplates = permissions.data?.canViewTemplates !== false;
  const canManageTemplates = permissions.data?.canManageTemplates === true;
  const canManageViews = permissions.data?.canManageViews === true;

  const {
    worksheets,
    activeTabId,
    setActiveTabId,
    updateActiveTab,
    sql,
    catalogCode,
    catalogCodeRef,
    defaultSchema,
    executionMode,
    maxRows,
    parametersText,
    setSql,
    setCatalogCode,
    setDefaultSchema,
    setExecutionMode,
    setMaxRows,
    setParametersText,
    handleTabEdit,
    renameTabState,
    setRenameTabState,
    commitRenameTab,
    applyTemplate,
    openHandoffTab,
    pinnedSnapshots,
    pinResult,
    removePinned,
  } = useSqlWorksheets();

  const [continueOnError, setContinueOnError] = useState(false);
  const [templatesOpen, setTemplatesOpen] = useState(false);
  const [historyOpen, setHistoryOpen] = useState(false);
  const [activeQueriesOpen, setActiveQueriesOpen] = useState(false);
  const [saveArtifactMode, setSaveArtifactMode] = useState<'template' | 'view' | null>(null);
  const [optionsOpen, setOptionsOpen] = useState(false);
  const [gridHeight, setGridHeight] = useState(160);
  const [dangerModal, setDangerModal] = useState<DangerModalState>({
    open: false,
    sql: '',
    check: null,
    onConfirm: null,
  });

  const editorRef = useRef<SqlEditorRef>(null);
  const aliveRef = useRef(true);
  const outputRef = useRef<HTMLDivElement>(null);
  const invalidateMetadataRef = useRef<() => void>(() => undefined);
  const translateRef = useRef(t);
  translateRef.current = t;

  const {token} = theme.useToken();
  const selected = usePageSelected();

  useRegisterPageAiContext(
    {
      domain: 'DNA',
      route: '/dna/federation/sql-console',
      title: t('menu.dna.federation.sqlConsole', 'SQL 控制台'),
      catalogCode: catalogCode || null,
      sqlText: sql || null,
      preferredAgentCode: 'dna-copilot',
      suggestedPrompts: [
        '列出当前所有可用的 DNA 数据目录和联邦视图',
        '帮我编写一条安全的只读统计 SQL 并预演结果',
        '分析并优化当前编辑器中的 SQL 语句',
      ],
    },
    selected,
  );

  useAiClientActionHandler(
    'INSERT_DNA_SQL',
    useCallback(
      payload => {
        if (typeof payload.sql === 'string' && payload.sql.trim()) {
          setSql(payload.sql.trim());
        }
        if (typeof payload.catalogCode === 'string' && payload.catalogCode.trim() && !catalogCodeRef.current) {
          setCatalogCode(payload.catalogCode.trim());
        }
      },
      [catalogCodeRef, setCatalogCode, setSql],
    ),
    selected,
  );

  const onInvalidateMetadata = useCallback(() => {
    invalidateMetadataRef.current();
  }, []);

  const handleRequestDangerConfirm = useCallback((stmtSql: string, check: DangerousSqlCheck, onConfirm: () => void) => {
    setDangerModal({open: true, sql: stmtSql, check, onConfirm});
  }, []);

  const execution = useSqlExecution({
    aliveRef,
    canExecute,
    canExplain,
    catalogCode,
    continueOnError,
    defaultSchema,
    editorRef,
    executionMode,
    maxRows,
    onInvalidateMetadata,
    onRequestDangerConfirm: handleRequestDangerConfirm,
    parametersText,
    sql,
  });

  const resolveNodeTypeLabel = useCallback((type: MetadataNodeType, fallback?: string | null) => {
    const t = translateRef.current;
    return t(`dna.federation.sqlConsole.page.nodeType.${type}`, fallback || type);
  }, []);

  const metadata = useSqlMetadataExplorer({
    aliveRef,
    busyRef: execution.busyRef,
    catalogCode,
    catalogCodeRef,
    defaultSchema,
    editorRef,
    executionMode,
    resolveNodeTypeLabel,
    setCatalogCode,
    setDefaultSchema,
    submit: execution.submit,
    t,
  });
  invalidateMetadataRef.current = metadata.invalidateMetadata;

  const openOptions = useCallback(() => setOptionsOpen(true), []);

  const {
    exportFormat,
    formattingSql,
    paramModal,
    setParamModal,
    submitWithParamCheck,
    openParamPrompt,
    confirmParamModal,
    exportLocalResults,
    exportServerResults,
    handlePinResult,
    handleFormatSql,
  } = useSqlConsoleActions({
    aliveRef,
    busyRef: execution.busyRef,
    editorRef,
    exportFromServer: execution.exportFromServer,
    lastExecutedSql: execution.lastExecutedSql,
    onOpenOptions: openOptions,
    parametersText,
    pinResult,
    queryResult: execution.queryResult,
    sql,
    submit: execution.submit,
    t,
  });

  const applyHandoff = useCallback(
    (handoff: SqlConsoleHandoffPayload) => {
      openHandoffTab(handoff);
      if (handoff.autoRun && handoff.catalogCode) {
        window.setTimeout(() => {
          void execution.submit('query', {
            catalogCode: handoff.catalogCode,
            executionSql: handoff.sql,
            executionMode: handoff.executionMode || 'FEDERATION',
            ignoreParameters: true,
          });
        }, 120);
      }
    },
    [execution.submit, openHandoffTab],
  );

  useEffect(() => {
    const pending = consumeSqlConsoleHandoff();
    if (pending) applyHandoff(pending);
    const listener = () => {
      const incoming = consumeSqlConsoleHandoff();
      if (incoming) applyHandoff(incoming);
    };
    window.addEventListener(SQL_CONSOLE_HANDOFF_EVENT, listener);
    return () => window.removeEventListener(SQL_CONSOLE_HANDOFF_EVENT, listener);
  }, [applyHandoff]);

  useEffect(() => {
    const element = outputRef.current;
    if (!element) return;
    const observer = new ResizeObserver(([entry]) => setGridHeight(Math.max(80, Math.floor(entry.contentRect.height - 132))));
    observer.observe(element);
    return () => observer.disconnect();
  }, []);

  usePageRetention(false, sql !== DEFAULT_SQL || Boolean(parametersText) || execution.loadingMode !== null);

  useEffect(() => {
    aliveRef.current = true;
    return () => {
      aliveRef.current = false;
    };
  }, []);

  useEffect(() => {
    void ensure([...sqlConsoleConfig.i18nNamespaces, ...dataSourceConfig.i18nNamespaces]);
  }, [ensure, locale]);

  const renderTreeNodeTitle = useCallback(
    (node: MetadataTreeNode) => (
      <SqlMetadataNodeTitle
        node={node}
        t={t}
        onSelectNode={metadata.selectMetadataNode}
        onOpenDdl={target => void metadata.openNodeDdl(target)}
        onGenerateSql={(target, kind) => void metadata.generateTableSql(target, kind)}
      />
    ),
    [metadata.generateTableSql, metadata.openNodeDdl, metadata.selectMetadataNode, t],
  );

  const handleReplayHistory = useCallback(
    (item: SqlHistoryItem, autoRun: boolean) => {
      const nextSql = item.queryText || '';
      updateActiveTab({
        sql: nextSql,
        ...(item.catalogCode ? {catalogCode: item.catalogCode} : {}),
      });
      if (autoRun) {
        window.setTimeout(() => {
          void execution.submit('query', {
            catalogCode: item.catalogCode || catalogCode,
            executionSql: nextSql,
            ignoreParameters: true,
          });
        }, 60);
      }
    },
    [catalogCode, execution.submit, updateActiveTab],
  );

  const busy = execution.loadingMode !== null || exportFormat !== null;
  const optionsContent = (
    <SqlOptionsPopoverContent
      t={t}
      busy={busy}
      defaultSchema={defaultSchema}
      parametersText={parametersText}
      continueOnError={continueOnError}
      onDefaultSchemaChange={setDefaultSchema}
      onParametersTextChange={setParametersText}
      onContinueOnErrorChange={setContinueOnError}
    />
  );

  return (
    <div
      className="dna-sql-workbench"
      style={{
        '--sql-bg': token.colorBgContainer,
        '--sql-panel': token.colorFillAlter,
        '--sql-border': token.colorBorderSecondary,
        '--sql-text': token.colorText,
        '--sql-muted': token.colorTextSecondary,
      } as React.CSSProperties}
    >
      <Splitter>
        <Splitter.Panel defaultSize={260} min={180} max="45%" collapsible>
          <SqlMetadataExplorer
            error={metadata.treeError}
            expandedKeys={metadata.expandedKeys}
            loading={metadata.treeLoading}
            onDismissError={metadata.dismissTreeError}
            onDoubleClick={metadata.handleTreeNodeDoubleClick}
            onExpand={metadata.setExpandedKeys}
            onInsertPath={() => metadata.selectedTreePath && editorRef.current?.insertText(metadata.selectedTreePath)}
            onLoadData={metadata.handleLoadData}
            onRefresh={() => void metadata.loadDataSources()}
            onRetry={metadata.retryMetadataTree}
            onSearchChange={metadata.handleSearchChange}
            onSelect={metadata.handleSelectTreeNode}
            onSelectSearchHit={metadata.handleSelectSearchHit}
            onServerSearch={value => void metadata.handleServerSearch(value)}
            renderNodeTitle={renderTreeNodeTitle}
            retrying={metadata.retryingTree}
            revision={metadata.treeRevision}
            search={metadata.search}
            searchHits={metadata.searchHits}
            searchLoading={metadata.searchLoading}
            selectedKeys={metadata.selectedKeys}
            selectedPath={metadata.selectedTreePath}
            treeContainerRef={metadata.treeContainerRef}
            treeData={metadata.treeData}
          />
        </Splitter.Panel>
        <Splitter.Panel min={360}>
          <div className="dna-sql-main">
            <div className="dna-sql-worksheet-bar">
              <Tabs
                type="editable-card"
                size="small"
                activeKey={activeTabId}
                onChange={setActiveTabId}
                onEdit={handleTabEdit}
                items={worksheets.map(tab => ({
                  key: tab.id,
                  closable: worksheets.length > 1,
                  label: (
                    <span
                      title={t('dna.federation.sqlConsole.page.tab.renameHint', '双击重命名工作表')}
                      onDoubleClick={() => setRenameTabState({id: tab.id, title: tab.title})}
                    >
                      {tab.title}
                    </span>
                  ),
                }))}
              />
            </div>
            {permissions.error && (
              <Alert
                type="error"
                showIcon
                title={t('table.loadFail', '加载失败')}
                action={
                  <TableActions
                    selectedKeys={[]}
                    selectedRows={[]}
                    buttons={[{key: 'retryPermissions', sort: 0, text: t('table.retry', '重试'), onClick: () => void permissions.refetch()}]}
                  />
                }
              />
            )}
            <SqlConsoleToolbar
              t={t}
              busy={busy}
              canExecute={canExecute}
              canExplain={canExplain}
              canViewTemplates={canViewTemplates}
              canManageTemplates={canManageTemplates}
              canManageViews={canManageViews}
              catalogCode={catalogCode}
              defaultSchema={defaultSchema}
              schemas={metadata.schemas}
              executionMode={executionMode}
              maxRows={maxRows}
              sql={sql}
              loadingMode={execution.loadingMode}
              cancelling={execution.cancelling}
              hasStatementProgress={execution.statementProgress !== null}
              selected={selected}
              optionsOpen={optionsOpen}
              optionsContent={optionsContent}
              formatButton={
              /* Formatting is a local specialized editor command and retains the editor's shortcut. */
              <Button type="text" icon={<FontSizeOutlined />} loading={formattingSql}
                disabled={busy || formattingSql}
                title={t(
                  'dna.federation.sqlConsole.page.button.formatHint',
                  '格式化选中 SQL；未选中时格式化全文（Ctrl/⌘ + Shift + F）',
                )}
                onClick={() => void handleFormatSql()}>
                {t('dna.federation.sqlConsole.page.button.format', '格式化 SQL')}
              </Button>
              }
              optionsTrigger={
                /* Local editor-options popover trigger, not a resource mutation. */
                <Button type="text" icon={<SettingOutlined />}
                  aria-label={t('dna.federation.sqlConsole.page.options', '查询参数')} />
              }
              onExecute={() => submitWithParamCheck('query')}
              onRunScript={() => submitWithParamCheck('query', editorRef.current?.getAllSql())}
              onCancelExecution={() => void execution.cancelExecution()}
              onExplain={() => submitWithParamCheck('explain')}
              onExecutionModeChange={setExecutionMode}
              onSelectDataSource={metadata.selectDataSource}
              onDefaultSchemaChange={setDefaultSchema}
              onMaxRowsChange={setMaxRows}
              onOpenParams={openParamPrompt}
              onOpenTemplates={() => setTemplatesOpen(true)}
              onOpenHistory={() => setHistoryOpen(true)}
              onOpenActiveQueries={() => setActiveQueriesOpen(true)}
              onSaveArtifact={setSaveArtifactMode}
              onOptionsOpenChange={setOptionsOpen}
            />
            <Splitter orientation="vertical" className="dna-sql-editor-split">
              <Splitter.Panel defaultSize="44%" min={100}>
                <div className="dna-sql-editor">
                  <SqlEditor
                    ref={editorRef}
                    value={sql}
                    onChange={setSql}
                    completion={metadata.sqlCompletion}
                    serverDiagnostic={execution.executionError}
                    onFormat={() => void handleFormatSql()}
                    onRevealMetadata={metadata.handleRevealMetadata}
                    revealMetadataLabel={t('dna.federation.sqlConsole.page.completion.reveal', '在元数据树中定位')}
                    syntaxErrorMessage={t('dna.federation.sqlConsole.page.completion.syntaxError', 'SQL 语法错误')}
                    dark={token.colorBgContainer.toLowerCase() !== '#ffffff' && token.colorBgContainer !== '#fff'}
                    onExecute={() => submitWithParamCheck('query')}
                  />
                </div>
              </Splitter.Panel>
              <Splitter.Panel min={140}>
                <SqlOutputPane
                  t={t}
                  outputRef={outputRef}
                  executionError={execution.executionError}
                  onDismissError={execution.dismissError}
                  onJumpToPosition={(line, col, endLine, endCol) => {
                    editorRef.current?.revealPosition(line, col, endLine, endCol);
                  }}
                  loadingMode={execution.loadingMode}
                  statementProgress={execution.statementProgress}
                  activeExecutionId={execution.activeExecutionId}
                  cancelling={execution.cancelling}
                  onCancelExecution={() => void execution.cancelExecution()}
                  activeTabKey={execution.activeTabKey}
                  busy={busy}
                  executeMessage={execution.executeMessage}
                  executeType={execution.executeType}
                  explainResult={execution.explainResult}
                  gridHeight={gridHeight}
                  onExportLocal={exportLocalResults}
                  onExportServer={format => void exportServerResults(format)}
                  onPinResult={handlePinResult}
                  onRemovePinned={removePinned}
                  onSelectStatement={execution.selectStatementExecution}
                  onTabChange={execution.setActiveTabKey}
                  pinnedSnapshots={pinnedSnapshots}
                  queryResult={execution.queryResult}
                  resultRevision={execution.resultRevision}
                  selectedStatementKey={execution.selectedStatementKey}
                  statementExecutions={execution.statementExecutions}
                  updateResult={execution.updateResult}
                />
              </Splitter.Panel>
            </Splitter>
            <SqlConsoleStatusBar
              t={t}
              catalogCode={catalogCode}
              activeDataSource={metadata.activeDataSource}
              executionMode={executionMode}
              defaultSchema={defaultSchema}
              statementExecutions={execution.statementExecutions}
              queryResult={execution.queryResult}
              updateResult={execution.updateResult}
            />
          </div>
        </Splitter.Panel>
      </Splitter>

      <SqlConsoleDialogs
        t={t}
        templatesOpen={templatesOpen}
        onCloseTemplates={() => setTemplatesOpen(false)}
        onApplyTemplate={applyTemplate}
        historyOpen={historyOpen}
        onCloseHistory={() => setHistoryOpen(false)}
        onReplayHistory={handleReplayHistory}
        activeQueriesOpen={activeQueriesOpen}
        onCloseActiveQueries={() => setActiveQueriesOpen(false)}
        paramModal={paramModal}
        onChangeParamFields={nextFields => setParamModal(prev => ({...prev, fields: nextFields}))}
        onCancelParamModal={() => setParamModal(prev => ({...prev, open: false}))}
        onConfirmParamModal={confirmParamModal}
        saveArtifactMode={saveArtifactMode}
        activeCatalogId={metadata.activeDataSource?.id}
        catalogCode={catalogCode}
        saveArtifactSql={editorRef.current?.getExecutionSql() || sql}
        onCloseSaveArtifact={() => setSaveArtifactMode(null)}
        ddlModal={metadata.ddlModal}
        onCloseDdl={metadata.closeDdlModal}
        onInsertDdlSql={ddlText => editorRef.current?.appendStatement(ddlText)}
        renameTabState={renameTabState}
        onChangeRenameTitle={title => setRenameTabState(prev => (prev ? {...prev, title} : null))}
        onCancelRename={() => setRenameTabState(null)}
        onCommitRename={commitRenameTab}
        dangerModal={dangerModal}
        onCancelDanger={() => setDangerModal({open: false, sql: '', check: null, onConfirm: null})}
        onConfirmDanger={() => {
          const run = dangerModal.onConfirm;
          setDangerModal({open: false, sql: '', check: null, onConfirm: null});
          run?.();
        }}
      />
    </div>
  );
};

export default function SqlConsole() {
  const scope = useQueryScope();
  return <App key={JSON.stringify(scope)} />;
}
