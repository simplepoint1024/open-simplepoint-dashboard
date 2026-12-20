import {request, type QueryParams} from '@simplepoint/shared/api/client';
import {get, post, put} from '@simplepoint/shared/api/methods';
import type {RawPage} from '@simplepoint/shared/types/request';
import {contextPath} from '@/services';

export type DirectoryConnectorType = 'WECOM' | 'DINGTALK' | 'FEISHU' | 'LDAP';
export type DirectorySyncMode = 'DRY_RUN' | 'MERGE_EXTERNAL_CONTACTS';
export type DirectorySyncStatus = 'SUCCEEDED' | 'FAILED';

export interface DirectoryConnectorCapabilitiesView {
  scopeType: string;
  tenantId?: string | null;
  canView: boolean;
  canManage: boolean;
  supportedTypes: DirectoryConnectorType[];
}

export interface DirectoryConnectorView {
  id: string;
  code: string;
  name: string;
  connectorType: DirectoryConnectorType;
  endpointUrl?: string | null;
  corpOrTenantId?: string | null;
  appKeyOrBindDn?: string | null;
  secretConfigured: boolean;
  secretPreview?: string | null;
  baseDn?: string | null;
  userFilter?: string | null;
  deptFilter?: string | null;
  fieldMappingJson?: string | null;
  syncMode: DirectorySyncMode;
  enabled: boolean;
  lastSyncStatus?: DirectorySyncStatus | null;
  lastSyncAt?: string | null;
  lastSyncSummary?: string | null;
  createdAt: string;
  updatedAt?: string | null;
}

export interface DirectoryConnectorInput {
  code: string;
  name: string;
  connectorType: DirectoryConnectorType;
  endpointUrl?: string | null;
  corpOrTenantId?: string | null;
  appKeyOrBindDn?: string | null;
  secret?: string | null;
  baseDn?: string | null;
  userFilter?: string | null;
  deptFilter?: string | null;
  fieldMappingJson?: string | null;
  syncMode?: DirectorySyncMode;
  enabled?: boolean;
}

export interface DirectoryConnectionTestResult {
  connectorId: string;
  connectorType: DirectoryConnectorType;
  reachable: boolean;
  latencyMillis: number;
  departmentsSampled: number;
  usersSampled: number;
  message: string;
  testedAt: string;
}

export interface DirectorySyncDiffItem {
  action: string;
  externalKey: string;
  name: string;
  department?: string | null;
  phone?: string | null;
  email?: string | null;
  changedFields: string[];
}

export interface DirectorySyncExecutionView {
  logId: string;
  connectorId: string;
  connectorType: DirectoryConnectorType;
  mode: DirectorySyncMode;
  status: DirectorySyncStatus;
  departmentsFetched: number;
  usersFetched: number;
  createdCount: number;
  updatedCount: number;
  skippedCount: number;
  diffPreview: DirectorySyncDiffItem[];
  errorMessage?: string | null;
  startedAt: string;
  finishedAt?: string | null;
}

export interface DirectorySyncLogView {
  id: string;
  connectorId: string;
  connectorType: DirectoryConnectorType;
  mode: DirectorySyncMode;
  status: DirectorySyncStatus;
  departmentsFetched: number;
  usersFetched: number;
  createdCount: number;
  updatedCount: number;
  skippedCount: number;
  diffPreviewJson?: string | null;
  errorMessage?: string | null;
  startedAt: string;
  finishedAt?: string | null;
  operatorId?: string | null;
}

const baseUrl = `${contextPath}/contacts/connectors`;

export const DIRECTORY_SYNC_CONNECTORS_PAGE_URL = `${baseUrl}/page`;
export const DIRECTORY_SYNC_LOGS_PAGE_URL = `${baseUrl}/logs/page`;

export const directorySyncApi = {
  capabilities: (signal?: AbortSignal) =>
    get<DirectoryConnectorCapabilitiesView>(`${baseUrl}/capabilities`, undefined, {signal}),

  getConnector: (id: string, signal?: AbortSignal) =>
    get<DirectoryConnectorView>(`${baseUrl}/${encodeURIComponent(id)}`, undefined, {signal}),

  createConnector: (payload: DirectoryConnectorInput, signal?: AbortSignal) =>
    post<DirectoryConnectorView>(baseUrl, payload, {signal}),

  updateConnector: (id: string, payload: DirectoryConnectorInput, signal?: AbortSignal) =>
    put<DirectoryConnectorView>(`${baseUrl}/${encodeURIComponent(id)}`, payload, {signal}),

  deleteConnector: (id: string, signal?: AbortSignal) =>
    request<void>(`${baseUrl}/${encodeURIComponent(id)}`, {method: 'DELETE', signal}),

  testConnection: (id: string, signal?: AbortSignal) =>
    post<DirectoryConnectionTestResult>(`${baseUrl}/${encodeURIComponent(id)}/test`, undefined, {signal}),

  previewSync: (id: string, signal?: AbortSignal) =>
    post<DirectorySyncExecutionView>(`${baseUrl}/${encodeURIComponent(id)}/preview`, undefined, {signal}),

  executeSync: (id: string, signal?: AbortSignal) =>
    post<DirectorySyncExecutionView>(`${baseUrl}/${encodeURIComponent(id)}/sync`, undefined, {signal}),

  logsPage: (params: QueryParams, signal?: AbortSignal) =>
    get<RawPage<DirectorySyncLogView>>(DIRECTORY_SYNC_LOGS_PAGE_URL, params, {signal}),

  connectorLogsPage: (id: string, params: QueryParams, signal?: AbortSignal) =>
    get<RawPage<DirectorySyncLogView>>(`${baseUrl}/${encodeURIComponent(id)}/logs/page`, params, {signal}),
};
