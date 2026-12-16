import type {SqlTemplateStructure} from './sqlConsoleUtils';
import type {MetadataPathSegment} from '../metadataTree';
import type {SqlDiagnosticError} from '../shared';

export type SqlExecutionMode = 'FEDERATION' | 'NATIVE';

export type ExportFormat = 'CSV' | 'JSON' | 'SQL' | 'XLSX';

export type JdbcDataSourceOption = {
  id: string;
  code?: string;
  name?: string;
  enabled?: boolean;
  driverName?: string;
  databaseProductName?: string;
  environment?: string;
  readOnly?: boolean;
};

export type SqlExplainResult = {
  catalogCode: string;
  policyCode: string;
  maxRows: number;
  timeoutMs: number;
  allowCrossSourceJoin: boolean;
  crossSourceJoin: boolean;
  dataSources: string[];
  planText: string;
  pushedSqls: string[];
  pushdownSummary?: string;
  schemaCacheHit: boolean;
  schemaAssemblyTimeMs: number;
  mountedDataSourceCount: number;
  pushedDownOperators?: string[];
  platformJoin?: boolean;
};

export type SqlColumn = {
  name: string;
  typeName?: string | null;
  jdbcType?: number | null;
};

export type SqlQueryResult = SqlExplainResult & {
  columns: SqlColumn[];
  rows: unknown[][];
  truncated: boolean;
  returnedRows: number;
  executionTimeMs: number;
};

export type SqlUpdateResult = {
  catalogCode: string;
  dataSourceCode: string;
  affectedRows: number;
  executionTimeMs: number;
  pushedSql?: string | null;
};

export type SqlExecuteResult = {
  type: 'QUERY' | 'DML' | 'DDL' | 'FLUSH_CACHE' | string;
  queryResult?: SqlQueryResult | null;
  updateResult?: SqlUpdateResult | null;
  message?: string | null;
};

export type SqlConsolePayload = {
  catalogCode?: string;
  sql: string;
  defaultSchema?: string;
  maxRows?: number;
  parameters?: unknown[];
  executionMode?: SqlExecutionMode;
  executionId?: string;
  namedParameters?: Record<string, unknown>;
};

export type BuildSqlConsolePayloadOptions = {
  allowGlobalFlush?: boolean;
  catalogCode?: string;
  executionSql?: string;
  executionMode?: SqlExecutionMode;
  ignoreParameters?: boolean;
  parameters?: unknown[];
  namedParameters?: Record<string, unknown>;
  skipDangerCheck?: boolean;
};

export type MetadataIndexDefinition = {
  name: string;
  unique?: boolean;
  type?: string;
  columns?: string[];
};

export type MetadataTableStructure = SqlTemplateStructure & {
  tablePath?: MetadataPathSegment[];
  dialectCode?: string;
  dialectName?: string;
  indexes?: MetadataIndexDefinition[];
  remarks?: string | null;
};

export type MetadataDdlResult = {
  dialectCode?: string;
  dialectName?: string;
  objectType?: string;
  ddl: string;
};

export type MetadataSearchHit = {
  type: string;
  name: string;
  parentPath?: string;
  path: MetadataPathSegment[];
  remarks?: string | null;
};

export type MetadataTableTarget = {
  catalogCode: string;
  path: string[];
};

export type ResultRow = {
  key: number;
  values: unknown[];
};

export type StatementExecutionStatus = 'PENDING' | 'RUNNING' | 'SUCCESS' | 'FAILED' | 'SKIPPED';

export type StatementExecutionRecord = {
  key: number;
  sequence: number;
  sql: string;
  status: StatementExecutionStatus;
  type?: SqlExecuteResult['type'];
  durationMs?: number;
  summary?: string;
  error?: string;
  diagnostic?: SqlDiagnosticError | null;
  result?: SqlExecuteResult;
};

export type ActiveSqlExecution = {
  executionId: string;
  catalogCode?: string;
  executionMode?: SqlExecutionMode | string;
  sqlPreview?: string;
  ownerUserId?: string;
  startedAt?: string;
  elapsedMs?: number;
  cancelled?: boolean;
};

export type SqlHistoryItem = {
  id: string;
  catalogCode?: string;
  status?: string;
  queryText?: string;
  resultRows?: number;
  executionTimeMs?: number;
  errorMessage?: string;
  executedAt?: string;
};

export type QueryTemplateRecord = {
  id: string;
  code?: string;
  name?: string;
  catalogId?: string;
  catalogCode?: string;
  catalogName?: string;
  sql?: string;
  description?: string;
  isPublic?: boolean;
  enabled?: boolean;
  tags?: string;
};

export type SqlWorksheetTab = {
  id: string;
  title: string;
  sql: string;
  catalogCode?: string;
  defaultSchema: string;
  executionMode: SqlExecutionMode;
  maxRows: number | null;
  parametersText: string;
};

export type PinnedResultSnapshot = {
  id: string;
  title: string;
  pinnedAt: string;
  sqlPreview: string;
  result: SqlQueryResult;
};

export type ResultTabKey = 'analysis' | 'chart' | 'pinned' | 'plan' | 'pushedSql' | 'result';
