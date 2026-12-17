import {request} from '@simplepoint/shared/api/client';
import {get, post, put} from '@simplepoint/shared/api/methods';
import type {ScheduleRuleValue} from '@simplepoint/components/FormComponents/ScheduleRule/model';

export type SchedulerScope = 'PLATFORM' | 'TENANT';
export type ScheduledJobHandlerType = 'APP_FORM_CALLBACK' | 'NOTIFICATION_DISPATCH' | 'PLATFORM_BUILTIN';
export type ScheduledJobStatus = 'ACTIVE' | 'PAUSED' | 'COMPLETED' | 'CANCELLED' | 'CIRCUIT_OPEN';
export type ExecutionStatus = 'RUNNING' | 'SUCCEEDED' | 'FAILED' | 'SKIPPED' | 'RETRYING';

export type SchedulerCapabilities = {
  scope: SchedulerScope;
  tenantId?: string | null;
  canView: boolean;
  canCreate: boolean;
  canEdit: boolean;
  canDelete: boolean;
  canControl: boolean;
  canViewExecutions: boolean;
};

export type ScheduledJobView = {
  id: string;
  scope: SchedulerScope;
  tenantId?: string | null;
  code: string;
  name: string;
  description?: string | null;
  sourceModule: string;
  businessKey?: string | null;
  sourceRecordId?: string | null;
  handlerType: ScheduledJobHandlerType;
  payload: Record<string, unknown>;
  schedule: ScheduleRuleValue;
  maxRetries: number;
  retryBackoffSeconds: number;
  circuitBreakerThreshold: number;
  consecutiveFailures: number;
  status: ScheduledJobStatus;
  nextFireAt?: string | null;
  lastFireAt?: string | null;
  lastStatus?: ExecutionStatus | null;
  lastError?: string | null;
  createdBy?: string | null;
  createdAt?: string | null;
  updatedAt?: string | null;
};

export type ScheduledJobCommand = {
  code: string;
  name: string;
  description?: string | null;
  handlerType: ScheduledJobHandlerType;
  payload: Record<string, unknown>;
  schedule: ScheduleRuleValue;
  maxRetries?: number;
  retryBackoffSeconds?: number;
  circuitBreakerThreshold?: number;
  enabled?: boolean;
};

export type ScheduledJobExecutionView = {
  id: string;
  jobId: string;
  scope: SchedulerScope;
  tenantId?: string | null;
  jobName: string;
  handlerType: ScheduledJobHandlerType;
  triggerType: string;
  scheduledAt?: string | null;
  startedAt?: string | null;
  finishedAt?: string | null;
  durationMs?: number | null;
  attempt: number;
  status: ExecutionStatus;
  resultSummary?: string | null;
  errorMessage?: string | null;
  executorNode?: string | null;
  triggeredBy?: string | null;
};

export type PageSlice<T> = {
  content?: T[];
  totalElements?: number;
  page?: {
    totalElements?: number;
    size?: number;
    number?: number;
    totalPages?: number;
  };
};

export function pageTotal<T>(data?: PageSlice<T>): number {
  return data?.page?.totalElements ?? data?.totalElements ?? data?.content?.length ?? 0;
}

export type SchedulerQueryParams = Record<string, string | number | string[] | undefined>;

export const schedulerApi = {
  capabilities: (signal?: AbortSignal) =>
    get<SchedulerCapabilities>('/scheduler/jobs/capabilities', undefined, {signal}),
  list: (params: SchedulerQueryParams, signal?: AbortSignal) =>
    get<PageSlice<ScheduledJobView>>('/scheduler/jobs', params, {signal}),
  get: (id: string, signal?: AbortSignal) =>
    get<ScheduledJobView>(`/scheduler/jobs/${encodeURIComponent(id)}`, undefined, {signal}),
  create: (command: ScheduledJobCommand, signal?: AbortSignal) =>
    post<ScheduledJobView>('/scheduler/jobs', command, {signal}),
  update: (id: string, command: ScheduledJobCommand, signal?: AbortSignal) =>
    put<ScheduledJobView>(`/scheduler/jobs/${encodeURIComponent(id)}`, command, {signal}),
  remove: (id: string, signal?: AbortSignal) =>
    request<{deleted: boolean; id: string}>(`/scheduler/jobs/${encodeURIComponent(id)}`, {method: 'DELETE', signal}),
  pause: (id: string, signal?: AbortSignal) =>
    post<ScheduledJobView>(`/scheduler/jobs/${encodeURIComponent(id)}/pause`, undefined, {signal}),
  resume: (id: string, signal?: AbortSignal) =>
    post<ScheduledJobView>(`/scheduler/jobs/${encodeURIComponent(id)}/resume`, undefined, {signal}),
  triggerNow: (id: string, signal?: AbortSignal) =>
    post<ScheduledJobView>(`/scheduler/jobs/${encodeURIComponent(id)}/trigger`, undefined, {signal}),
  executions: (id: string, params: SchedulerQueryParams, signal?: AbortSignal) =>
    get<PageSlice<ScheduledJobExecutionView>>(
      `/scheduler/jobs/${encodeURIComponent(id)}/executions`,
      params,
      {signal},
    ),
};
