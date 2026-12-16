import {request} from '@simplepoint/shared/api/client';
import {get, post, put} from '@simplepoint/shared/api/methods';
import type {
  ActivePortalBundleView,
  ClientType,
  CreatePortalCommand,
  PortalAudienceOrgOptionView,
  PortalCapabilitiesView,
  PortalDefinitionView,
  PortalNavigationView,
  PortalPagedResult,
  PortalParentDirectoryPage,
  PortalPersonalOverlayView,
  PortalPreviewCommand,
  PortalPreviewResultView,
  PortalRevisionView,
  PortalStatus,
  PortalSummaryView,
  PortalTemplateView,
  PortalWidgetDefinition,
  SavePersonalOverlayCommand,
  SavePortalNavigationCommand,
  UpdatePortalCommand,
} from './types';

const BASE = '/common/portal';

export function fetchPortalCapabilities(signal?: AbortSignal) {
  return get<PortalCapabilitiesView>(`${BASE}/capabilities`, undefined, {
    signal,
    notifyOnError: false,
  });
}

export function fetchActivePortal(
  options?: {client?: ClientType; portalId?: string; signal?: AbortSignal},
) {
  return get<ActivePortalBundleView>(
    `${BASE}/runtime/active`,
    {
      client: options?.client ?? 'WEB',
      ...(options?.portalId ? {portalId: options.portalId} : {}),
    },
    {signal: options?.signal, notifyOnError: false},
  );
}

export function fetchPortalView(
  portalId: string,
  options?: {client?: ClientType; signal?: AbortSignal},
) {
  return get<ActivePortalBundleView>(
    `${BASE}/runtime/view/${encodeURIComponent(portalId)}`,
    {client: options?.client ?? 'WEB'},
    {signal: options?.signal, notifyOnError: false},
  );
}

export function savePreferredPortal(
  preferredPortalId: string | null,
  client: ClientType = 'WEB',
  signal?: AbortSignal,
) {
  return put<ActivePortalBundleView>(
    `${BASE}/runtime/preference?client=${encodeURIComponent(client)}`,
    {preferredPortalId},
    {signal, notifyOnError: false},
  );
}

export function savePersonalPortalOverlay(
  portalId: string,
  command: SavePersonalOverlayCommand,
  signal?: AbortSignal,
) {
  return put<PortalPersonalOverlayView>(
    `${BASE}/runtime/overlays/${encodeURIComponent(portalId)}`,
    command,
    {signal, notifyOnError: false},
  );
}

export function resetPersonalPortalOverlay(portalId: string, signal?: AbortSignal) {
  return request<void>(`${BASE}/runtime/overlays/${encodeURIComponent(portalId)}`, {
    method: 'DELETE',
    signal,
    notifyOnError: false,
  });
}

export function fetchPortalWidgetCatalog(signal?: AbortSignal) {
  return get<PortalWidgetDefinition[]>(`${BASE}/widgets`, undefined, {signal, notifyOnError: false});
}

export function fetchPortalTemplates(signal?: AbortSignal) {
  return get<PortalTemplateView[]>(`${BASE}/templates`, undefined, {signal, notifyOnError: false});
}

export function fetchPortalAudienceOrganizations(signal?: AbortSignal) {
  return get<PortalAudienceOrgOptionView[]>(`${BASE}/audience/organizations`, undefined, {
    signal,
    notifyOnError: false,
  });
}

export function fetchPortalDefinitions(
  params?: {status?: PortalStatus; keyword?: string; page?: number; size?: number},
  signal?: AbortSignal,
) {
  return get<PortalPagedResult<PortalSummaryView>>(
    `${BASE}/definitions`,
    {
      page: params?.page ?? 0,
      size: params?.size ?? 50,
      ...(params?.status ? {status: params.status} : {}),
      ...(params?.keyword ? {keyword: params.keyword} : {}),
    },
    {signal, notifyOnError: false},
  );
}

export function fetchPortalDefinition(id: string, signal?: AbortSignal) {
  return get<PortalDefinitionView>(`${BASE}/definitions/${encodeURIComponent(id)}`, undefined, {
    signal,
    notifyOnError: false,
  });
}

export function createPortalDefinition(command: CreatePortalCommand, signal?: AbortSignal) {
  return post<PortalDefinitionView>(`${BASE}/definitions`, command, {signal, notifyOnError: false});
}

export function updatePortalDefinition(id: string, command: UpdatePortalCommand, signal?: AbortSignal) {
  return put<PortalDefinitionView>(`${BASE}/definitions/${encodeURIComponent(id)}`, command, {
    signal,
    notifyOnError: false,
  });
}

export function publishPortalDefinition(id: string, summary?: string, signal?: AbortSignal) {
  return post<PortalDefinitionView>(
    `${BASE}/definitions/${encodeURIComponent(id)}/publish`,
    summary ? {summary} : {},
    {signal, notifyOnError: false},
  );
}

export function fetchPortalRevisions(id: string, signal?: AbortSignal) {
  return get<PortalRevisionView[]>(`${BASE}/definitions/${encodeURIComponent(id)}/revisions`, undefined, {
    signal,
    notifyOnError: false,
  });
}

export function rollbackPortalRevision(
  id: string,
  revisionId: string,
  publish = false,
  signal?: AbortSignal,
) {
  return post<PortalDefinitionView>(
    `${BASE}/definitions/${encodeURIComponent(id)}/revisions/${encodeURIComponent(revisionId)}/rollback?publish=${publish ? 'true' : 'false'}`,
    {},
    {signal, notifyOnError: false},
  );
}

export function previewPortalDefinition(
  id: string,
  command: PortalPreviewCommand,
  signal?: AbortSignal,
) {
  return post<PortalPreviewResultView>(
    `${BASE}/definitions/${encodeURIComponent(id)}/preview`,
    command,
    {signal, notifyOnError: false},
  );
}

export interface UploadedPortalObjectView {
  id: string;
  originalFileName?: string;
  contentType?: string;
  contentLength?: number;
}

export function uploadPortalStorageFile(file: File, signal?: AbortSignal) {
  const formData = new FormData();
  formData.append('file', file);
  return request<UploadedPortalObjectView>('/common/object-storage/upload', {
    method: 'POST',
    body: formData,
    signal,
    notifyOnError: false,
  });
}

export function archivePortalDefinition(id: string, signal?: AbortSignal) {
  return post<PortalDefinitionView>(`${BASE}/definitions/${encodeURIComponent(id)}/archive`, {}, {
    signal,
    notifyOnError: false,
  });
}

export function duplicatePortalDefinition(id: string, signal?: AbortSignal) {
  return post<PortalDefinitionView>(`${BASE}/definitions/${encodeURIComponent(id)}/duplicate`, {}, {
    signal,
    notifyOnError: false,
  });
}

export function deletePortalDefinition(id: string, signal?: AbortSignal) {
  return request<void>(`${BASE}/definitions/${encodeURIComponent(id)}`, {
    method: 'DELETE',
    signal,
    notifyOnError: false,
  });
}

export function fetchPortalNavigation(signal?: AbortSignal) {
  return get<PortalNavigationView>(`${BASE}/navigation`, undefined, {
    signal,
    notifyOnError: false,
  });
}

export function savePortalNavigation(command: SavePortalNavigationCommand, signal?: AbortSignal) {
  return put<PortalNavigationView>(`${BASE}/navigation`, command, {
    signal,
    notifyOnError: false,
  });
}

export function searchPortalParentDirectories(
  params?: {keyword?: string; offset?: number; limit?: number},
  signal?: AbortSignal,
) {
  return get<PortalParentDirectoryPage>(
    `${BASE}/navigation/directories`,
    {
      ...(params?.keyword ? {keyword: params.keyword} : {}),
      offset: params?.offset ?? 0,
      limit: params?.limit ?? 50,
    },
    {signal, notifyOnError: false},
  );
}
