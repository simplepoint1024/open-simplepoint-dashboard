import {isHttpError} from '@simplepoint/shared/api/client';
import {get, post} from '@simplepoint/shared/api/methods';
import {workflowApi} from '@simplepoint/shared/workflow/api';
import type React from 'react';

export type MobileTabKey = 'home' | 'approvals' | 'attendance' | 'content' | 'ai';

export interface MobileApprovalTask {
  id: string;
  taskId: string;
  processInstanceId: string;
  title: string;
  definitionName: string;
  taskName?: string;
  starterName?: string;
  assigneeName?: string;
  outcome?: string;
  instanceStatus?: string;
  createdAt?: string;
  dueAt?: string;
  priority?: number;
  claimable: boolean;
  actionable: boolean;
}

export type PunchType = 'CHECK_IN' | 'CHECK_OUT';
export type PunchResultStatus = 'NORMAL' | 'LATE' | 'EARLY_LEAVE' | 'OUTSIDE_FIELD' | 'SUSPECTED_MOCK';

export interface MobilePunchRecord {
  id: string;
  workDate: string;
  punchType: PunchType;
  status: PunchResultStatus;
  punchedAt: string;
  latitude?: number | null;
  longitude?: number | null;
  distanceMeters?: number | null;
  matchedSiteName?: string | null;
  matchedWifiSsid?: string | null;
  address?: string | null;
  fieldWork: boolean;
  fieldWorkReason?: string | null;
}

export interface MobileTodayAttendance {
  workDate: string;
  serverNow: string;
  dayType: string;
  group?: {
    id: string;
    name: string;
    shiftStartTime: string;
    shiftEndTime: string;
    allowFieldWork: boolean;
    requireFieldWorkPhoto: boolean;
  } | null;
  effectiveShift?: {
    id: string;
    name: string;
    startTime: string;
    endTime: string;
  } | null;
  checkIn?: MobilePunchRecord | null;
  checkOut?: MobilePunchRecord | null;
  punches: MobilePunchRecord[];
}

export interface MobilePunchPayload {
  idempotencyKey: string;
  nonce: string;
  punchType: PunchType;
  latitude?: number | null;
  longitude?: number | null;
  accuracyMeters?: number | null;
  coordinateSystem?: 'WGS84' | 'GCJ02';
  fieldWork?: boolean;
  fieldWorkReason?: string | null;
  deviceId?: string;
}

export type MobileContentKind = 'announcement' | 'policy';

export interface MobileContentItem {
  id: string;
  kind: MobileContentKind;
  code?: string;
  title: string;
  summary?: string | null;
  contentMarkdown: string;
  category?: string;
  priority?: string;
  versionLabel?: string;
  status: string;
  pinned?: boolean;
  requireAck: boolean;
  currentUserAcknowledged: boolean;
  currentUserAcknowledgedAt?: string | null;
  publishedByName?: string | null;
  issuingDepartmentName?: string | null;
  publishAt?: string | null;
  effectiveDate?: string | null;
  createdAt?: string | null;
}

export function isEnglishLocale(locale?: string): boolean {
  return (locale ?? '').toLowerCase().startsWith('en');
}

export function onKeyActivate(handler: () => void): React.KeyboardEventHandler {
  return event => {
    if (event.key === 'Enter' || event.key === ' ') {
      event.preventDefault();
      handler();
    }
  };
}

function asRecord(value: unknown): Record<string, unknown> | null {
  return value && typeof value === 'object' && !Array.isArray(value) ? (value as Record<string, unknown>) : null;
}

function asString(value: unknown): string | undefined {
  return typeof value === 'string' && value.trim().length > 0 ? value.trim() : undefined;
}

function unwrapData(payload: unknown): unknown {
  const obj = asRecord(payload);
  if (obj && 'data' in obj && obj.data !== undefined && !('content' in obj)) {
    return obj.data;
  }
  return payload;
}

function extractRecords(payload: unknown): Record<string, unknown>[] {
  const unwrapped = unwrapData(payload);
  if (Array.isArray(unwrapped)) {
    return unwrapped.map(asRecord).filter((item): item is Record<string, unknown> => item !== null);
  }
  const obj = asRecord(unwrapped);
  if (!obj) return [];
  const list = obj.content ?? obj.items ?? obj.records ?? obj.results;
  if (Array.isArray(list)) {
    return list.map(asRecord).filter((item): item is Record<string, unknown> => item !== null);
  }
  return [];
}

function extractTotal(payload: unknown, fallbackLength: number): number {
  const unwrapped = unwrapData(payload);
  const obj = asRecord(unwrapped);
  if (obj && typeof obj.totalElements === 'number') return obj.totalElements;
  if (obj && typeof obj.total === 'number') return obj.total;
  return fallbackLength;
}

function mapApprovalTask(rec: Record<string, unknown>, idx: number): MobileApprovalTask | null {
  const taskId = asString(rec.taskId) ?? asString(rec.id);
  if (!taskId) return null;
  const title = asString(rec.title) ?? asString(rec.instanceTitle) ?? asString(rec.name) ?? taskId;
  return {
    id: asString(rec.id) ?? taskId,
    taskId,
    processInstanceId: asString(rec.processInstanceId) ?? `inst-${idx}`,
    title,
    definitionName: asString(rec.definitionName) ?? asString(rec.definitionKey) ?? '',
    taskName: asString(rec.taskName) ?? asString(rec.name),
    starterName: asString(rec.starterName),
    assigneeName: asString(rec.assigneeName) ?? asString(rec.assignee),
    outcome: asString(rec.outcome),
    instanceStatus: asString(rec.instanceStatus) ?? 'RUNNING',
    createdAt: asString(rec.createdAt),
    dueAt: asString(rec.dueAt),
    priority: typeof rec.priority === 'number' ? rec.priority : undefined,
    claimable: rec.claimable === true,
    actionable: rec.actionable !== false,
  };
}

/**
 * Fetches pending approvals from the canonical workflow inbox endpoint `/workflow/inbox/pending`.
 */
export async function fetchMobileApprovals(
  size = 20,
  signal?: AbortSignal,
): Promise<{items: MobileApprovalTask[]; total: number; forbidden?: boolean}> {
  try {
    const payload = await get<unknown>('/workflow/inbox/pending', {page: 0, size}, {notifyOnError: false, signal});
    const records = extractRecords(payload);
    const items = records
      .map((rec, idx) => mapApprovalTask(rec, idx))
      .filter((item): item is MobileApprovalTask => item !== null);
    return {items, total: extractTotal(payload, items.length)};
  } catch (error) {
    if (signal?.aborted) throw error;
    if (isHttpError(error) && error.status === 403) {
      return {items: [], total: 0, forbidden: true};
    }
    if (isHttpError(error) && (error.status === 404 || error.status === 405)) {
      return {items: [], total: 0};
    }
    throw error;
  }
}

export async function claimMobileApproval(taskId: string, signal?: AbortSignal): Promise<void> {
  await workflowApi.claim(taskId, signal);
}

export async function approveMobileTask(taskId: string, comment?: string, signal?: AbortSignal): Promise<void> {
  await workflowApi.complete(
    taskId,
    {
      comment: comment?.trim() || undefined,
      variables: {},
      idempotencyKey: `mobile-complete:${taskId}`,
    },
    signal,
  );
}

export async function rejectMobileTask(taskId: string, reason: string, signal?: AbortSignal): Promise<void> {
  await workflowApi.reject(taskId, reason.trim() || '移动端审批驳回', signal);
}

export async function fetchTodayAttendance(signal?: AbortSignal): Promise<MobileTodayAttendance | null> {
  try {
    const payload = await get<unknown>('/common/attendance/today', undefined, {notifyOnError: false, signal});
    const data = unwrapData(payload);
    const obj = asRecord(data);
    if (!obj || typeof obj.workDate !== 'string') return null;
    return data as MobileTodayAttendance;
  } catch (error) {
    if (signal?.aborted) throw error;
    if (isHttpError(error) && (error.status === 403 || error.status === 404)) {
      return null;
    }
    throw error;
  }
}

export async function submitAttendancePunch(
  payload: MobilePunchPayload,
  signal?: AbortSignal,
): Promise<MobilePunchRecord> {
  try {
    const res = await post<unknown>('/common/attendance/punch', payload, {notifyOnError: false, signal});
    return unwrapData(res) as MobilePunchRecord;
  } catch (error) {
    if (signal?.aborted) throw error;
    if (isHttpError(error) && (error.status === 404 || error.status === 405)) {
      const fallback = await post<unknown>('/common/attendance/punches', payload, {notifyOnError: false, signal});
      return unwrapData(fallback) as MobilePunchRecord;
    }
    throw error;
  }
}

function mapContentItem(rec: Record<string, unknown>, kind: MobileContentKind): MobileContentItem | null {
  const id = asString(rec.id);
  const title = asString(rec.title);
  if (!id || !title) return null;
  return {
    id,
    kind,
    code: asString(rec.code) ?? asString(rec.documentNumber),
    title,
    summary: asString(rec.summary) ?? null,
    contentMarkdown: typeof rec.contentMarkdown === 'string' ? rec.contentMarkdown : '',
    category: asString(rec.category),
    priority: asString(rec.priority),
    versionLabel: asString(rec.versionLabel),
    status: asString(rec.status) ?? (kind === 'policy' ? 'EFFECTIVE' : 'PUBLISHED'),
    pinned: rec.pinned === true,
    requireAck: rec.requireAck === true,
    currentUserAcknowledged: rec.currentUserAcknowledged === true,
    currentUserAcknowledgedAt: asString(rec.currentUserAcknowledgedAt) ?? null,
    publishedByName: asString(rec.publishedByName) ?? null,
    issuingDepartmentName: asString(rec.issuingDepartmentName) ?? null,
    publishAt: asString(rec.publishAt) ?? asString(rec.publishedAt) ?? null,
    effectiveDate: asString(rec.effectiveDate) ?? null,
    createdAt: asString(rec.createdAt) ?? null,
  };
}

async function fetchFeedList(
  primaryUrl: string,
  fallbackUrl: string,
  kind: MobileContentKind,
  limit: number,
  signal?: AbortSignal,
): Promise<MobileContentItem[]> {
  try {
    const res = await get<unknown>(primaryUrl, {limit}, {notifyOnError: false, signal});
    return extractRecords(res)
      .map(rec => mapContentItem(rec, kind))
      .filter((item): item is MobileContentItem => item !== null);
  } catch (error) {
    if (signal?.aborted) throw error;
    if (isHttpError(error) && error.status === 403) return [];
  }

  try {
    const res = await get<unknown>(fallbackUrl, {page: 0, size: limit}, {notifyOnError: false, signal});
    return extractRecords(res)
      .map(rec => mapContentItem(rec, kind))
      .filter((item): item is MobileContentItem => item !== null);
  } catch {
    // Ignore unavailable content endpoints so other mobile tabs remain usable.
    return [];
  }
}

export async function fetchMobileContentFeed(limit = 20, signal?: AbortSignal): Promise<MobileContentItem[]> {
  const [announcements, policies] = await Promise.all([
    fetchFeedList(
      '/common/content/portal-feed/announcements',
      '/common/content/announcements',
      'announcement',
      limit,
      signal,
    ),
    fetchFeedList('/common/content/portal-feed/policies', '/common/content/policies', 'policy', limit, signal),
  ]);

  const combined = [...announcements, ...policies];
  combined.sort((a, b) => {
    if (Boolean(a.pinned) !== Boolean(b.pinned)) return a.pinned ? -1 : 1;
    const timeA = Date.parse(a.publishAt ?? a.createdAt ?? '') || 0;
    const timeB = Date.parse(b.publishAt ?? b.createdAt ?? '') || 0;
    return timeB - timeA;
  });
  return combined;
}

export async function fetchMobileContentDetail(
  kind: MobileContentKind,
  id: string,
  signal?: AbortSignal,
): Promise<MobileContentItem | null> {
  const base = kind === 'announcement' ? '/common/content/announcements' : '/common/content/policies';
  const res = await get<unknown>(`${base}/${encodeURIComponent(id)}`, undefined, {notifyOnError: false, signal});
  const rec = asRecord(unwrapData(res));
  return rec ? mapContentItem(rec, kind) : null;
}

export async function acknowledgeMobileContent(
  kind: MobileContentKind,
  id: string,
  remark?: string,
  signal?: AbortSignal,
): Promise<MobileContentItem | null> {
  const base = kind === 'announcement' ? '/common/content/announcements' : '/common/content/policies';
  const payload = remark?.trim() ? {remark: remark.trim()} : {};
  try {
    const res = await post<unknown>(`${base}/${encodeURIComponent(id)}/ack`, payload, {notifyOnError: false, signal});
    const rec = asRecord(unwrapData(res));
    return rec ? mapContentItem(rec, kind) : null;
  } catch (error) {
    if (signal?.aborted) throw error;
    if (isHttpError(error) && (error.status === 404 || error.status === 405)) {
      const res = await post<unknown>(`${base}/${encodeURIComponent(id)}/acknowledge`, payload, {
        notifyOnError: false,
        signal,
      });
      const rec = asRecord(unwrapData(res));
      return rec ? mapContentItem(rec, kind) : null;
    }
    throw error;
  }
}

export function createClientIdempotencyKey(prefix: string): string {
  const random =
    typeof crypto !== 'undefined' && typeof crypto.randomUUID === 'function'
      ? crypto.randomUUID()
      : `${Date.now()}-${Math.random().toString(36).slice(2, 10)}`;
  return `${prefix}:${random}`;
}
