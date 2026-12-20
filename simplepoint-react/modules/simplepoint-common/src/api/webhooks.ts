import {request, type QueryParams} from '@simplepoint/shared/api/client';
import {get, post, put} from '@simplepoint/shared/api/methods';
import type {RawPage} from '@simplepoint/shared/types/request';
import {contextPath} from '@/services';

export type WebhookScopeType = 'PLATFORM' | 'TENANT';
export type WebhookDeliveryStatus = 'SUCCEEDED' | 'FAILED' | 'DEAD';

export interface WebhookCapabilitiesView {
  scopeType: string;
  tenantId?: string | null;
  canView: boolean;
  canManage: boolean;
  supportedEventTypes: string[];
}

export interface WebhookSubscriptionView {
  id: string;
  scopeType: WebhookScopeType;
  tenantId?: string | null;
  code: string;
  name: string;
  targetUrl: string;
  signingSecretConfigured: boolean;
  signingSecretPreview?: string | null;
  eventTypes: string[];
  customHeaders: Record<string, string>;
  timeoutMillis: number;
  maxRetries: number;
  enabled: boolean;
  lastStatus?: string | null;
  lastDeliveredAt?: string | null;
  createdAt: string;
  updatedAt?: string | null;
}

export interface WebhookSubscriptionInput {
  code: string;
  name: string;
  targetUrl: string;
  signingSecret?: string | null;
  eventTypes: string[];
  customHeaders?: Record<string, string> | null;
  timeoutMillis?: number;
  maxRetries?: number;
  enabled?: boolean;
}

export interface WebhookDeliveryView {
  id: string;
  webhookId: string;
  tenantId?: string | null;
  eventType: string;
  eventId: string;
  targetUrl: string;
  requestPayloadJson?: string | null;
  signatureHeader?: string | null;
  httpStatus?: number | null;
  responseExcerpt?: string | null;
  attemptCount: number;
  status: WebhookDeliveryStatus;
  errorMessage?: string | null;
  durationMillis?: number | null;
  deliveredAt?: string | null;
  createdAt: string;
}

const baseUrl = `${contextPath}/notification/webhooks`;

export const WEBHOOKS_PAGE_URL = `${baseUrl}/page`;
export const WEBHOOK_DELIVERIES_PAGE_URL = `${baseUrl}/deliveries/page`;

export const webhooksApi = {
  capabilities: (signal?: AbortSignal) => get<WebhookCapabilitiesView>(`${baseUrl}/capabilities`, undefined, {signal}),

  getSubscription: (id: string, signal?: AbortSignal) =>
    get<WebhookSubscriptionView>(`${baseUrl}/${encodeURIComponent(id)}`, undefined, {signal}),

  createSubscription: (payload: WebhookSubscriptionInput, signal?: AbortSignal) =>
    post<WebhookSubscriptionView>(baseUrl, payload, {signal}),

  updateSubscription: (id: string, payload: WebhookSubscriptionInput, signal?: AbortSignal) =>
    put<WebhookSubscriptionView>(`${baseUrl}/${encodeURIComponent(id)}`, payload, {signal}),

  deleteSubscription: (id: string, signal?: AbortSignal) =>
    request<void>(`${baseUrl}/${encodeURIComponent(id)}`, {method: 'DELETE', signal}),

  testPing: (id: string, signal?: AbortSignal) =>
    post<WebhookDeliveryView>(`${baseUrl}/${encodeURIComponent(id)}/test-ping`, undefined, {signal}),

  deliveriesPage: (params: QueryParams, signal?: AbortSignal) =>
    get<RawPage<WebhookDeliveryView>>(WEBHOOK_DELIVERIES_PAGE_URL, params, {signal}),

  subscriptionDeliveriesPage: (id: string, params: QueryParams, signal?: AbortSignal) =>
    get<RawPage<WebhookDeliveryView>>(`${baseUrl}/${encodeURIComponent(id)}/deliveries/page`, params, {signal}),

  replayDelivery: (deliveryId: string, signal?: AbortSignal) =>
    post<WebhookDeliveryView>(`${baseUrl}/deliveries/${encodeURIComponent(deliveryId)}/replay`, undefined, {signal}),
};
