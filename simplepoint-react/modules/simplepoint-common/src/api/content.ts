import {request} from '@simplepoint/shared/api/client';
import {get, post, put} from '@simplepoint/shared/api/methods';

export interface ContentCapabilitiesView {
  scopeType: string;
  tenantId?: string | null;
  canCreate: boolean;
  canEdit: boolean;
  canPublish: boolean;
  canManage: boolean;
  canDelete: boolean;
  canAcknowledge: boolean;
  canComment: boolean;
}

export interface ContentAttachmentItem {
  fileName: string;
  url: string;
  storageObjectId?: string | null;
  mimeType?: string | null;
  fileSize?: number | null;
}

export interface AnnouncementView {
  id: string;
  scopeType: string;
  tenantId?: string | null;
  code: string;
  title: string;
  summary?: string | null;
  contentMarkdown: string;
  category: string;
  priority: string;
  status: string;
  audienceType: string;
  audienceIds: string[];
  pinned: boolean;
  popupOnLogin: boolean;
  requireAck: boolean;
  ackProgressLabel: string;
  attachments: ContentAttachmentItem[];
  workflowDefinitionKey?: string | null;
  workflowInstanceId?: string | null;
  publishedByName?: string | null;
  publishAt?: string | null;
  expireAt?: string | null;
  viewCount: number;
  readCount: number;
  ackCount: number;
  targetUserCount: number;
  currentUserRead: boolean;
  currentUserAcknowledged: boolean;
  currentUserAcknowledgedAt?: string | null;
  createdByName?: string | null;
  createdAt: string;
  updatedAt: string;
}

export interface PolicyView {
  id: string;
  scopeType: string;
  tenantId?: string | null;
  policySeriesId: string;
  documentNumber: string;
  title: string;
  category: string;
  versionLabel: string;
  versionNumber: number;
  supersedesPolicyId?: string | null;
  status: string;
  issuingDepartmentName?: string | null;
  issuingDepartmentId?: string | null;
  summary?: string | null;
  contentMarkdown: string;
  changeNotes?: string | null;
  effectiveDate?: string | null;
  reviewDate?: string | null;
  repealedAt?: string | null;
  repealReason?: string | null;
  requireAck: boolean;
  aiKnowledgeSyncStatus: string;
  aiKnowledgeSyncEnabled: boolean;
  aiKnowledgeBaseId?: string | null;
  aiKnowledgeDocumentId?: string | null;
  aiKnowledgeSyncedAt?: string | null;
  audienceType: string;
  audienceIds: string[];
  attachments: ContentAttachmentItem[];
  workflowDefinitionKey?: string | null;
  workflowInstanceId?: string | null;
  publishedByName?: string | null;
  publishedAt?: string | null;
  viewCount: number;
  ackCount: number;
  targetUserCount: number;
  currentUserAcknowledged: boolean;
  currentUserAcknowledgedAt?: string | null;
  createdByName?: string | null;
  createdAt: string;
  updatedAt: string;
}

export interface PolicyRevisionView {
  id: string;
  policySeriesId: string;
  policyId: string;
  documentNumber: string;
  versionNumber: number;
  versionLabel: string;
  title: string;
  summary?: string | null;
  contentMarkdown: string;
  changeNotes?: string | null;
  effectiveDate?: string | null;
  status: string;
  publishedByName?: string | null;
  createdAt: string;
}

export interface NewsView {
  id: string;
  scopeType: string;
  tenantId?: string | null;
  title: string;
  channel: string;
  tags: string[];
  summary?: string | null;
  contentMarkdown: string;
  coverImageUrl?: string | null;
  attachments: ContentAttachmentItem[];
  status: string;
  headline: boolean;
  carouselFeatured: boolean;
  carouselOrder: number;
  allowComments: boolean;
  authorName?: string | null;
  sourceDepartmentName?: string | null;
  viewCount: number;
  likeCount: number;
  commentCount: number;
  currentUserLiked: boolean;
  publishAt?: string | null;
  publishedByName?: string | null;
  createdAt: string;
  updatedAt: string;
}

export interface NewsCommentView {
  id: string;
  newsId: string;
  userName: string;
  body: string;
  status: string;
  canDelete: boolean;
  createdAt: string;
}

export interface ContentReceiptView {
  id: string;
  userName: string;
  departmentName?: string | null;
  readAt: string;
  acknowledged: boolean;
  acknowledgedAt?: string | null;
  ackRemark?: string | null;
}

export interface ContentReceiptSummaryView {
  targetUserCount: number;
  readCount: number;
  ackCount: number;
  unackedCount: number;
  items: ContentReceiptView[];
}

export interface ContentRemindResult {
  remindedCount: number;
  totalAudience?: number;
  alreadyAcknowledgedCount?: number;
}

export const contentUrls = {
  announcements: '/common/content/announcements',
  policies: '/common/content/policies',
  news: '/common/content/news',
} as const;

export const contentApi = {
  announcementCapabilities: (signal?: AbortSignal) =>
    get<ContentCapabilitiesView>(`${contentUrls.announcements}/capabilities`, undefined, {signal}),
  getAnnouncement: (id: string, signal?: AbortSignal) =>
    get<AnnouncementView>(`${contentUrls.announcements}/${encodeURIComponent(id)}`, undefined, {signal}),
  createAnnouncement: (payload: Record<string, unknown>, signal?: AbortSignal) =>
    post<AnnouncementView>(contentUrls.announcements, payload, {signal}),
  updateAnnouncement: (id: string, payload: Record<string, unknown>, signal?: AbortSignal) =>
    put<AnnouncementView>(`${contentUrls.announcements}/${encodeURIComponent(id)}`, payload, {signal}),
  submitAnnouncementApproval: (id: string, signal?: AbortSignal) =>
    post<AnnouncementView>(`${contentUrls.announcements}/${encodeURIComponent(id)}/submit-approval`, undefined, {
      signal,
    }),
  publishAnnouncement: (id: string, signal?: AbortSignal) =>
    post<AnnouncementView>(`${contentUrls.announcements}/${encodeURIComponent(id)}/publish`, undefined, {signal}),
  archiveAnnouncement: (id: string, signal?: AbortSignal) =>
    post<AnnouncementView>(`${contentUrls.announcements}/${encodeURIComponent(id)}/archive`, undefined, {signal}),
  ackAnnouncement: (id: string, remark?: string, signal?: AbortSignal) =>
    post<AnnouncementView>(`${contentUrls.announcements}/${encodeURIComponent(id)}/ack`, {remark}, {signal}),
  announcementReceipts: (id: string, signal?: AbortSignal) =>
    get<ContentReceiptSummaryView>(`${contentUrls.announcements}/${encodeURIComponent(id)}/receipts`, undefined, {
      signal,
    }),
  remindAnnouncement: (id: string, signal?: AbortSignal) =>
    post<ContentRemindResult>(`${contentUrls.announcements}/${encodeURIComponent(id)}/remind-unread`, undefined, {
      signal,
    }),
  remindAnnouncementUnread: (id: string, signal?: AbortSignal) =>
    post<ContentRemindResult>(`${contentUrls.announcements}/${encodeURIComponent(id)}/remind-unread`, undefined, {
      signal,
    }),
  deleteAnnouncement: (id: string, signal?: AbortSignal) =>
    request<void>(`${contentUrls.announcements}/${encodeURIComponent(id)}`, {method: 'DELETE', signal}),

  policyCapabilities: (signal?: AbortSignal) =>
    get<ContentCapabilitiesView>(`${contentUrls.policies}/capabilities`, undefined, {signal}),
  getPolicy: (id: string, signal?: AbortSignal) =>
    get<PolicyView>(`${contentUrls.policies}/${encodeURIComponent(id)}`, undefined, {signal}),
  createPolicy: (payload: Record<string, unknown>, signal?: AbortSignal) =>
    post<PolicyView>(contentUrls.policies, payload, {signal}),
  updatePolicy: (id: string, payload: Record<string, unknown>, signal?: AbortSignal) =>
    put<PolicyView>(`${contentUrls.policies}/${encodeURIComponent(id)}`, payload, {signal}),
  submitPolicyApproval: (id: string, signal?: AbortSignal) =>
    post<PolicyView>(`${contentUrls.policies}/${encodeURIComponent(id)}/submit-approval`, undefined, {signal}),
  publishPolicy: (id: string, signal?: AbortSignal) =>
    post<PolicyView>(`${contentUrls.policies}/${encodeURIComponent(id)}/publish`, undefined, {signal}),
  revisePolicy: (id: string, payload: Record<string, unknown>, signal?: AbortSignal) =>
    post<PolicyView>(`${contentUrls.policies}/${encodeURIComponent(id)}/revise`, payload, {signal}),
  repealPolicy: (id: string, reason?: string, signal?: AbortSignal) =>
    post<PolicyView>(`${contentUrls.policies}/${encodeURIComponent(id)}/repeal`, {reason}, {signal}),
  ackPolicy: (id: string, remark?: string, signal?: AbortSignal) =>
    post<PolicyView>(`${contentUrls.policies}/${encodeURIComponent(id)}/ack`, {remark}, {signal}),
  policyRevisions: (id: string, signal?: AbortSignal) =>
    get<PolicyRevisionView[]>(`${contentUrls.policies}/${encodeURIComponent(id)}/revisions`, undefined, {signal}),
  policyReceipts: (id: string, signal?: AbortSignal) =>
    get<ContentReceiptSummaryView>(`${contentUrls.policies}/${encodeURIComponent(id)}/receipts`, undefined, {signal}),
  remindPolicyUnread: (id: string, signal?: AbortSignal) =>
    post<ContentRemindResult>(`${contentUrls.policies}/${encodeURIComponent(id)}/remind-unread`, undefined, {signal}),
  syncPolicyKnowledge: (id: string, signal?: AbortSignal) =>
    post<PolicyView>(`${contentUrls.policies}/${encodeURIComponent(id)}/sync-knowledge`, undefined, {signal}),
  deletePolicy: (id: string, signal?: AbortSignal) =>
    request<void>(`${contentUrls.policies}/${encodeURIComponent(id)}`, {method: 'DELETE', signal}),

  newsCapabilities: (signal?: AbortSignal) =>
    get<ContentCapabilitiesView>(`${contentUrls.news}/capabilities`, undefined, {signal}),
  getNews: (id: string, signal?: AbortSignal) =>
    get<NewsView>(`${contentUrls.news}/${encodeURIComponent(id)}`, undefined, {signal}),
  createNews: (payload: Record<string, unknown>, signal?: AbortSignal) =>
    post<NewsView>(contentUrls.news, payload, {signal}),
  updateNews: (id: string, payload: Record<string, unknown>, signal?: AbortSignal) =>
    put<NewsView>(`${contentUrls.news}/${encodeURIComponent(id)}`, payload, {signal}),
  publishNews: (id: string, signal?: AbortSignal) =>
    post<NewsView>(`${contentUrls.news}/${encodeURIComponent(id)}/publish`, undefined, {signal}),
  archiveNews: (id: string, signal?: AbortSignal) =>
    post<NewsView>(`${contentUrls.news}/${encodeURIComponent(id)}/archive`, undefined, {signal}),
  toggleNewsLike: (id: string, signal?: AbortSignal) =>
    post<NewsView>(`${contentUrls.news}/${encodeURIComponent(id)}/like`, undefined, {signal}),
  newsComments: (id: string, signal?: AbortSignal) =>
    get<NewsCommentView[]>(`${contentUrls.news}/${encodeURIComponent(id)}/comments`, undefined, {signal}),
  addNewsComment: (id: string, body: string, signal?: AbortSignal) =>
    post<NewsCommentView>(`${contentUrls.news}/${encodeURIComponent(id)}/comments`, {body}, {signal}),
  deleteNewsComment: (id: string, commentId: string, signal?: AbortSignal) =>
    request<void>(`${contentUrls.news}/${encodeURIComponent(id)}/comments/${encodeURIComponent(commentId)}`, {
      method: 'DELETE',
      signal,
    }),
  deleteNews: (id: string, signal?: AbortSignal) =>
    request<void>(`${contentUrls.news}/${encodeURIComponent(id)}`, {method: 'DELETE', signal}),
};

export const submitAnnouncementApproval = contentApi.submitAnnouncementApproval;
export const remindAnnouncementUnread = contentApi.remindAnnouncementUnread;
export const submitPolicyApproval = contentApi.submitPolicyApproval;
export const remindPolicyUnread = contentApi.remindPolicyUnread;
